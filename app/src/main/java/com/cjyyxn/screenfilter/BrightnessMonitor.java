package com.cjyyxn.screenfilter;

import android.app.AppOpsManager;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Display;

final class BrightnessMonitor implements DisplayManager.DisplayListener {
    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable update;
    private boolean running;
    private boolean brightnessEvent;
    private final DisplayManager.DisplayListener powerListener = new DisplayManager.DisplayListener() {
        @Override
        public void onDisplayChanged(int displayId) {
            if (displayId == Display.DEFAULT_DISPLAY) {
                onPowerChanged();
            }
        }

        @Override
        public void onDisplayAdded(int displayId) {
        }

        @Override
        public void onDisplayRemoved(int displayId) {
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            // 电源广播与显示状态变化可能乱序，由更新任务读取最新状态。
            onPowerChanged();
        }
    };

    private final ContentObserver settingsObserver = new ContentObserver(handler) {
        @Override
        public void onChange(boolean selfChange) {
            requestUpdate();
        }
    };
    private final AppOpsManager.OnOpChangedListener permissionObserver =
            (op, packageName) -> handler.post(this::requestUpdate);

    BrightnessMonitor(Context context, Runnable update) {
        this.context = context;
        this.update = update;
    }

    void start() {
        ContentResolver resolver = context.getContentResolver();
        resolver.registerContentObserver(Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE),
                false, settingsObserver);
        DisplayManager displays = context.getSystemService(DisplayManager.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            displays.registerDisplayListener(context.getMainExecutor(),
                    DisplayManager.EVENT_TYPE_DISPLAY_STATE, powerListener);
            displays.registerDisplayListener(context.getMainExecutor(),
                    DisplayManager.EVENT_TYPE_DISPLAY_BRIGHTNESS, this);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            displays.registerDisplayListener(context.getMainExecutor(),
                    DisplayManager.EVENT_TYPE_DISPLAY_STATE, this);
        } else {
            displays.registerDisplayListener(this, handler);
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) {
            resolver.registerContentObserver(Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS),
                    false, settingsObserver);
        }
        IntentFilter screen = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        screen.addAction(Intent.ACTION_SCREEN_ON);
        context.registerReceiver(screenReceiver, screen);
        context.getSystemService(AppOpsManager.class).startWatchingMode(
                AppOpsManager.OPSTR_WRITE_SETTINGS, context.getPackageName(), permissionObserver);
        running = true;
        requestUpdate();
    }

    void stop() {
        running = false;
        brightnessEvent = false;
        handler.removeCallbacksAndMessages(null);
        context.getContentResolver().unregisterContentObserver(settingsObserver);
        DisplayManager displays = context.getSystemService(DisplayManager.class);
        displays.unregisterDisplayListener(this);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            displays.unregisterDisplayListener(powerListener);
        }
        context.unregisterReceiver(screenReceiver);
        context.getSystemService(AppOpsManager.class).stopWatchingMode(permissionObserver);
    }

    // 熄屏时立即暂停，避免与紧接着的亮度或唤醒事件合并而丢失这次休眠。
    private void onPowerChanged() {
        if (running && Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN
                && !DisplayPower.active(context)) {
            brightnessEvent = false;
            handler.removeCallbacks(update);
            update.run();
        } else {
            requestUpdate();
        }
    }

    // 同一轮的事件只处理一次，新事件也会取代尚未执行的延迟检查。
    void requestUpdate() {
        if (running) {
            handler.removeCallbacks(update);
            handler.post(update);
        }
    }

    void checkLater() {
        checkAt(SystemClock.uptimeMillis() + 200);
    }

    void checkAt(long uptimeMillis) {
        if (running && !handler.hasCallbacks(update)) {
            handler.postAtTime(update, uptimeMillis);
        }
    }

    boolean takeBrightnessEvent() {
        boolean changed = brightnessEvent;
        brightnessEvent = false;
        return changed;
    }

    @Override
    public void onDisplayChanged(int displayId) {
        if (running && displayId == Display.DEFAULT_DISPLAY) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                brightnessEvent = true;
            }
            requestUpdate();
        }
    }

    @Override
    public void onDisplayAdded(int displayId) {
    }

    @Override
    public void onDisplayRemoved(int displayId) {
    }
}
