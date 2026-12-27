package com.cjyyxn.screenfilter;

import android.content.ContentResolver;
import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;

/**
 * 2 * 2 * 5 一共 20 种状态；
 * 光照改变、系统亮度条被用户拉动、锁屏后开屏 一共三个事件；
 */
public class BrightnessManager {

    Context context;
    private final BrightnessMonitor monitor;

    private float currentSystemBrightness;
    private boolean isSystemBrightnessChanged;
    private float keepenBrightness = 0;

    private IntelligentBrightnessState intelligentBrightnessState;

    public BrightnessManager(Context c) {
        context = c;
        monitor = new BrightnessMonitor(c, this::update);
        intelligentBrightnessState = IntelligentBrightnessState.SMOOTH_LIGHT;
        isSystemBrightnessChanged = true;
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

//        Log.d("ccjy", String.format(
//                "已知最小硬件亮度 %.1f %%, 最大滤镜不透明度 %.1f %%, 要求设置实际亮度 %.1f %%",
//                GlobalStatus.getMinHardwareBrightness() * 100, GlobalStatus.getMaxFilterOpacity() * 100, brightness * 100
//        ));

//        Log.d("ccjy", String.format(
//                "计算得需设置硬件亮度 %.1f %%, 滤镜不透明度 %.1f %%",
//                sb * 100, fo * 100
//        ));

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
        if (!GlobalStatus.refreshFilterState()) {
            intelligentBrightnessState = IntelligentBrightnessState.SMOOTH_LIGHT;
            GlobalStatus.notifyBrightnessChanged();
            return;
        }
        if (!AppConfig.isFilterOpenMode() || AppConfig.isTempControlMode()) {
            GlobalStatus.notifyBrightnessChanged();
            return;
        }

        float requested = GlobalStatus.getRequestedBrightness();
        if (Float.compare(currentSystemBrightness, requested) != 0) {
            // 说明用户调整了状态栏的亮度条
            Log.d("ccjy", String.format("使用者修改系统亮度条为 %.1f %%", requested * 100));
            isSystemBrightnessChanged = true;
            currentSystemBrightness = requested;
        }

        brightnessManageLoop();
        isSystemBrightnessChanged = false;
        if (GlobalStatus.needsWriteCheck()) {
            monitor.checkLater();
        }
        GlobalStatus.notifyBrightnessChanged();
    }


    /**
     * 在屏幕滤镜开启的情况下，应该被调用
     */
    private void brightnessManageLoop() {
        // 唤醒后在首次采样前只维护手动下限，不沿用休眠前的环境光。
        float light = GlobalStatus.filteredLight();
        if (AppConfig.isIntelligentBrightnessOpenMode() && !Float.isNaN(light)) {
            // 智能亮度开
            switch (intelligentBrightnessState) {
                case SMOOTH_LIGHT:
                    // SMOOTH_LIGHT 状态下，根据光照计算亮度

                    float bset = calculateBrightnessByLight(light);
                    float previous = keepenBrightness;

                    if (isSystemBrightnessChanged) {
                        // 反馈用户调节

                        // 与自动调节相反
                        float btoler_high = bset + AppConfig.getBrightnessAdjustmentDecreaseTolerance();
                        float btoler_low = bset - AppConfig.getBrightnessAdjustmentIncreaseTolerance();
                        float userb = GlobalStatus.sliderToLinear(currentSystemBrightness);
                        if (userb < btoler_low) {
                            // 用户调节亮度过低
                            keepenBrightness = bset - (bset - btoler_low) * AppConfig.BRIGHTNESS_ADJUSTMENT_FACTOR;
                        } else if (userb > btoler_high) {
                            // 用户调节亮度过高
                            keepenBrightness = bset + (btoler_high - bset) * AppConfig.BRIGHTNESS_ADJUSTMENT_FACTOR;
                        } else {
                            // 用户调节亮度处于容差之内
                            keepenBrightness = userb;
                        }
                    } else {
                        // 用来稳定亮度
                        if (outsideTolerance(bset)) {
                            keepenBrightness = (bset + keepenBrightness) / 2;
                        }
                    }

                    if (light < AppConfig.getLowLightThreshold()
                            && GlobalStatus.getRequestedBrightnessProgress() <= AppConfig.MIN_SCREEN_BRIGHTNESS) {
                        // 暗光模式
                        keepenBrightness = 0f;
                    } else if (!isSystemBrightnessChanged && keepenBrightness != previous && outsideTolerance(bset)) {
                        // 低于系统下限时，调节可能只改变滤镜，系统不会发出亮度事件。
                        monitor.checkLater();
                    }

                    GlobalStatus.openFilter();
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                        float slider = GlobalStatus.linearToSlider(keepenBrightness);
                        GlobalStatus.setSystemBrightnessProgressByBrightness(slider);
                        GlobalStatus.animateSliderBrightness();
                    } else {
                        setBrightness(keepenBrightness, true);
                        GlobalStatus.setSystemBrightnessProgressByBrightness(keepenBrightness);
                    }

                    if (light > AppConfig.getHighLightThreshold()) {
                        // 光照过高，转到系统自动亮度
                        GlobalStatus.closeFilter(false);
                        openSystemAutoBrightnessMode();
                        intelligentBrightnessState = IntelligentBrightnessState.HIGH_LIGHT;
                        requestUpdate();
                    } else {
                        // 确保关闭系统自动亮度
                        closeSystemAutoBrightnessMode();
                    }
                    break;
                case HIGH_LIGHT:
                    // HIGH_LIGHT 下，系统自动亮度，当光照过低，转到 SMOOTH_LIGHT
                    if (light <= AppConfig.getHighLightThreshold()) {
                        // 关闭系统自动亮度
                        closeSystemAutoBrightnessMode();
                        GlobalStatus.openFilter();
                        intelligentBrightnessState = IntelligentBrightnessState.SMOOTH_LIGHT;
                        requestUpdate();
                        break;
                    }

                    openSystemAutoBrightnessMode();
                    if (GlobalStatus.getSystemBrightness() < 1f) {
                        GlobalStatus.setSystemBrightnessProgressByBrightness(1f);
                    }
                    break;
            }
        } else {
            // 智能亮度关闭或尚未收到首次采样

            float slider = currentSystemBrightness;

            if (light > AppConfig.getHighLightThreshold()) {
                // 阳光模式
                // 交给系统自动亮度，不恢复滤镜下的低亮度。
                GlobalStatus.closeFilter(false);
                openSystemAutoBrightnessMode();
                return;
            } else {
                // 首次采样前保留系统亮度模式，避免在阳光下唤醒时短暂关闭自动亮度。
                if (!Float.isNaN(light)) {
                    closeSystemAutoBrightnessMode();
                }
                GlobalStatus.openFilter();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                    slider = GlobalStatus.refreshManualBrightness();
                }
            }

            if (light < AppConfig.getLowLightThreshold()
                    && GlobalStatus.getRequestedBrightnessProgress() <= AppConfig.MIN_SCREEN_BRIGHTNESS) {
                // 暗光模式
                slider = 0f;
            }

            keepenBrightness = GlobalStatus.sliderToLinear(slider);
            GlobalStatus.setSliderBrightness(slider);
        }
    }

    private boolean outsideTolerance(float target) {
        return target < keepenBrightness - AppConfig.getBrightnessAdjustmentDecreaseTolerance()
                || target > keepenBrightness + AppConfig.getBrightnessAdjustmentIncreaseTolerance();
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


    private enum IntelligentBrightnessState {
        SMOOTH_LIGHT,
        HIGH_LIGHT,
    }


}
