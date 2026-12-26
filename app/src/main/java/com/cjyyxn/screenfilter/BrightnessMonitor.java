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
import android.provider.Settings;
import android.view.Display;

final class BrightnessMonitor implements DisplayManager.DisplayListener {
    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable update;
    private boolean running;
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            // 电源广播与显示状态变化可能乱序，由更新任务读取最新状态。
            requestUpdate();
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            long events = DisplayManager.EVENT_TYPE_DISPLAY_STATE;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                events |= DisplayManager.EVENT_TYPE_DISPLAY_BRIGHTNESS;
            }
            displays.registerDisplayListener(context.getMainExecutor(), events, this);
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
        handler.removeCallbacksAndMessages(null);
        context.getContentResolver().unregisterContentObserver(settingsObserver);
        context.getSystemService(DisplayManager.class).unregisterDisplayListener(this);
        context.unregisterReceiver(screenReceiver);
        context.getSystemService(AppOpsManager.class).stopWatchingMode(permissionObserver);
    }

    // 同一轮的事件只处理一次，新事件也会取代尚未执行的延迟检查。
    void requestUpdate() {
        if (running) {
            handler.removeCallbacks(update);
            handler.post(update);
        }
    }

    void checkLater() {
        if (running && !handler.hasCallbacks(update)) {
            handler.postDelayed(update, 200);
        }
    }

    @Override
    public void onDisplayChanged(int displayId) {
        if (displayId == Display.DEFAULT_DISPLAY) {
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
