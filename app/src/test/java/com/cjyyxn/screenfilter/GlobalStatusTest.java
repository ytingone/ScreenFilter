package com.cjyyxn.screenfilter;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GlobalStatusTest {
    @Test
    public void invalidLightReadingsKeepLastValidLux() {
        float original = GlobalStatus.light;
        try {
            assertTrue(GlobalStatus.trySetRawLight(10f));
            for (float lux : new float[]{Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -1f}) {
                assertFalse(GlobalStatus.trySetRawLight(lux));
                assertEquals(10f, GlobalStatus.light, 0f);
            }
            assertTrue(GlobalStatus.trySetRawLight(0f));
            assertEquals(0f, GlobalStatus.light, 0f);
        } finally {
            GlobalStatus.light = original;
        }
    }
}
