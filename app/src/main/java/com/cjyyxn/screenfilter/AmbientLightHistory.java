package com.cjyyxn.screenfilter;

// 取最近三个样本的中值，过滤手指短暂遮挡和单次强光。
final class AmbientLightHistory {
    static final long SETTLE_MS = 600;
    private float previous;
    private float latest;
    private float filtered = Float.NaN;
    private long lastTime;

    float add(float lux, long now) {
        if (Float.isNaN(filtered)) {
            previous = latest = filtered = lux;
        } else {
            if (now - lastTime >= SETTLE_MS) {
                settle();
            }
            float low = Math.min(previous, latest);
            float high = Math.max(previous, latest);
            filtered = Math.max(low, Math.min(high, lux));
            previous = latest;
            latest = lux;
        }
        lastTime = now;
        return filtered;
    }

    // 光照传感器可能只在数值变化时上报，静止后采用最后一次读数。
    float settle() {
        previous = filtered = latest;
        return filtered;
    }

    float current() {
        return filtered;
    }

    void clear() {
        filtered = Float.NaN;
    }
}
