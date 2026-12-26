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
//        addTimer();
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

//    private void addTimer() {
//        AppAccessibilityService appAccessibilityService = this;
//
//        Timer timer = new Timer();
//        TimerTask task = new TimerTask() {
//            @Override
//            public void run() {
//                if (GlobalStatus.isFilterOpenMode() && GlobalStatus.light < GlobalStatus.getHighLightThreshold()) {
//                    // 滤镜打开模式，以及光照没有超过阈值的情况下，确保滤镜打开
//                    GlobalStatus.openFilter();
//                }
//            }
//        };
//        timer.schedule(task, 0, 10000);
//    }

    /**
     * 获取系统亮度条的 progress
     */
    public int getSystemBrightnessProgress() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            float percent = getSystemService(DisplayManager.class).getBrightness(
                    Display.DEFAULT_DISPLAY, DisplayManager.BRIGHTNESS_UNIT_PERCENTAGE);
            return Math.round(percent * AppConfig.STEPS_PER_PERCENT);
        }
        int getVal = 0;
        try {
            getVal = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS);
        } catch (Settings.SettingNotFoundException e) {
            e.printStackTrace();
        }

//        Log.d("ccjy", String.format(
//                "读取到系统亮度条为 %d",
//                getVal
//        ));

        return getVal;
    }

    synchronized float getSliderOpacity() {
        return brightnessFloor.opacity(AppConfig.getMaxFilterOpacity(), AppConfig.isIntelligentBrightnessOpenMode());
    }

    synchronized boolean needsWriteCheck() {
        return brightnessFloor.needsWriteCheck();
    }

    public synchronized int getRequestedBrightnessProgress() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN && AppConfig.isFilterOpenMode()) {
            return brightnessFloor.requestedProgress(getSystemBrightnessProgress());
        }
        return getSystemBrightnessProgress();
    }

    synchronized void releaseMinimumBrightness(boolean restoreBrightness) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            if (!restoreBrightness) {
                brightnessFloor.clear();
                return;
            }
            int progress = brightnessFloor.release(getSystemBrightnessProgress());
            if (progress >= 0) {
                // 截屏时滤镜开关仍然开启，恢复滑块时不能再次套用硬件下限。
                writeSliderProgress(progress);
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    private void writeSliderProgress(int progress) {
        getSystemService(DisplayManager.class).setBrightness(Display.DEFAULT_DISPLAY,
                (float) progress / AppConfig.STEPS_PER_PERCENT, DisplayManager.BRIGHTNESS_UNIT_PERCENTAGE);
    }

    private boolean isFilteringActive() {
        return AppConfig.isFilterOpenMode() &&
                (Float.isNaN(filteredLight()) || filteredLight() <= AppConfig.getHighLightThreshold());
    }

    // 手动模式按本次读数维护硬件下限，避免把之前采样的亮度写回系统。
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    synchronized int refreshManualBrightnessProgress() {
        int systemProgress = getSystemBrightnessProgress();
        // 读数期间可能已开始关闭滤镜。由关闭流程决定是否恢复，不能把保存的请求直接写回。
        if (AppConfig.isTempControlMode() || !isFilteringActive()) {
            return systemProgress;
        }
        int progress = brightnessFloor.requestedProgress(systemProgress);
        applyBrightnessProgress(progress, systemProgress);
        return progress;
    }

    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    private void applyBrightnessProgress(int progress, int systemProgress) {
        int target = brightnessFloor.update(progress, systemProgress, AppConfig.getMinHardwareBrightness());
        if (target >= 0) {
            writeSliderProgress(target);
        }
    }

    /**
     * 设置系统亮度条
     */
    public synchronized void setSystemBrightnessProgress(int progress) {
        int p = Math.min(AppConfig.SETTING_SCREEN_BRIGHTNESS,
                Math.max(AppConfig.MIN_SCREEN_BRIGHTNESS, progress));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            int systemProgress = getSystemBrightnessProgress();
            if (isFilteringActive()) {
                applyBrightnessProgress(p, systemProgress);
            } else {
                brightnessFloor.clear();
                if (p != systemProgress) {
                    writeSliderProgress(p);
                }
            }
            return;
        }
        if (getSystemBrightnessProgress() != p) {
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, p);
        }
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

        float b = Math.min(1f, Math.max(0f, brightness));
        int bv = (int) (b * AppConfig.SETTING_SCREEN_BRIGHTNESS + 0.5f);
        setSystemBrightnessProgress(bv);

//        Log.d("ccjy", String.format(
//                "setSystemBrightnessProgress: 设置系统亮度条对应的亮度为 %.1f %%, 注入系统亮度条 %d",
//                brightness * 100, bv
//        ));
    }

    public boolean isReady() {
        return Settings.System.canWrite(this);
    }

}
