package com.cjyyxn.screenfilter;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BrightnessFloorTest {
    private final BrightnessFloor floor = new BrightnessFloor();

    @Test
    public void percentageMustBeValidBeforeRounding() {
        for (float percent : new float[]{-1f, -0.01f, 100.01f, Float.NaN,
                Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            assertEquals(-1, BrightnessFloor.progressFromPercent(percent));
        }
        assertEquals(0, BrightnessFloor.progressFromPercent(0f));
        assertEquals(50, BrightnessFloor.progressFromPercent(5.04f));
        assertEquals(51, BrightnessFloor.progressFromPercent(5.06f));
        assertEquals(1000, BrightnessFloor.progressFromPercent(100f));
    }

    @Test
    public void unavailableReadingKeepsTheLastRequestEvenDuringReversal() {
        floor.refreshManual(50, 0.5f, 0);
        assertEquals(50, floor.requestedProgress(-1));
        floor.update(300, 50, 0.5f, 10);
        floor.update(100, 50, 0.5f, 20);
        assertEquals(100, floor.requestedProgress(-1));
        assertEquals(220, floor.nextCheckAt());
        assertEquals(100, floor.requestedProgress(300));
    }

    @Test
    public void zeroSliderCannotMakeTheFilterFullyOpaque() {
        floor.refreshManual(0, 0.5f, 0);
        for (boolean intelligent : new boolean[]{false, true}) {
            assertEquals(0.99f, floor.opacity(1f, intelligent), 0f);
            assertEquals(0.9f, floor.opacity(0.9f, intelligent), 0f);
        }
    }

    @Test
    public void quickSettingsChangeBelowMinimumRenewsOverrideOnceWithoutClearingOpacity() {
        floor.refreshManual(250, 0.5f, 0);
        assertTrue(floor.shouldRenewOverride(100));
        assertEquals(100, floor.refreshManual(100, 0.5f, 10));
        assertTrue(floor.opacity(0.9f, false) > 0f);
        assertEquals(1f / 12f, floor.windowBrightness(), 0.00001f);
        // 释放和恢复窗口也会产生亮度回调，不能引发循环。
        assertFalse(floor.shouldRenewOverride(100));
        assertEquals(100, floor.refreshManual(100, 0.5f, 20));
        assertFalse(floor.shouldRenewOverride(100));
        assertTrue(floor.shouldRenewOverride(200));
        assertFalse(floor.shouldRenewOverride(500));
        assertFalse(floor.shouldRenewOverride(800));
    }

    @Test
    public void ownWritesWakeAndOpeningDoNotRenewAnOverride() {
        assertFalse(floor.shouldRenewOverride(100));
        floor.refreshManual(800, 0.5f, 0);
        assertFalse(floor.shouldRenewOverride(100));
        floor.refreshManual(100, 0.5f, 10);
        assertEquals(200, floor.update(200, 100, 0.5f, 20));
        assertFalse(floor.shouldRenewOverride(100));
        assertFalse(floor.shouldRenewOverride(200));
        assertTrue(floor.shouldRenewOverride(300));
        floor.onScreenOff();
        assertFalse(floor.shouldRenewOverride(300));
        floor.clear();
        assertFalse(floor.shouldRenewOverride(100));
    }

    @Test
    public void quickSettingsCanStayBelowTheMinimumWithoutAnyWriteBack() {
        for (int p : new int[]{100, 100, 200, 150, 100}) {
            assertEquals(p, floor.refreshManual(p, 0.5f, 0));
            assertEquals(-1, floor.update(p, p, 0.5f, 0));
            assertEquals(p, floor.requestedProgress(p));
            assertEquals(0, floor.nextCheckAt());
            assertEquals(1f / 12f, floor.windowBrightness(), 0.00001f);
            assertTrue(floor.opacity(0.9f, false) > 0f);
        }
    }

    @Test
    public void appSliderWritesTheRequestEvenBelowTheMinimum() {
        assertEquals(100, floor.update(100, 900, 0.5f, 0));
        assertEquals(100, floor.requestedProgress(900));
        assertEquals(1f / 12f, floor.windowBrightness(), 0.00001f);
        assertEquals(100, floor.refreshManual(100, 0.5f, 20));
        assertEquals(0, floor.nextCheckAt());
        assertEquals(250, floor.update(250, 100, 0.5f, 30));
        assertEquals(250, floor.refreshManual(250, 0.5f, 40));
        assertEquals(600, floor.update(600, 250, 0.5f, 50));
        assertEquals(-1f, floor.windowBrightness(), 0f);
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
    }

    @Test
    public void quickSettingsCanMoveOneStepEitherSideOfTheFloor() {
        for (int p : new int[]{500, 499, 500, 501, 499, 501}) {
            assertEquals(p, floor.refreshManual(p, 0.5f, 0));
            assertEquals(p, floor.requestedProgress(p));
            assertEquals(p < 500 ? 1f / 12f : -1f, floor.windowBrightness(), 0.00001f);
            assertEquals(p < 500, floor.opacity(0.8f, false) > 0f);
            assertEquals(0, floor.nextCheckAt());
        }
    }

    @Test
    public void manualSliderUsesAndroidCurveUpToMinimum() {
        floor.update(0, 0, 0.94f, 0);
        assertEquals(0.9f, floor.opacity(0.9f, false), 0f);
        floor.update(50, 940, 0.94f, 0);
        assertEquals(0.8944f, floor.opacity(0.9f, false), 0.001f);
        floor.update(500, 940, 0.94f, 0);
        assertEquals(0.647f, floor.opacity(0.9f, false), 0.002f);
        floor.update(940, 940, 0.94f, 0);
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
        assertEquals(-1f, floor.windowBrightness(), 0f);
    }

    @Test
    public void bothSlidersStayMonotonicAcrossMinimums() {
        for (int minimum : new int[]{0, 10, 500, 940, 1000}) {
            float previous = 1f;
            for (int p = 0; p <= 1000; p++) {
                float min = minimum / 1000f;
                BrightnessFloor external = new BrightnessFloor();
                assertEquals(p, external.refreshManual(p, min, 0));
                assertEquals(0, external.nextCheckAt());
                assertEquals(p, floor.update(p, p == 0 ? 1000 : p - 1, min, 0));
                assertEquals(p < minimum ? BrightnessFloor.toLinear(min) : -1f, floor.windowBrightness(), 0f);
                assertEquals(floor.windowBrightness(), external.windowBrightness(), 0f);
                float opacity = floor.opacity(0.9f, false);
                assertEquals(opacity, external.opacity(0.9f, false), 0f);
                assertTrue(opacity >= 0f && opacity <= previous);
                if (p >= minimum) {
                    assertEquals(0f, opacity, 0f);
                }
                previous = opacity;
            }
        }
    }

    @Test
    public void intelligentBrightnessUsesRelativeLinearLightAndCapsOpacity() {
        floor.update(250, 500, 0.5f, 0);
        assertEquals(0.5f, floor.opacity(0.9f, true), 0.00001f);
        floor.update(1, 500, 0.5f, 0);
        assertEquals(0.9f, floor.opacity(0.9f, true), 0f);
        floor.update(0, 500, 0f, 0);
        assertEquals(0f, floor.opacity(0.9f, true), 0f);
    }

    @Test
    public void intelligentBrightnessConvertsBothWaysInTheCurrentRange() {
        assertEquals(1f / 12f, BrightnessFloor.toLinear(0.5f), 0.00001f);
        assertEquals(0.87164f, BrightnessFloor.toSlider(0.5f), 0.0001f);
        assertEquals(1f, BrightnessFloor.toLinear(1f), 0f);
        for (int p = 0; p <= 1000; p++) {
            float slider = p / 1000f;
            assertEquals(slider, BrightnessFloor.toSlider(BrightnessFloor.toLinear(slider)), 0.00001f);
        }
    }

    @Test
    public void missingWriteCallbackRechecksOnceAndAcceptsSystemValue() {
        assertEquals(50, floor.update(50, 900, 0.7f, 0));
        assertEquals(200, floor.nextCheckAt());
        for (int now = 0; now < 200; now += 10) {
            assertEquals(50, floor.requestedProgress(900));
            assertEquals(50, floor.refreshManual(900, 0.7f, now));
            assertEquals(200, floor.nextCheckAt());
        }
        assertEquals(900, floor.refreshManual(900, 0.7f, 200));
        assertEquals(0, floor.nextCheckAt());
        assertEquals(-1f, floor.windowBrightness(), 0f);
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
        assertEquals(50, floor.refreshManual(50, 0.7f, 250));
        assertTrue(floor.opacity(0.9f, false) > 0f);
    }

    @Test
    public void repeatedIntelligentRequestDoesNotStartAWriteLoop() {
        assertEquals(50, floor.update(50, 900, 0.7f, 0));
        assertEquals(-1, floor.update(50, 900, 0.7f, 100));
        assertEquals(200, floor.nextCheckAt());
        assertEquals(-1, floor.update(50, 900, 0.7f, 200));
        assertEquals(0, floor.nextCheckAt());
        assertEquals(900, floor.requestedProgress(900));
        assertEquals(-1f, floor.windowBrightness(), 0f);
    }

    @Test
    public void quickSettingsCanDimAndRaiseEvenDuringPendingWrite() {
        for (int p : new int[]{0, 100, 700, 1000}) {
            assertEquals(50, floor.update(50, 300, 0.7f, 0));
            assertEquals(p, floor.requestedProgress(p));
            assertEquals(p, floor.refreshManual(p, 0.7f, 10));
            assertEquals(p < 700, floor.opacity(0.9f, false) > 0f);
            assertEquals(0, floor.nextCheckAt());
        }
    }

    @Test
    public void delayedAppRaiseCannotCancelNewerDimming() {
        assertEquals(1000, floor.update(1000, 50, 0.7f, 0));
        assertEquals(1000, floor.requestedProgress(50));
        assertEquals(50, floor.update(50, 50, 0.7f, 10));
        assertEquals(50, floor.requestedProgress(1000));
        assertEquals(50, floor.refreshManual(1000, 0.7f, 20));
        assertTrue(floor.opacity(0.9f, false) > 0f);
        assertEquals(50, floor.refreshManual(50, 0.7f, 30));
        assertEquals(1000, floor.requestedProgress(1000));
    }

    @Test
    public void dimmingSupersedesPendingRaiseWhenPreviousTargetArrives() {
        assertEquals(300, floor.update(300, 100, 0.5f, 0));
        assertEquals(800, floor.update(800, 100, 0.5f, 10));
        assertEquals(50, floor.update(50, 300, 0.5f, 20));
        assertEquals(50, floor.refreshManual(800, 0.5f, 30));
        assertEquals(50, floor.refreshManual(50, 0.5f, 40));
        assertEquals(0, floor.nextCheckAt());
        assertTrue(floor.opacity(0.9f, false) > 0f);
    }

    @Test
    public void wakeTransientReturningToRequestKeepsDimming() {
        floor.refreshManual(50, 0.5f, 0);
        float opacity = floor.opacity(0.9f, false);
        floor.onScreenOff();

        assertEquals(50, floor.refreshManual(501, 0.5f, 1000));
        assertEquals(50, floor.requestedProgress(501));
        assertEquals(opacity, floor.opacity(0.9f, false), 0f);
        assertEquals(50, floor.refreshManual(50, 0.5f, 1100));
        assertEquals(50, floor.refreshManual(50, 0.5f, 1300));
        assertEquals(opacity, floor.opacity(0.9f, false), 0f);
        assertEquals(0, floor.nextCheckAt());
        assertEquals(501, floor.refreshManual(501, 0.5f, 1301));
    }

    @Test
    public void onlyDistinctWakeReadingsRestartTheQuietInterval() {
        floor.refreshManual(50, 0.5f, 0);
        floor.onScreenOff();
        assertEquals(50, floor.refreshManual(500, 0.5f, 0));
        assertEquals(200, floor.nextCheckAt());
        assertEquals(50, floor.refreshManual(498, 0.5f, 100));
        assertEquals(300, floor.nextCheckAt());
        assertEquals(50, floor.refreshManual(600, 0.5f, 180));
        assertEquals(50, floor.refreshManual(600, 0.5f, 379));
        assertEquals(50, floor.requestedProgress(600));
        assertEquals(380, floor.nextCheckAt());
        assertEquals(600, floor.refreshManual(600, 0.5f, 380));
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
        assertEquals(-1f, floor.windowBrightness(), 0f);
        assertEquals(0, floor.nextCheckAt());
    }

    @Test
    public void anotherSleepRestartsRecoveryAndStableDimmingReappliesTheFloor() {
        floor.refreshManual(50, 0.5f, 0);
        floor.onScreenOff();
        assertEquals(50, floor.refreshManual(300, 0.5f, 0));
        floor.onScreenOff();
        assertEquals(0, floor.nextCheckAt());
        assertEquals(50, floor.refreshManual(300, 0.5f, 1000));
        assertEquals(50, floor.requestedProgress(300));
        assertEquals(300, floor.refreshManual(300, 0.5f, 1200));
        assertEquals(1f / 12f, floor.windowBrightness(), 0.00001f);
        assertEquals(0, floor.nextCheckAt());
    }

    @Test
    public void explicitSelectionAndMinimumChangeApplyDuringWake() {
        floor.refreshManual(50, 0.5f, 0);
        floor.onScreenOff();
        floor.refreshManual(501, 0.5f, 0);
        assertEquals(50, floor.refreshManual(501, 0f, 10));
        assertEquals(-1f, floor.windowBrightness(), 0f);
        assertEquals(800, floor.update(800, 501, 0.5f, 20));
        assertEquals(800, floor.requestedProgress(501));
        assertEquals(800, floor.refreshManual(800, 0.5f, 30));
        assertEquals(0, floor.nextCheckAt());
    }

    @Test
    public void wakeWithoutRetainedDimmingAcceptsQuickSettingsImmediately() {
        floor.onScreenOff();
        assertEquals(800, floor.refreshManual(800, 0.5f, 0));
        floor.onScreenOff();
        assertEquals(300, floor.refreshManual(300, 0.5f, 1000));
        assertEquals(300, floor.requestedProgress(300));
        assertEquals(0, floor.nextCheckAt());
        assertEquals(800, floor.refreshManual(800, 0.5f, 1001));
    }

    @Test
    public void minimumCanChangeOrBeDisabledWhileDimmed() {
        floor.refreshManual(200, 0.5f, 0);
        assertEquals(200, floor.refreshManual(200, 0.73f, 10));
        assertEquals(BrightnessFloor.toLinear(0.73f), floor.windowBrightness(), 0f);
        assertEquals(200, floor.refreshManual(200, 0f, 20));
        assertEquals(-1f, floor.windowBrightness(), 0f);
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
        assertEquals(0, floor.nextCheckAt());
    }

    @Test
    public void closingDiscardsPendingWritesAndOverridesWithoutRestoringTheSlider() {
        assertEquals(50, floor.update(50, 300, 0.5f, 0));
        floor.clear();
        assertEquals(0, floor.nextCheckAt());
        assertEquals(300, floor.requestedProgress(300));
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
        assertEquals(-1f, floor.windowBrightness(), 0f);
        assertEquals(150, floor.refreshManual(150, 0.5f, 0));
        floor.onScreenOff();
        floor.refreshManual(600, 0.5f, 0);
        floor.clear();
        assertEquals(600, floor.requestedProgress(600));
        assertEquals(0, floor.nextCheckAt());
    }
}
