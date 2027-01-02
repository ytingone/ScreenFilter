package com.cjyyxn.screenfilter;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class BrightnessManagerTest {
    @Test
    public void unavailableBrightnessRetriesDoubleUpToFiveSeconds() {
        long delay = 0;
        for (long expected : new long[]{200, 400, 800, 1600, 3200, 5000, 5000}) {
            delay = BrightnessManager.nextRetryDelayMs(delay);
            assertEquals(expected, delay);
        }
    }

    @Test
    public void raisedThresholdHoldsLastPointThroughSunlightBoundary() {
        List<float[]> points = Arrays.asList(new float[]{0, 0f}, new float[]{5000, 0.75f});
        assertEquals(0.375f, BrightnessManager.calculateBrightnessByLight(2500, points, 6000), 0.00001f);
        for (float lux : new float[]{5000, 5500, 6000}) {
            assertEquals(0.75f, BrightnessManager.calculateBrightnessByLight(lux, points, 6000), 0.00001f);
        }
        assertEquals(1f, BrightnessManager.calculateBrightnessByLight(6001, points, 6000), 0f);
        assertEquals(1f, BrightnessManager.calculateBrightnessByLight(4500, points, 4000), 0f);
    }

    @Test
    public void onlyExtendACurveOnceItsLastPointIsReached() {
        List<float[]> single = Collections.singletonList(new float[]{500, 0.6f});
        assertEquals(0f, BrightnessManager.calculateBrightnessByLight(400, single, 6000), 0f);
        assertEquals(0.6f, BrightnessManager.calculateBrightnessByLight(500, single, 6000), 0f);
        assertEquals(0.6f, BrightnessManager.calculateBrightnessByLight(501, single, 6000), 0f);
        assertEquals(0f, BrightnessManager.calculateBrightnessByLight(500, Collections.emptyList(), 6000), 0f);
    }
}
