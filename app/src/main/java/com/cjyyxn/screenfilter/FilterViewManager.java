package com.cjyyxn.screenfilter;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.MainThread;
import androidx.core.view.OneShotPreDrawListener;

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
    private boolean firstFrame;
    private OneShotPreDrawListener pendingRenewal;
    private float pendingBrightness;
    private BrightnessTransition transition;
    private final ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);

    public FilterViewManager(Context c) {
        // 这里假设传入的 Context 有无障碍权限，后面的代码不对无障碍权限进行检验

        isOpen = false;
        context = c;
        windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        layoutParams = createLayoutParams();
        filterView = new FilterView(context);
        animator.setDuration(220);
        animator.addUpdateListener(animation -> {
            float t = animation.getAnimatedFraction();
            applyWindowBrightness(transition.brightness(t));
            applyAlpha(transition.alpha(t));
            if (t >= 1f) {
                GlobalStatus.notifyBrightnessChanged();
            }
        });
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
                firstFrame = true;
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
        animator.cancel();
        if (pendingRenewal != null) {
            pendingRenewal.removeListener();
            pendingRenewal = null;
        }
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
            animator.cancel();
            applyAlpha(alpha);
        });
    }

    private void applyAlpha(float value) {
        value = Math.min(AppConfig.MAX_FILTER_OPACITY, Math.max(0f, value));
        if (isOpen && alpha != value) {
            filterView.setAlpha(value);
            alpha = value;
        }
        firstFrame = false;
    }

    void animateBrightness(float brightness, float opacity) {
        mainHandler.post(() -> {
            if (!isOpen) {
                return;
            }
            float current = layoutParams.screenBrightness;
            boolean immediate = firstFrame || alpha > AppConfig.getMaxFilterOpacity()
                    || (current >= 0 && current < GlobalStatus.sliderToLinear(AppConfig.getMinHardwareBrightness()));
            if (!immediate && animator.isStarted() && transition.targetBrightness == brightness
                    && transition.targetAlpha == opacity) {
                return;
            }
            animator.cancel();
            if (immediate || (current == brightness && alpha == opacity)) {
                applyWindowBrightness(brightness);
                applyAlpha(opacity);
                return;
            }
            transition = new BrightnessTransition(current, alpha, brightness, opacity);
            animator.start();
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

    void renewWindowBrightness() {
        mainHandler.post(() -> {
            if (!isOpen || layoutParams.screenBrightness < 0) {
                return;
            }
            // 两次修改若在同一轮布局前提交，系统会合并它们。保留滤镜，只释放窗口亮度。
            pendingBrightness = layoutParams.screenBrightness;
            applyWindowBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
            pendingRenewal = OneShotPreDrawListener.add(filterView, () -> {
                pendingRenewal = null;
                applyWindowBrightness(pendingBrightness);
            });
        });
    }

    @MainThread
    public boolean followsSystemBrightness() {
        return isOpen && layoutParams.screenBrightness == WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
    }

    private void setWindowBrightness(float brightness) {
        mainHandler.post(() -> {
            animator.cancel();
            applyWindowBrightness(brightness);
        });
    }

    private void applyWindowBrightness(float brightness) {
        if (pendingRenewal != null) {
            // 等待布局时仍接收最新目标，包括用户已将亮度调到下限以上的情况。
            pendingBrightness = brightness;
        } else if (isOpen && layoutParams.screenBrightness != brightness) {
            layoutParams.screenBrightness = brightness;
            windowManager.updateViewLayout(filterView, layoutParams);
        }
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
