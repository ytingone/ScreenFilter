package com.cjyyxn.screenfilter;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;

import androidx.annotation.RequiresApi;

public class AppAccessibilityService extends AccessibilityService {

    private final BrightnessFloor brightnessFloor = new BrightnessFloor();
    private int lastSystemProgress;
    private SensorEventListener lightSensorListener;
    private final AmbientLightHistory lightHistory = new AmbientLightHistory();
    private final Handler lightHandler = new Handler(Looper.getMainLooper());
    private final Runnable settleLight = () ->
            GlobalStatus.onLightChanged(lightHistory.current(), lightHistory.settle());

    float filteredLight() {
        return lightHistory.current();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent accessibilityEvent) {
    }

    @Override
    public void onInterrupt() {
    }

    /**
     * 当用户打开无障碍服务时，会执行该方法
     */
    @Override
    public void onServiceConnected() {
        Log.d("ccjy", "无障碍服务启动！！！");

        AppConfig.init(getApplicationContext());

        GlobalStatus.init(this);
    }

    @Override
    public boolean onUnbind(Intent intent) {
        disconnect();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        disconnect();
        super.onDestroy();
    }

    private void disconnect() {
        setLightSensorActive(false);
        GlobalStatus.disconnect(this);
    }

    void setLightSensorActive(boolean active) {
        if (active == (lightSensorListener != null)) {
            return;
        }
        if (lightSensorListener != null) {
            lightHandler.removeCallbacks(settleLight);
            lightHistory.clear();
            SensorManager sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
            sensorManager.unregisterListener(lightSensorListener);
            lightSensorListener = null;
        } else {
            addLightSensor();
        }
    }

    private void addLightSensor() {
        SensorManager sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        Sensor lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);
        lightSensorListener = new SensorEventListener() {
            @Override
            public void onSensorChanged(SensorEvent event) {
                float lux = event.values[0];
                boolean rawChanged = lux != GlobalStatus.light;
                if (lightSensorListener != this || !GlobalStatus.trySetRawLight(lux)) {
                    return;
                }
                float previous = lightHistory.current();
                float filtered = lightHistory.add(lux, SystemClock.uptimeMillis());
                lightHandler.removeCallbacks(settleLight);
                if (filtered != lux) {
                    lightHandler.postDelayed(settleLight, AmbientLightHistory.SETTLE_MS);
                }
                // 重复读数也可能改变中值，过滤后再判断是否需要更新。
                if (rawChanged || previous != filtered) {
                    GlobalStatus.onLightChanged(previous, filtered);
                }
            }

            @Override
            public void onAccuracyChanged(Sensor sensor, int accuracy) {
                // 在这里处理传感器精度变化事件
            }
        };
        sensorManager.registerListener(lightSensorListener, lightSensor, SensorManager.SENSOR_DELAY_NORMAL);
    }

    /**
     * 获取系统亮度条的 progress
     */
    public synchronized int getSystemBrightnessProgress() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            readPercentageProgress();
            return lastSystemProgress;
        }
        int getVal = 0;
        try {
            getVal = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS);
        } catch (Settings.SettingNotFoundException e) {
            e.printStackTrace();
        }

        return getVal;
    }

    // 缓存只用于界面显示。控制逻辑必须等到系统返回有效读数。
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    private int readPercentageProgress() {
        float percent = getSystemService(DisplayManager.class).getBrightness(
                Display.DEFAULT_DISPLAY, DisplayManager.BRIGHTNESS_UNIT_PERCENTAGE);
        int progress = BrightnessFloor.progressFromPercent(percent);
        if (progress >= 0) {
            lastSystemProgress = progress;
        }
        return progress;
    }

    synchronized float getSliderOpacity() {
        return brightnessFloor.opacity(AppConfig.getMaxFilterOpacity(), AppConfig.isIntelligentBrightnessOpenMode());
    }

    synchronized float getSliderWindowBrightness() {
        return brightnessFloor.windowBrightness();
    }

    synchronized void onScreenOff() {
        if (!AppConfig.isIntelligentBrightnessOpenMode()) {
            brightnessFloor.onScreenOff();
        }
    }

    synchronized long nextBrightnessCheckAt() {
        return brightnessFloor.nextCheckAt();
    }

    public synchronized int getRequestedBrightnessProgress() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN && AppConfig.isFilterOpenMode()) {
            int progress = brightnessFloor.requestedProgress(readPercentageProgress());
            return progress < 0 ? lastSystemProgress : progress;
        }
        return getSystemBrightnessProgress();
    }

    synchronized void clearBrightnessRequest() {
        brightnessFloor.clear();
    }

    private boolean isFilteringActive() {
        return AppConfig.isFilterOpenMode() &&
                (Float.isNaN(filteredLight()) || filteredLight() <= AppConfig.getHighLightThreshold());
    }

    private void renewOverrideIfNeeded(int systemProgress) {
        if (brightnessFloor.shouldRenewOverride(systemProgress)) {
            GlobalStatus.renewWindowBrightness();
        }
    }

    // 无效读数不确认在途写入，也不改变唤醒状态或触发窗口重新申请。
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    synchronized int refreshBrightnessProgress(boolean intelligent) {
        int systemProgress = readPercentageProgress();
        if (systemProgress < 0 || AppConfig.isTempControlMode() || !isFilteringActive()) {
            return systemProgress;
        }
        if (intelligent) {
            return brightnessFloor.requestedProgress(systemProgress);
        }
        renewOverrideIfNeeded(systemProgress);
        return brightnessFloor.refreshManual(systemProgress, AppConfig.getMinHardwareBrightness(),
                SystemClock.uptimeMillis());
    }

    /**
     * 设置系统亮度条
     */
    public void setSystemBrightnessProgress(int progress) {
        trySetSystemBrightnessProgress(progress);
    }

    private synchronized boolean trySetSystemBrightnessProgress(int progress) {
        int p = Math.min(AppConfig.SETTING_SCREEN_BRIGHTNESS,
                Math.max(AppConfig.MIN_SCREEN_BRIGHTNESS, progress));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            int systemProgress = readPercentageProgress();
            if (systemProgress < 0) {
                return false;
            }
            int target;
            if (isFilteringActive()) {
                renewOverrideIfNeeded(systemProgress);
                target = brightnessFloor.update(p, systemProgress, AppConfig.getMinHardwareBrightness(),
                        SystemClock.uptimeMillis());
            } else {
                brightnessFloor.clear();
                target = p == systemProgress ? -1 : p;
            }
            if (target >= 0) {
                getSystemService(DisplayManager.class).setBrightness(Display.DEFAULT_DISPLAY,
                        (float) target / AppConfig.STEPS_PER_PERCENT, DisplayManager.BRIGHTNESS_UNIT_PERCENTAGE);
            }
            return true;
        }
        if (getSystemBrightnessProgress() != p) {
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, p);
        }
        return true;
    }

    /**
     * 获取系统亮度条对应的亮度 [0,1]
     */
    public float getSystemBrightness() {
        float p = getSystemBrightnessProgress();
        return p / ((float) AppConfig.SETTING_SCREEN_BRIGHTNESS);
    }

    /**
     * 通过系统亮度条对应的亮度，设置系统亮度条
     */
    public void setSystemBrightnessProgressByBrightness(float brightness) {
        trySetSystemBrightness(brightness);
    }

    boolean trySetSystemBrightness(float brightness) {
        float b = Math.min(1f, Math.max(0f, brightness));
        int bv = (int) (b * AppConfig.SETTING_SCREEN_BRIGHTNESS + 0.5f);
        return trySetSystemBrightnessProgress(bv);
    }

    public boolean isReady() {
        return Settings.System.canWrite(this);
    }

}
