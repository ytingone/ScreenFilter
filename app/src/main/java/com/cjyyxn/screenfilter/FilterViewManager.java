package com.cjyyxn.screenfilter;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.MainThread;

public class FilterViewManager {

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Context context;
    private final WindowManager windowManager;
    private final WindowManager.LayoutParams layoutParams;
    private final FilterView filterView;
    /**
     * 滤镜处于开启状态，为 true
     */
    public volatile boolean isOpen;
    private volatile float alpha = 0f;

    public FilterViewManager(Context c) {
        // 这里假设传入的 Context 有无障碍权限，后面的代码不对无障碍权限进行检验

        isOpen = false;
        context = c;
        windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        layoutParams = createLayoutParams();
        filterView = new FilterView(context);
    }

    static WindowManager.LayoutParams createLayoutParams() {
        WindowManager.LayoutParams layoutParams = new WindowManager.LayoutParams();
        layoutParams.type = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
        // 由窗口管理器在旋转、折叠或分辨率变化时重新布局，覆盖系统栏和挖孔区域。
        layoutParams.width = WindowManager.LayoutParams.MATCH_PARENT;
        layoutParams.height = WindowManager.LayoutParams.MATCH_PARENT;
        layoutParams.format = PixelFormat.TRANSLUCENT;
        layoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE |
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN |
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            layoutParams.setFitInsetsTypes(0);
            layoutParams.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        } else {
            layoutParams.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            layoutParams.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return layoutParams;
    }

    public void open() {
        mainHandler.post(() -> {
            // 在UI线程中更新UI组件
            if (!isOpen) {
                windowManager.addView(filterView, layoutParams);
                isOpen = true;
            }
        });
    }

    public void close() {
        mainHandler.post(this::removeWindow);
    }

    @MainThread
    void dispose() {
        mainHandler.removeCallbacksAndMessages(null);
        removeWindow();
    }

    @MainThread
    private void removeWindow() {
        if (isOpen) {
            windowManager.removeView(filterView);
            isOpen = false;
        }
    }

    public float getAlpha() {
        if (isOpen) {
            return alpha;
        } else {
            return -1f;
        }
    }

    public void setAlpha(float alpha) {
        mainHandler.post(() -> {
            // 在UI线程中更新UI组件
            float a = Math.min(1f, Math.max(0f, alpha));
            if (isOpen && Float.compare(this.alpha, a) != 0) {
                filterView.setAlpha(a);
                this.alpha = a;
            }
        });
    }

    @MainThread
    public float getHardwareBrightness() {
        if (isOpen) {
            return layoutParams.screenBrightness;
        } else {
            return -1f;
        }
    }

    public void setHardwareBrightness(float brightness) {
        setWindowBrightness(Math.min(1f, Math.max(0f, brightness)));
    }

    public void followSystemBrightness() {
        setWindowBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
    }

    @MainThread
    public boolean followsSystemBrightness() {
        return isOpen && layoutParams.screenBrightness == WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
    }

    private void setWindowBrightness(float brightness) {
        mainHandler.post(() -> {
            // 等前面的窗口更新执行后再比较，避免丢失紧接着的恢复请求。
            if (isOpen && Float.compare(layoutParams.screenBrightness, brightness) != 0) {
                // layoutParams.screenBrightness 会覆盖系统亮度设置
                layoutParams.screenBrightness = brightness;
                windowManager.updateViewLayout(filterView, layoutParams);
            }
        });
    }

    private static class FilterView extends View {

        public FilterView(Context context) {
            super(context);
            setBackgroundColor(Color.BLACK);
            setAlpha(0f);
        }

        @Override
        public void setAlpha(float alpha) {
            super.setAlpha(alpha);
            invalidate();
        }
    }
}
