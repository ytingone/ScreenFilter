package com.cjyyxn.screenfilter;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BrightnessSmootherTest {
    private final BrightnessSmoother smoother = new BrightnessSmoother(true);

    @Test
    public void belowMinimumStepsDoNotTreatTheirOwnRoundedRequestsAsUserInput() {
        BrightnessFloor floor = new BrightnessFloor();
        floor.refreshManual(0, 0.5f, 0);
        smoother.reset(0f);

        assertTrue(smoother.step(0f, 0.08f, 0.01f, 0.01f));
        assertEquals(0.04f, smoother.brightness(), 0.00001f);
        assertEquals(0.346f, smoother.slider(), 0f);
        assertEquals(346, floor.update(346, 0, 0.5f, 0));
        assertEquals(1f / 12f, floor.windowBrightness(), 0.00001f);

        assertTrue(smoother.step(floor.requestedProgress(346) / 1000f, 0.08f, 0.01f, 0.01f));
        assertEquals(0.06f, smoother.brightness(), 0.00001f);
        assertEquals(0.424f, smoother.slider(), 0f);
    }

    @Test
    public void newUserRequestStillUsesTheAppropriateSideOfTheToleranceBand() {
        smoother.reset(0f);
        assertTrue(smoother.step(0f, 0.08f, 0.01f, 0.02f));
        assertFalse(smoother.step(0.25f, 0.08f, 0.01f, 0.02f));
        assertEquals(0.0729f, smoother.brightness(), 0.00001f);
        assertFalse(smoother.step(0.8f, 0.08f, 0.01f, 0.02f));
        assertEquals(0.0942f, smoother.brightness(), 0.00001f);
        assertFalse(smoother.step(0.5f, 0.08f, 0.01f, 0.02f));
        assertEquals(1f / 12f, smoother.brightness(), 0.00001f);
    }

    @Test
    public void zeroToleranceStopsAtTheRepresentableTarget() {
        smoother.reset(1f);
        assertFalse(smoother.step(1f, 0.9975f, 0f, 0f));
        assertEquals(1f, smoother.slider(), 0f);
        smoother.reset(0.001f);
        assertFalse(smoother.step(0.001f, 0f, 0f, 0f));
        assertEquals(0f, smoother.slider(), 0f);
    }

    @Test
    public void zeroToleranceReachesTheCorrectSideOfAHalfStep() {
        float target = BrightnessFloor.toLinear(0.0035f);
        smoother.reset(0f);
        assertTrue(smoother.step(0f, target, 0f, 0f));
        assertEquals(0.002f, smoother.slider(), 0f);
        assertTrue(smoother.step(0.002f, target, 0f, 0f));
        assertEquals(0.003f, smoother.slider(), 0f);
        assertFalse(smoother.step(0.003f, target, 0f, 0f));
        assertEquals(0.004f, smoother.slider(), 0f);
    }

    @Test
    public void skipRepeatedStepsWithoutSkippingAnIntermediateSliderPosition() {
        smoother.reset(0.003f);
        assertTrue(smoother.step(0.003f, 0f, 0f, 0f));
        assertEquals(0.002f, smoother.slider(), 0f);
        assertTrue(smoother.step(0.002f, 0f, 0f, 0f));
        assertEquals(0.001f, smoother.slider(), 0f);
        assertFalse(smoother.step(0.001f, 0f, 0f, 0f));
        assertEquals(0f, smoother.slider(), 0f);
    }

    @Test
    public void opacityCapDoesNotRequireVisibleChangesToFinishSmoothing() {
        BrightnessFloor floor = new BrightnessFloor();
        smoother.reset(0.1f);
        for (int step = 0; step < 20; step++) {
            int previous = Math.round(smoother.slider() * 1000);
            boolean more = smoother.step(smoother.slider(), 0f, 0f, 0f);
            int progress = Math.round(smoother.slider() * 1000);
            assertEquals(progress, floor.update(progress, previous, 0.5f, step * 200L));
            assertEquals(1f / 12f, floor.windowBrightness(), 0.00001f);
            assertEquals(0.8f, floor.opacity(0.8f, true), 0f);
            if (!more) {
                assertEquals(0f, smoother.slider(), 0f);
                return;
            }
        }
        throw new AssertionError("Still scheduling updates at the opacity cap");
    }

    @Test
    public void resumingAfterSunlightUsesTheCurrentSliderEvenIfItMatchesTheOldRequest() {
        smoother.reset(0.5f);
        smoother.clear();
        assertFalse(smoother.step(0.5f, 0.5f, 0.01f, 0.01f));
        assertEquals(0.4929f, smoother.brightness(), 0.00001f);
    }

    @Test
    public void legacyReadbackAfterTheFirstMidpointUsesTheSelectionBand() {
        for (int max : new int[]{128, 255}) {
            BrightnessSmoother legacy = new BrightnessSmoother(false);
            float start = Math.round(0.54f * max) / (float) max;
            float target = 0.066f;
            legacy.reset(start);
            assertTrue(legacy.step(start, target, 0.04f, 0.21f));
            assertEquals((start + target) / 2, legacy.brightness(), 0f);

            float readback = Math.round(legacy.brightness() * max) / (float) max;
            assertTrue(readback > target + 0.21f);
            assertFalse(legacy.step(readback, target, 0.04f, 0.21f));
            assertEquals(target + 0.71f * 0.21f, legacy.brightness(), 0.00001f);
        }
    }

    @Test
    public void legacyWindowUsesLinearBrightnessWithoutSliderConversion() {
        BrightnessSmoother legacy = new BrightnessSmoother(false);
        legacy.reset(0.2f);
        assertTrue(legacy.step(0.2f, 0.8f, 0.01f, 0.01f));
        assertEquals(0.5f, legacy.brightness(), 0f);
    }
}
