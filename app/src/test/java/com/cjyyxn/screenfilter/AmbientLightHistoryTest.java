package com.cjyyxn.screenfilter;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class AmbientLightHistoryTest {
    @Test
    public void firstSampleAndSustainedChangesTakeEffectQuickly() {
        AmbientLightHistory history = new AmbientLightHistory();
        assertEquals(80f, history.add(80, 0), 0);
        assertEquals(80f, history.add(5000, 100), 0);
        assertEquals(4800f, history.add(4800, 200), 0);
        assertEquals(5000f, history.add(5100, 300), 0);
    }

    @Test
    public void rejectsShortShadowsAndForgetsStaleSpikes() {
        AmbientLightHistory history = new AmbientLightHistory();
        history.add(80, 0);
        assertEquals(80f, history.add(0, 50), 0);
        assertEquals(80f, history.add(80, 100), 0);
        assertEquals(80f, history.add(0, 5000), 0);
        assertEquals(0f, history.settle(), 0);
        assertEquals(0f, history.add(10000, 6000), 0);
    }

    @Test
    public void wakeStartsFreshEvenAfterDirectSunlight() {
        AmbientLightHistory history = new AmbientLightHistory();
        history.add(10000, 0);
        history.add(5000, 200);
        history.clear();
        assertTrue(Float.isNaN(history.current()));
        assertEquals(1f, history.add(1, 300), 0);
    }
}
