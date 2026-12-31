package com.cjyyxn.screenfilter;

import android.content.ContentResolver;
import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;

public class BrightnessManager {

    Context context;
    private final BrightnessMonitor monitor;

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

        ArrayList<float[]> brightnessPointList = AppConfig.getBrightnessPointList();

        if (light > AppConfig.getHighLightThreshold()) {
            return 1f;
        }

        float brightness = 0;
        for (int i = 0; i < brightnessPointList.size() - 1; i++) {
            float[] p0 = brightnessPointList.get(i);
            float[] p1 = brightnessPointList.get(i + 1);

            if (p0[0] <= light && light <= p1[0]) {
                if (Float.compare(p0[0], p1[0]) == 0) {
                    brightness = p0[1];
                } else {
                    brightness = p0[1] + ((p1[1] - p0[1]) / (p1[0] - p0[0])) * (light - p0[0]);
                }
                break;
            }
        }
        return brightness;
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
        boolean brightnessEvent = monitor.takeBrightnessEvent();
        if (!GlobalStatus.refreshFilterState() || !AppConfig.isFilterOpenMode()) {
            smoother.clear();
        } else if (!AppConfig.isTempControlMode()) {
            if (brightnessEvent) {
                GlobalStatus.onBrightnessEvent();
            }
            boolean smoothing = updateBrightness();
            long nextCheckAt = GlobalStatus.nextBrightnessCheckAt();
            if (nextCheckAt > 0) {
                monitor.checkAt(nextCheckAt);
            } else if (smoothing) {
                // 只改变滤镜时，系统可能不会发出亮度事件。
                monitor.checkLater();
            }
        }
        GlobalStatus.notifyBrightnessChanged();
    }

    private boolean updateBrightness() {
        float light = GlobalStatus.filteredLight();
        boolean intelligent = AppConfig.isIntelligentBrightnessOpenMode() && !Float.isNaN(light);
        if (light > AppConfig.getHighLightThreshold()) {
            // 先交给系统，避免智能调节在进入阳光模式时写入中间亮度。
            smoother.clear();
            GlobalStatus.closeFilter(false);
            openSystemAutoBrightnessMode();
            if (intelligent && GlobalStatus.getSystemBrightness() < 1f) {
                GlobalStatus.setSystemBrightnessProgressByBrightness(1f);
            }
            return false;
        }

        // 唤醒后在首次采样前只维护下限，保留系统亮度模式。
        if (!Float.isNaN(light)) {
            closeSystemAutoBrightnessMode();
        }
        GlobalStatus.openFilter();
        float slider = !intelligent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN
                ? GlobalStatus.refreshManualBrightness() : GlobalStatus.getRequestedBrightness();
        boolean darkest = light < AppConfig.getLowLightThreshold()
                && slider <= (float) AppConfig.MIN_SCREEN_BRIGHTNESS / AppConfig.SETTING_SCREEN_BRIGHTNESS;
        if (!intelligent) {
            slider = darkest ? 0f : slider;
            smoother.reset(slider);
            GlobalStatus.setSliderBrightness(slider);
            return false;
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
            GlobalStatus.setSystemBrightnessProgressByBrightness(smoother.slider());
            GlobalStatus.animateSliderBrightness();
        } else {
            setBrightness(smoother.brightness(), true);
            GlobalStatus.setSystemBrightnessProgressByBrightness(smoother.brightness());
        }
        return smoothing;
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
