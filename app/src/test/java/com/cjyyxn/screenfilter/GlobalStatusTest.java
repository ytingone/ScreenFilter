package com.cjyyxn.screenfilter;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class GlobalStatusTest {
    @Test
    public void invalidLightReadingsKeepLastValidLux() {
        float original = GlobalStatus.light;
        try {
            GlobalStatus.light = 10f;
            for (float lux : new float[]{Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -1f}) {
                GlobalStatus.onLightChanged(lux);
                assertEquals(10f, GlobalStatus.light, 0f);
            }
        } finally {
            GlobalStatus.light = original;
        }
    }
}
