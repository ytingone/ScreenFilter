package com.cjyyxn.screenfilter;

final class BrightnessTransition {
    private final float startBrightness;
    private final float startAlpha;
    final float targetBrightness;
    final float targetAlpha;

    BrightnessTransition(float startBrightness, float startAlpha, float targetBrightness, float targetAlpha) {
        this.startBrightness = startBrightness;
        this.startAlpha = startAlpha;
        this.targetBrightness = targetBrightness;
        this.targetAlpha = targetAlpha;
    }

    float brightness(float fraction) {
        // -1 表示跟随系统，不能作为实际亮度参与插值。
        if (startBrightness < 0 || targetBrightness < 0 || fraction >= 1) {
            return targetBrightness;
        }
        return startBrightness + (targetBrightness - startBrightness) * fraction;
    }

    float alpha(float fraction) {
        return fraction >= 1 ? targetAlpha : startAlpha + (targetAlpha - startAlpha) * fraction;
    }
}
