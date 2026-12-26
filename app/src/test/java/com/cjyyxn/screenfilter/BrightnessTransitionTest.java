package com.cjyyxn.screenfilter;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class BrightnessTransitionTest {
    @Test
    public void systemSliderKeepsWindowOverrideDisabled() {
        BrightnessTransition fade = new BrightnessTransition(-1, 0.1f, -1, 0.9f);
        assertEquals(0.1f, fade.alpha(0), 0);
        assertEquals(0.5f, fade.alpha(0.5f), 0.0001f);
        assertEquals(0.9f, fade.alpha(1), 0);
        for (int step = 0; step <= 10; step++) {
            assertEquals(-1, fade.brightness(step / 10f), 0);
        }
    }

    @Test
    public void legacyFadeRespectsMinimumAndCanReverseMidway() {
        BrightnessTransition dim = new BrightnessTransition(0.9f, 0, 0.4f, 0.7f);
        float previous = 1;
        for (int step = 0; step <= 10; step++) {
            float t = step / 10f;
            float b = dim.brightness(t);
            assertTrue(b >= 0.4f && b <= previous);
            previous = b;
        }
        BrightnessTransition reversed = new BrightnessTransition(dim.brightness(0.5f), dim.alpha(0.5f), 1, 0);
        assertEquals(dim.alpha(0.5f), reversed.alpha(0), 0);
        assertEquals(1, reversed.brightness(1), 0);
        assertEquals(0, reversed.alpha(1), 0);
    }

    @Test
    public void previewOverridesAreNeverInterpolatedThroughNegativeValues() {
        assertEquals(-1, new BrightnessTransition(0.25f, 0, -1, 0.3f).brightness(0.1f), 0);
        assertEquals(0.8f, new BrightnessTransition(-1, 0, 0.8f, 0).brightness(0.1f), 0);
    }
}
