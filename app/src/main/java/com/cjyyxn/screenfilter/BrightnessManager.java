package com.cjyyxn.screenfilter;

import android.content.ContentResolver;
import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.util.List;

public class BrightnessManager {

    private enum UpdateResult { IDLE, SMOOTHING, UNAVAILABLE }

    Context context;
    private final BrightnessMonitor monitor;
    private long retryDelayMs;

    private final BrightnessSmoother smoother = new BrightnessSmoother(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN);

    public BrightnessManager(Context c) {
        context = c;
        monitor = new BrightnessMonitor(c, this::update);
    }

    void start() {
        monitor.start();
    }

    void requestUpdate() {
        monitor.requestUpdate();
    }

    public float calculateBrightnessByLight(float light) {
        return calculateBrightnessByLight(light, AppConfig.getBrightnessPointList(), AppConfig.getHighLightThreshold());
    }

    static float calculateBrightnessByLight(float light, List<float[]> brightnessPointList, float highThreshold) {
        if (light > highThreshold) {
            return 1f;
        }

        for (int i = 0; i < brightnessPointList.size() - 1; i++) {
            float[] p0 = brightnessPointList.get(i);
            float[] p1 = brightnessPointList.get(i + 1);

            if (p0[0] <= light && light <= p1[0]) {
                if (Float.compare(p0[0], p1[0]) == 0) {
                    return p0[1];
                }
                return p0[1] + ((p1[1] - p0[1]) / (p1[0] - p0[0])) * (light - p0[0]);
            }
        }
        // 调高亮光阈值后，沿用曲线末端的亮度直到进入阳光模式。
        if (!brightnessPointList.isEmpty()) {
            float[] last = brightnessPointList.get(brightnessPointList.size() - 1);
            if (light >= last[0]) {
                return last[1];
            }
        }
        return 0f;
    }

    /**
     * 设置屏幕实际亮度
     * 当屏幕滤镜模式开时，调用屏幕滤镜设置亮度
     */
    public void setBrightness(float brightness) {
        setBrightness(brightness, false);
    }

    private void setBrightness(float brightness, boolean animate) {
        // 实际亮度 = 硬件亮度 * ( 1 - 不透明度 )^2
        // 不透明度 = 1 - sqrt( 实际亮度 / 硬件亮度 )

        float sb;
        float fo;

        float minimum = GlobalStatus.sliderToLinear(AppConfig.getMinHardwareBrightness());
        if (brightness >= minimum) {
            sb = brightness;
            fo = 0;
        } else {
            sb = minimum;
            fo = 1f - (float) Math.sqrt(Math.max(0f, brightness / sb));

            if (fo > AppConfig.getMaxFilterOpacity()) {
                fo = AppConfig.getMaxFilterOpacity();
            }
        }

        if (animate) {
            GlobalStatus.animateBrightness(sb, fo);
        } else {
            GlobalStatus.setHardwareBrightness(sb);
            GlobalStatus.setFilterOpacity(fo);
        }
    }

    void stop() {
        monitor.stop();
    }

    private void update() {
        if (!GlobalStatus.refreshFilterState() || !AppConfig.isFilterOpenMode()) {
            smoother.clear();
            retryDelayMs = 0;
        } else if (!AppConfig.isTempControlMode()) {
            scheduleNextCheck(updateBrightness());
        }
        GlobalStatus.notifyBrightnessChanged();
    }

    static long nextRetryDelayMs(long previous) {
        return previous == 0 ? 200 : Math.min(previous * 2, 5000);
    }

    private void scheduleNextCheck(UpdateResult result) {
        // 读数不可用时延长复查间隔，避免已过期的唤醒或写入期限触发连续读取。
        if (result == UpdateResult.UNAVAILABLE) {
            retryDelayMs = nextRetryDelayMs(retryDelayMs);
            monitor.checkAt(SystemClock.uptimeMillis() + retryDelayMs);
            return;
        }
        retryDelayMs = 0;
        long nextCheckAt = GlobalStatus.nextBrightnessCheckAt();
        if (nextCheckAt > 0) {
            monitor.checkAt(nextCheckAt);
        } else if (result == UpdateResult.SMOOTHING) {
            // 只改变滤镜时，系统可能不会发出亮度事件。
            monitor.checkLater();
        }
    }

    private UpdateResult updateBrightness() {
        float light = GlobalStatus.filteredLight();
        boolean intelligent = AppConfig.isIntelligentBrightnessOpenMode() && !Float.isNaN(light);
        if (light > AppConfig.getHighLightThreshold()) {
            // 先交给系统，避免智能调节在进入阳光模式时写入中间亮度。
            smoother.clear();
            GlobalStatus.closeFilter();
            openSystemAutoBrightnessMode();
            if (intelligent) {
                float slider = GlobalStatus.refreshBrightness(true);
                if (Float.isNaN(slider) || (slider < 1f && !GlobalStatus.trySetSystemBrightness(1f))) {
                    return UpdateResult.UNAVAILABLE;
                }
            }
            return UpdateResult.IDLE;
        }

        // 唤醒后在首次采样前只维护下限，保留系统亮度模式。
        if (!Float.isNaN(light)) {
            closeSystemAutoBrightnessMode();
        }
        float slider = GlobalStatus.refreshBrightness(intelligent);
        if (Float.isNaN(slider)) {
            return UpdateResult.UNAVAILABLE;
        }
        GlobalStatus.openFilter();
        boolean darkest = light < AppConfig.getLowLightThreshold()
                && slider <= (float) AppConfig.MIN_SCREEN_BRIGHTNESS / AppConfig.SETTING_SCREEN_BRIGHTNESS;
        if (!intelligent) {
            slider = darkest ? 0f : slider;
            smoother.reset(slider);
            GlobalStatus.setSliderBrightness(slider);
            return UpdateResult.IDLE;
        }

        boolean smoothing = false;
        if (darkest) {
            smoother.reset(0f);
        } else {
            smoothing = smoother.step(slider, calculateBrightnessByLight(light),
                    AppConfig.getBrightnessAdjustmentIncreaseTolerance(),
                    AppConfig.getBrightnessAdjustmentDecreaseTolerance());
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            if (!GlobalStatus.trySetSystemBrightness(smoother.slider())) {
                return UpdateResult.UNAVAILABLE;
            }
            GlobalStatus.animateSliderBrightness();
        } else {
            setBrightness(smoother.brightness(), true);
            GlobalStatus.setSystemBrightnessProgressByBrightness(smoother.brightness());
        }
        return smoothing ? UpdateResult.SMOOTHING : UpdateResult.IDLE;
    }

    private void openSystemAutoBrightnessMode() {
        try {
            // 获取系统亮度模式设置
            ContentResolver contentResolver = context.getContentResolver();
            int mode = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE);
            if (mode != Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) {
                // 自动亮度未开启，开启自动亮度
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
                Log.d("ccjy", "开启自动亮度");
            }
        } catch (Settings.SettingNotFoundException e) {
            Log.d("ccjy", "开启自动亮度失败");
        }
    }

    private void closeSystemAutoBrightnessMode() {
        try {
            ContentResolver contentResolver = context.getContentResolver();
            int mode = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE);
            if (mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) {
                // 自动亮度已开启，关闭自动亮度
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                Log.d("ccjy", "关闭自动亮度");
            }
        } catch (Settings.SettingNotFoundException e) {
            Log.d("ccjy", "关闭自动亮度失败");
        }
    }
}
