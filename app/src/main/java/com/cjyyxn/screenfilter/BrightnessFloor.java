package com.cjyyxn.screenfilter;

import android.view.WindowManager;

// Android 17 起，请求、系统读数和下限都用系统滑块进度（0–1000）。
final class BrightnessFloor {
    private static final int MAX_PROGRESS = 100 * AppConfig.STEPS_PER_PERCENT;
    private static final long SETTLE_MS = 200;

    private int requested = -1;
    private int minimum;
    private int beforeWrite = -1;
    private int previousTarget = -1;
    private long checkAt;
    private boolean settlingAfterWake;
    private int wakeProgress;

    static int progressFromPercent(float percent) {
        return percent >= 0f && percent <= 100f ? Math.round(percent * AppConfig.STEPS_PER_PERCENT) : -1;
    }

    // 界面读取不确认唤醒后的读数，也不触发写入。
    int requestedProgress(int systemProgress) {
        return systemProgress < 0 || settlingAfterWake || isPending(systemProgress) ? requested : systemProgress;
    }

    private boolean isPending(int systemProgress) {
        return systemProgress != requested && (systemProgress == beforeWrite || systemProgress == previousTarget);
    }

    private boolean belowMinimum() {
        return requested >= 0 && requested < minimum;
    }

    // Android 17 QPR2 可在用户拖动系统亮度条后忽略当前窗口亮度，直到窗口取消覆盖。
    // 仅在下限内的外部调节后重新申请，跳过应用回写和窗口自身触发的回调。
    boolean shouldRenewOverride(int systemProgress) {
        return belowMinimum() && !settlingAfterWake && systemProgress < minimum
                && systemProgress != requested && !isPending(systemProgress);
    }

    void onScreenOff() {
        clearPending();
        settlingAfterWake = belowMinimum();
    }

    long nextCheckAt() {
        return checkAt;
    }

    // 手动模式只读系统滑块。唤醒时先沿用原请求，等显示范围稳定后再接受新读数。
    int refreshManual(int systemProgress, float minimum, long now) {
        this.minimum = Math.round(minimum * MAX_PROGRESS);
        if (settlingAfterWake) {
            if (checkAt == 0 || wakeProgress != systemProgress) {
                wakeProgress = systemProgress;
                checkAt = now + SETTLE_MS;
            }
            if (now < checkAt) {
                return requested;
            }
        } else if (isPending(systemProgress) && now < checkAt) {
            return requested;
        }
        clearPending();
        requested = systemProgress;
        return requested;
    }

    // 应用拖动或智能调节只写入请求值，-1 表示无需写入。下限只作用于窗口。
    int update(int progress, int systemProgress, float minimum, long now) {
        this.minimum = Math.round(minimum * MAX_PROGRESS);
        boolean pending = isPending(systemProgress);
        if (pending && progress == requested) {
            // 写入未生效时不重复提交。复查后以系统实际接受的进度为准。
            if (now >= checkAt) {
                clearPending();
                requested = systemProgress;
            }
            return -1;
        }
        int previous = requested;
        clearPending();
        requested = progress;
        if (!pending && progress == systemProgress) {
            return -1;
        }
        // 反向拖回原刻度也要覆盖在途写入，避免最后一次选择丢失。
        previousTarget = pending ? previous : -1;
        beforeWrite = systemProgress;
        checkAt = now + SETTLE_MS;
        return progress;
    }

    float windowBrightness() {
        if (!belowMinimum()) {
            return WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        }
        return toLinear((float) minimum / MAX_PROGRESS);
    }

    // Android BrightnessUtils 的 HLG 曲线，线性值相对于当前可用亮度范围。
    static float toLinear(float slider) {
        if (slider >= 1f) {
            return 1f;
        }
        return slider <= 0.5f ? slider * slider / 3f
                : (float) ((Math.exp((slider - 0.55991073) / 0.17883277) + 0.28466892) / 12);
    }

    static float toSlider(float brightness) {
        float value = 12f * Math.min(1f, Math.max(0f, brightness));
        return value <= 1f ? 0.5f * (float) Math.sqrt(value)
                : (float) (0.17883277 * Math.log(value - 0.28466892) + 0.55991073);
    }

    static float roundedSlider(float brightness) {
        return Math.round(toSlider(brightness) * MAX_PROGRESS) / (float) MAX_PROGRESS;
    }

    float opacity(float maxOpacity, boolean intelligent) {
        if (!belowMinimum()) {
            return 0f;
        }
        maxOpacity = Math.min(maxOpacity, AppConfig.MAX_FILTER_OPACITY);
        if (requested == 0) {
            return maxOpacity;
        }
        float fraction = toLinear((float) requested / MAX_PROGRESS) / toLinear((float) minimum / MAX_PROGRESS);
        if (intelligent) {
            return Math.min(maxOpacity, 1f - (float) Math.sqrt(fraction));
        }
        // 手动模式将整个滑块区间映射到最暗输出和下限之间，低端也能连续调节。
        float darkest = (1f - maxOpacity) * (1f - maxOpacity);
        return 1f - (float) Math.sqrt(darkest + (1f - darkest) * fraction);
    }

    private void clearPending() {
        settlingAfterWake = false;
        beforeWrite = -1;
        previousTarget = -1;
        checkAt = 0;
    }

    void clear() {
        clearPending();
        requested = -1;
    }
}
