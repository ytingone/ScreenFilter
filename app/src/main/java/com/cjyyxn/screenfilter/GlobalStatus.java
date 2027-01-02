package com.cjyyxn.screenfilter;


import static android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.annotation.SuppressLint;
import android.graphics.Path;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.WindowManager;

import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.MutableLiveData;

@SuppressLint("StaticFieldLeak")
public class GlobalStatus {

    /**
     * 当前环境光照，由 AppAccessibilityService 持续赋值
     */
    public static float light = 0;

    private static AppAccessibilityService appAccessibilityService = null;
    private static FilterViewManager filterViewManager = null;
    private static BrightnessManager brightnessManager = null;
    private static final MutableLiveData<Void> brightnessChanges = new MutableLiveData<>(null);


    /**
     * Global 初始化
     */
    public static void init(AppAccessibilityService a) {
        if (appAccessibilityService != null) {
            disconnect(appAccessibilityService);
        }
        appAccessibilityService = a;
        filterViewManager = new FilterViewManager(a);
        brightnessManager = new BrightnessManager(a);

        brightnessManager.start();
    }

    static void disconnect(AppAccessibilityService service) {
        if (appAccessibilityService != service) {
            return;
        }
        brightnessManager.stop();
        service.clearBrightnessRequest();
        filterViewManager.dispose();
        brightnessManager = null;
        filterViewManager = null;
        appAccessibilityService = null;
        notifyBrightnessChanged();
    }

    public static void observeBrightness(LifecycleOwner owner, Runnable update) {
        brightnessChanges.observe(owner, ignored -> update.run());
    }

    static void notifyBrightnessChanged() {
        // 窗口更新已在主线程排队，随后再刷新可见的界面。
        brightnessChanges.postValue(null);
    }

    public static void requestBrightnessUpdate() {
        if (brightnessManager != null) {
            brightnessManager.requestUpdate();
        } else {
            notifyBrightnessChanged();
        }
    }

    static long nextBrightnessCheckAt() {
        return appAccessibilityService.nextBrightnessCheckAt();
    }

    static boolean refreshFilterState() {
        boolean active = DisplayPower.active(appAccessibilityService);
        appAccessibilityService.setLightSensorActive(active);
        boolean ready = isReady();
        if (!ready) {
            appAccessibilityService.clearBrightnessRequest();
        } else if (!active) {
            appAccessibilityService.onScreenOff();
        }
        if (!active || !ready) {
            // 仅熄屏或进入 AOD 时保留亮度请求，唤醒后再核对。
            filterViewManager.dispose();
        }
        return active && ready;
    }

    static boolean trySetRawLight(float lux) {
        if (!Float.isFinite(lux) || lux < 0) {
            return false;
        }
        light = lux;
        return true;
    }

    static float filteredLight() {
        return appAccessibilityService.filteredLight();
    }

    static void onLightChanged(float previous, float lux) {
        if (Float.compare(previous, lux) == 0) {
            notifyBrightnessChanged();
            return;
        }
        // 手动模式只在跨过明暗阈值时需要重新计算。
        float high = AppConfig.getHighLightThreshold();
        float low = AppConfig.getLowLightThreshold();
        if (AppConfig.isFilterOpenMode() && (Float.isNaN(previous) || AppConfig.isIntelligentBrightnessOpenMode()
                || (previous > high) != (lux > high) || (previous < low) != (lux < low))) {
            requestBrightnessUpdate();
        } else {
            notifyBrightnessChanged();
        }
    }

    /**
     * 当无障碍服务已打开，应用所需的各权限都满足后，返回 true
     */
    public static boolean isReady() {
        return isAccessibility() && appAccessibilityService.isReady();
    }

    /**
     * 当无障碍服务已打开, 返回 true
     */
    public static boolean isAccessibility() {
        return (appAccessibilityService != null);
    }

    public static void openFilter() {
        if (isReady()) {
            filterViewManager.open();
        }
    }

    public static void closeFilter() {
        if (!isAccessibility()) {
            return;
        }
        appAccessibilityService.clearBrightnessRequest();
        filterViewManager.close();
    }

    public static float calculateBrightnessByLight(float light) {
        return brightnessManager != null ? brightnessManager.calculateBrightnessByLight(light) : 0f;
    }

    /**
     * 获取屏幕滤镜的不透明度
     * 滤镜未打开，返回 -1
     * 未初始化，返回 -2
     */
    public static float getFilterOpacity() {
        if (filterViewManager != null) {
            return filterViewManager.getAlpha();
        } else {
            return -2f;
        }
    }

    /**
     * 设置不透明度;
     *
     * @param alpha 0 表示完全透明，1 表示完全不透明
     */
    public static void setFilterOpacity(float alpha) {
        if (isReady()) {
            filterViewManager.setAlpha(alpha);
        }
    }

    /**
     * 获取屏幕滤镜的亮度
     * 滤镜未打开，返回 -1
     * 未初始化，返回 -2
     */
    public static float getHardwareBrightness() {
        if (filterViewManager != null) {
            if (filterViewManager.followsSystemBrightness()) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) {
                    return Math.max(0, appAccessibilityService.getSystemBrightnessProgress() - 1) / 254f;
                }
                return sliderToLinear(getSystemBrightness());
            }
            return filterViewManager.getHardwareBrightness();
        } else {
            return -2f;
        }
    }

    /**
     * 利用 layoutParams.screenBrightness 设置硬件亮度，覆盖状态栏系统亮度条的效果;
     *
     * @param brightness [0,1]
     */
    public static void setHardwareBrightness(float brightness) {
        if (isReady()) {
            filterViewManager.setHardwareBrightness(brightness);
        }
    }

    static void renewWindowBrightness() {
        if (filterViewManager != null) {
            filterViewManager.renewWindowBrightness();
        }
    }


    /**
     * 获取系统亮度条对应的亮度
     */
    public static float getSystemBrightness() {
        if (isReady()) {
            return appAccessibilityService.getSystemBrightness();
        } else {
            return 0;
        }
    }

    /**
     * 获取系统亮度条值
     * 与 AppConfig.SETTING_SCREEN_BRIGHTNESS 有关
     */
    public static int getSystemBrightnessProgress() {
        if (isReady()) {
            return appAccessibilityService.getSystemBrightnessProgress();
        } else {
            return 0;
        }
    }

    // 系统写入尚未生效时保留用户刚刚选择的进度。
    public static int getRequestedBrightnessProgress() {
        return isReady() ? appAccessibilityService.getRequestedBrightnessProgress() : 0;
    }

    public static float getRequestedBrightness() {
        return (float) getRequestedBrightnessProgress() / AppConfig.SETTING_SCREEN_BRIGHTNESS;
    }

    static float refreshBrightness(boolean intelligent) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) {
            return getRequestedBrightness();
        }
        if (!isReady()) {
            return Float.NaN;
        }
        int progress = appAccessibilityService.refreshBrightnessProgress(intelligent);
        return progress < 0 ? Float.NaN : (float) progress / AppConfig.SETTING_SCREEN_BRIGHTNESS;
    }

    static float sliderToLinear(float slider) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN
                ? BrightnessFloor.toLinear(slider) : slider;
    }

    /**
     * 设置系统亮度条
     * 与 AppConfig.SETTING_SCREEN_BRIGHTNESS 有关
     */
    public static void setSystemBrightnessProgress(int progress) {
        if (isReady()) {
            appAccessibilityService.setSystemBrightnessProgress(progress);
            requestBrightnessUpdate();
        }
    }

    /**
     * 通过亮度值控制状态栏系统亮度条
     *
     * @param brightness [0,1]
     */
    public static void setSystemBrightnessProgressByBrightness(float brightness) {
        trySetSystemBrightness(brightness);
    }

    static boolean trySetSystemBrightness(float brightness) {
        return isReady() && appAccessibilityService.trySetSystemBrightness(brightness);
    }

    /**
     * 获取当前屏幕亮度
     */
    public static float getBrightness() {
        float opacity = getFilterOpacity();
        if (opacity >= 0) {
            // 实际亮度 = 硬件亮度 * ( 1 - 不透明度 )^2
            return getHardwareBrightness() * (1 - opacity) * (1 - opacity);
        }
        return sliderToLinear(getSystemBrightness());
    }

    // 主界面显示滑块百分比，调试界面用 getBrightness() 估算实际亮度。
    public static float getDisplayedBrightness() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            return getRequestedBrightness();
        }
        return getBrightness();
    }

    // Android 17 起仅在低于下限时覆盖窗口亮度，滑块始终表示请求值。
    public static void setSliderBrightness(float brightness) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN && isReady()) {
            float windowBrightness = appAccessibilityService.getSliderWindowBrightness();
            if (windowBrightness == WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                filterViewManager.followSystemBrightness();
            } else {
                filterViewManager.setHardwareBrightness(windowBrightness);
            }
            filterViewManager.setAlpha(appAccessibilityService.getSliderOpacity());
        } else {
            setBrightness(sliderToLinear(brightness));
        }
    }

    static void animateSliderBrightness() {
        animateBrightness(appAccessibilityService.getSliderWindowBrightness(),
                appAccessibilityService.getSliderOpacity());
    }

    static void animateBrightness(float brightness, float opacity) {
        if (isReady()) {
            filterViewManager.animateBrightness(brightness, opacity);
        }
    }


    /**
     * 设置实际亮度，会自动计算滤镜不透明度和硬件亮度，并设置
     *
     * @param brightness [0,1]
     */
    public static void setBrightness(float brightness) {
        if (isReady()) {
            brightnessManager.setBrightness(brightness);
        }
    }

    /**
     * 触发屏幕截图
     * 先模拟上划操作，从而上拉任务栏
     * 延时后打开系统截图服务
     */
    public static void triggerScreenCap() {
        AppAccessibilityService service = appAccessibilityService;
        if (service != null && DisplayPower.active(service)) {

            // 模拟上划操作，从而上拉任务栏
            Path path = new Path();
            path.moveTo(540, 2300);
            path.lineTo(540, 2000);

            GestureDescription gestureDescription = new GestureDescription.Builder().addStroke(
                    new GestureDescription.StrokeDescription(path, 0, 50
                    )).build();

            Log.d("ccjy", "模拟上滑操作");
            long time1 = System.currentTimeMillis();
            service.dispatchGesture(gestureDescription, new AccessibilityService.GestureResultCallback() {
                @Override
                public void onCompleted(GestureDescription gestureDescription) {
                    super.onCompleted(gestureDescription);
                    // 手势事件执行完成后的回调方法
                    long time2 = System.currentTimeMillis();
                    long diffMillis = time2 - time1;
                    Log.d("ccjy", String.format(
                            "手势事件执行用了 %d ms", diffMillis
                    ));
                }
            }, null);

            // 延时后打开系统截图服务
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                Log.d("ccjy", "开启系统截图服务");
                if (appAccessibilityService == service && DisplayPower.active(service)) {
                    service.performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT);
                }
            }, 500);
        }
    }


}


