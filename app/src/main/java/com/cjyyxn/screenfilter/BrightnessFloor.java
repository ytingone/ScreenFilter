package com.cjyyxn.screenfilter;

// Android 17 起，请求、系统读数和下限都用系统滑块进度（0–1000）。
final class BrightnessFloor {
    private static final int MAX_PROGRESS = 100 * AppConfig.STEPS_PER_PERCENT;
    private static final int RETRY_AFTER_UPDATES = 2;

    private int requested = -1;
    private int target = -1;
    private int beforeWrite = -1;
    private int previousTarget = -1;
    private int unchangedUpdates;

    // 读取界面状态不会消耗重试次数。其他位置的变化视为快捷设置输入。
    int requestedProgress(int systemProgress) {
        return systemProgress == target || systemProgress == beforeWrite || systemProgress == previousTarget
                ? requested : systemProgress;
    }

    boolean needsWriteCheck() {
        return beforeWrite >= 0 && unchangedUpdates < RETRY_AFTER_UPDATES;
    }

    // 返回要写入的滑块进度，-1 表示无需写入。
    int update(int progress, int systemProgress, float minimum) {
        requested = progress;
        int next = Math.max(progress, Math.round(minimum * MAX_PROGRESS));
        boolean unchanged = systemProgress == beforeWrite;
        boolean pending = systemProgress != target && (unchanged || systemProgress == previousTarget);
        if (pending && unchanged && next == target) {
            // 等待系统回报期间只重试一次，避免每个 tick 都写入。
            unchangedUpdates = Math.min(unchangedUpdates + 1, RETRY_AFTER_UPDATES + 1);
            return unchangedUpdates == RETRY_AFTER_UPDATES ? target : -1;
        }

        // 上一次写入尚未生效时反向拖动，即使读数已等于新目标也要覆盖旧写入。
        previousTarget = pending ? target : -1;
        target = next;
        unchangedUpdates = 0;
        if (target == systemProgress && !pending) {
            beforeWrite = -1;
            return -1;
        }
        beforeWrite = systemProgress;
        return target;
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
        if (requested >= target) {
            return 0f;
        }
        if (requested == 0) {
            return maxOpacity;
        }
        float fraction = toLinear((float) requested / MAX_PROGRESS) / toLinear((float) target / MAX_PROGRESS);
        if (intelligent) {
            return Math.min(maxOpacity, 1f - (float) Math.sqrt(fraction));
        }
        // 手动模式将整个滑块区间映射到最暗输出和下限之间，低端也能连续调节。
        float darkest = (1f - maxOpacity) * (1f - maxOpacity);
        return 1f - (float) Math.sqrt(darkest + (1f - darkest) * fraction);
    }

    int release(int systemProgress) {
        int progress = systemProgress == target && requested < target ? requested : -1;
        clear();
        return progress;
    }

    void clear() {
        requested = -1;
        target = -1;
        beforeWrite = -1;
        previousTarget = -1;
    }
}
