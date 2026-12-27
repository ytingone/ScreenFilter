package com.cjyyxn.screenfilter;

// 在线性亮度下平滑调节，Android 17 起另记下取整后的滑块请求。
final class BrightnessSmoother {
    private final boolean percentage;
    private float lastRequest = Float.NaN;
    private float brightness;

    BrightnessSmoother(boolean percentage) {
        this.percentage = percentage;
    }

    void clear() {
        lastRequest = Float.NaN;
    }

    void reset(float slider) {
        lastRequest = slider;
        brightness = percentage ? BrightnessFloor.toLinear(slider) : slider;
    }

    float brightness() {
        return brightness;
    }

    float slider() {
        return percentage ? lastRequest : brightness;
    }

    private void setLinear(float value) {
        brightness = value;
        if (percentage) {
            // 下次读到本次写出的进度时继续平滑，不能当作用户拖动。
            lastRequest = BrightnessFloor.roundedSlider(value);
        }
    }

    private boolean outsideTolerance(float target, float increase, float decrease) {
        return target < brightness - decrease || target > brightness + increase;
    }

    // 返回是否需要在没有新光照或亮度事件时继续调节。
    boolean step(float requested, float target, float increase, float decrease) {
        if (requested != lastRequest) {
            reset(requested);
            if (brightness < target - increase) {
                setLinear(target - increase * AppConfig.BRIGHTNESS_ADJUSTMENT_FACTOR);
            } else if (brightness > target + decrease) {
                setLinear(target + decrease * AppConfig.BRIGHTNESS_ADJUSTMENT_FACTOR);
            }
            return false;
        }

        if (!outsideTolerance(target, increase, decrease)) {
            return false;
        }
        float goal = percentage ? BrightnessFloor.roundedSlider(target) : target;
        // 同一刻度内的中间值无需等待下一次回调，只提交下一格可见的变化。
        do {
            float next = (target + brightness) / 2;
            // 零容差下，浮点中点可能舍入回原值。
            setLinear(next == brightness ? target : next);
            if (slider() == goal || !outsideTolerance(target, increase, decrease)) {
                return false;
            }
        } while (percentage && lastRequest == requested);
        return true;
    }
}
