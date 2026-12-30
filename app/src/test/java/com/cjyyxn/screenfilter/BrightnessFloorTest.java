package com.cjyyxn.screenfilter;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BrightnessFloorTest {
    private final BrightnessFloor floor = new BrightnessFloor();

    private int refresh(int system, float minimum) {
        return floor.refreshManual(system, minimum, 0);
    }

    @Test
    public void minimumUsesSystemSliderPercentage() {
        assertEquals(500, floor.update(50, 900, 0.5f));
        assertEquals(50, floor.requestedProgress(900));
        assertEquals(50, floor.requestedProgress(500));
        assertEquals(-1, refresh(500, 0.5f));
        assertEquals(600, floor.update(600, 500, 0.5f));
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
        assertEquals(-1, floor.release(600));
    }

    @Test
    public void onlyAnExplicitRequestCanClearDimmingAtAnUnchangedMinimum() {
        floor.update(50, 500, 0.5f);
        assertEquals(-1, refresh(500, 0.5f));
        assertEquals(50, floor.requestedProgress(500));
        assertTrue(floor.opacity(0.8f, false) > 0f);

        assertEquals(-1, floor.update(500, 500, 0.5f));
        assertEquals(500, floor.requestedProgress(500));
        assertEquals(0f, floor.opacity(0.8f, false), 0f);
        assertEquals(-1, floor.release(500));
    }

    @Test
    public void manualSliderUsesAndroidCurveUpToMinimum() {
        floor.update(0, 0, 0.94f);
        assertEquals(0.9f, floor.opacity(0.9f, false), 0f);
        floor.update(50, 940, 0.94f);
        assertEquals(0.8944f, floor.opacity(0.9f, false), 0.001f);
        floor.update(500, 940, 0.94f);
        assertEquals(0.647f, floor.opacity(0.9f, false), 0.002f);
        floor.update(940, 940, 0.94f);
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
        assertEquals(-1, floor.release(940));
    }

    @Test
    public void bothSlidersStayMonotonicAcrossMinimums() {
        for (int minimum : new int[]{0, 10, 500, 940, 1000}) {
            float previous = 1f;
            for (int p = 0; p <= 1000; p++) {
                float min = minimum / 1000f;
                BrightnessFloor external = new BrightnessFloor();
                assertEquals(p < minimum ? minimum : -1, external.update(external.requestedProgress(p), p, min));
                floor.update(p, minimum, min);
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
        floor.update(250, 500, 0.5f);
        assertEquals(0.5f, floor.opacity(0.9f, true), 0.00001f);
        floor.update(1, 500, 0.5f);
        assertEquals(0.9f, floor.opacity(0.9f, true), 0f);
        floor.update(0, 500, 0f);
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
    public void missingDisplayCallbackSchedulesOnlyOneRetry() {
        assertFalse(floor.needsWriteCheck());
        assertEquals(500, refresh(100, 0.5f));
        assertTrue(floor.needsWriteCheck());
        assertEquals(-1, refresh(100, 0.5f));
        assertTrue(floor.needsWriteCheck());
        assertEquals(500, refresh(100, 0.5f));
        assertFalse(floor.needsWriteCheck());
        assertEquals(-1, refresh(100, 0.5f));
        assertFalse(floor.needsWriteCheck());
        assertEquals(100, floor.requestedProgress(100));
        assertTrue(floor.opacity(0.9f, false) > 0f);
        assertEquals(100, floor.requestedProgress(500));
    }

    @Test
    public void acknowledgmentAndTemporaryCloseStopChecksUntilFilteringResumes() {
        assertEquals(500, refresh(100, 0.5f));
        assertEquals(-1, refresh(500, 0.5f));
        assertFalse(floor.needsWriteCheck());
        assertEquals(700, refresh(500, 0.7f));
        assertTrue(floor.needsWriteCheck());
        assertEquals(100, floor.release(700));
        assertFalse(floor.needsWriteCheck());
        assertEquals(700, refresh(100, 0.7f));
        assertTrue(floor.needsWriteCheck());
        floor.clear();
        assertFalse(floor.needsWriteCheck());
    }

    @Test
    public void delayedWriteRetriesOnceAndKeepsLatestRequest() {
        assertEquals(700, floor.update(50, 100, 0.7f));
        for (int i = 0; i < 10; i++) {
            assertEquals(50, floor.requestedProgress(100));
        }
        assertEquals(-1, floor.update(200, 100, 0.7f));
        for (int tick = 2; tick <= 20; tick++) {
            assertEquals(tick == 2 ? 700 : -1, refresh(100, 0.7f));
            assertEquals(200, floor.requestedProgress(100));
        }
        assertEquals(-1, refresh(700, 0.7f));
        assertEquals(200, floor.release(700));
    }

    @Test
    public void quickSettingsCanDimAndRaiseEvenDuringPendingWrite() {
        assertEquals(700, refresh(50, 0.7f));
        assertEquals(100, floor.requestedProgress(100));
        assertEquals(700, refresh(100, 0.7f));
        assertEquals(100, floor.requestedProgress(700));
        assertEquals(-1, refresh(700, 0.7f));
        assertEquals(700, refresh(0, 0.7f));
        assertEquals(0, floor.requestedProgress(700));
        assertEquals(-1, refresh(1000, 0.7f));
        assertEquals(1000, floor.requestedProgress(1000));
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
        assertEquals(-1, floor.release(1000));
    }

    @Test
    public void unchangedTimerReadingDoesNotUndoPendingAppRaise() {
        floor.update(50, 700, 0.7f);
        assertEquals(1000, floor.update(1000, 700, 0.7f));
        assertEquals(1000, floor.requestedProgress(700));
        assertEquals(-1, refresh(700, 0.7f));
        assertEquals(-1, refresh(1000, 0.7f));
        assertEquals(700, floor.requestedProgress(700));
    }

    @Test
    public void delayedAppRaiseCannotCancelNewerDimming() {
        floor.update(50, 700, 0.7f);
        assertEquals(1000, floor.update(1000, 700, 0.7f));
        assertEquals(700, floor.update(50, 700, 0.7f));
        assertEquals(50, floor.requestedProgress(1000));
        assertEquals(700, refresh(1000, 0.7f));
        assertEquals(-1, refresh(700, 0.7f));
        assertEquals(1000, floor.requestedProgress(1000));
    }

    @Test
    public void dimmingSupersedesPendingRaiseWhenPreviousTargetArrives() {
        assertEquals(500, floor.update(50, 100, 0.5f));
        assertEquals(800, floor.update(800, 100, 0.5f));
        assertEquals(500, floor.update(50, 500, 0.5f));
        assertEquals(500, refresh(800, 0.5f));
        assertEquals(-1, refresh(500, 0.5f));
        assertEquals(50, floor.requestedProgress(500));
        assertTrue(floor.opacity(0.9f, false) > 0f);
    }

    @Test
    public void wakeTransientReturningToMinimumKeepsDimming() {
        floor.update(50, 500, 0.5f);
        float opacity = floor.opacity(0.9f, false);
        floor.onScreenOff();

        assertEquals(-1, floor.refreshManual(501, 0.5f, 1000));
        assertEquals(50, floor.requestedProgress(501));
        assertEquals(opacity, floor.opacity(0.9f, false), 0f);
        assertEquals(-1, floor.refreshManual(500, 0.5f, 1100));
        assertEquals(-1, floor.refreshManual(500, 0.5f, 1300));
        assertEquals(50, floor.requestedProgress(500));
        assertEquals(opacity, floor.opacity(0.9f, false), 0f);
        assertEquals(0, floor.wakeCheckAt());

        assertEquals(-1, floor.refreshManual(501, 0.5f, 1301));
        assertEquals(501, floor.requestedProgress(501));
    }

    @Test
    public void onlyDistinctWakeReadingsRestartTheQuietInterval() {
        floor.update(50, 500, 0.5f);
        floor.onScreenOff();
        assertEquals(-1, floor.refreshManual(500, 0.5f, 0));
        assertEquals(200, floor.wakeCheckAt());
        assertEquals(-1, floor.refreshManual(498, 0.5f, 100));
        assertEquals(300, floor.wakeCheckAt());
        assertEquals(-1, floor.refreshManual(600, 0.5f, 180));
        assertEquals(-1, floor.refreshManual(600, 0.5f, 379));
        assertEquals(50, floor.requestedProgress(600));
        assertEquals(380, floor.wakeCheckAt());
        assertEquals(-1, floor.refreshManual(600, 0.5f, 380));
        assertEquals(600, floor.requestedProgress(600));
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
        assertEquals(0, floor.wakeCheckAt());
    }

    @Test
    public void anotherSleepRestartsRecoveryAndStableDimmingReappliesTheFloor() {
        floor.update(50, 500, 0.5f);
        floor.onScreenOff();
        assertEquals(-1, floor.refreshManual(300, 0.5f, 0));
        floor.onScreenOff();
        assertEquals(0, floor.wakeCheckAt());
        assertEquals(-1, floor.refreshManual(300, 0.5f, 1000));
        assertEquals(50, floor.requestedProgress(300));
        assertEquals(500, floor.refreshManual(300, 0.5f, 1200));
        assertEquals(300, floor.requestedProgress(500));
        assertTrue(floor.needsWriteCheck());
    }

    @Test
    public void explicitSelectionMinimumChangeAndReleaseOverrideWakeReadings() {
        floor.update(50, 500, 0.5f);
        floor.onScreenOff();
        floor.refreshManual(501, 0.5f, 0);
        assertEquals(800, floor.update(800, 501, 0.5f));
        assertEquals(0, floor.wakeCheckAt());
        assertEquals(800, floor.requestedProgress(501));

        floor.update(50, 500, 0.5f);
        floor.onScreenOff();
        floor.refreshManual(501, 0.5f, 0);
        assertEquals(50, floor.refreshManual(501, 0f, 10));
        assertEquals(0, floor.wakeCheckAt());

        floor.update(50, 500, 0.5f);
        floor.onScreenOff();
        floor.refreshManual(501, 0.5f, 0);
        assertEquals(-1, floor.release(501));
        assertEquals(0, floor.wakeCheckAt());
        assertEquals(500, floor.requestedProgress(500));
    }

    @Test
    public void wakeWithoutRetainedDimmingAcceptsQuickSettingsImmediately() {
        floor.onScreenOff();
        assertEquals(-1, floor.refreshManual(800, 0.5f, 0));
        floor.onScreenOff();
        assertEquals(500, floor.refreshManual(300, 0.5f, 1000));
        assertEquals(300, floor.requestedProgress(500));
        assertEquals(0, floor.wakeCheckAt());
    }

    @Test
    public void provisionalReadingsDoNotConsumePendingWriteRetry() {
        assertEquals(500, floor.update(50, 300, 0.5f));
        floor.onScreenOff();
        assertEquals(-1, floor.refreshManual(300, 0.5f, 0));
        assertEquals(-1, floor.refreshManual(300, 0.5f, 100));
        assertEquals(-1, floor.refreshManual(300, 0.5f, 200));
        assertTrue(floor.needsWriteCheck());
        assertEquals(500, floor.refreshManual(300, 0.5f, 400));
        assertFalse(floor.needsWriteCheck());
    }

    @Test
    public void quickSettingsCanMoveOneStepEitherSideOfTheFloor() {
        floor.update(50, 500, 0.5f);
        assertEquals(500, refresh(499, 0.5f));
        assertEquals(499, floor.requestedProgress(500));
        assertEquals(-1, refresh(500, 0.5f));
        assertEquals(-1, refresh(501, 0.5f));
        assertEquals(501, floor.requestedProgress(501));
        assertEquals(-1, floor.release(501));
    }

    @Test
    public void confirmedReversalDoesNotHideLaterQuickSettingsRaise() {
        floor.update(1000, 700, 0.7f);
        floor.update(50, 700, 0.7f);
        assertEquals(-1, refresh(700, 0.7f));
        assertEquals(1000, floor.requestedProgress(1000));
    }

    @Test
    public void minimumCanChangeOrBeDisabledWhileDimmed() {
        floor.update(200, 500, 0.5f);
        assertEquals(730, refresh(500, 0.73f));
        assertEquals(200, floor.requestedProgress(730));
        assertEquals(200, refresh(730, 0f));
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
        assertEquals(-1, refresh(200, 0f));
        assertEquals(-1, floor.release(200));
    }

    @Test
    public void temporaryCloseRestoresLatestRequestOnlyOnce() {
        assertEquals(-1, floor.update(50, 500, 0.5f));
        assertEquals(-1, floor.update(200, 500, 0.5f));
        assertEquals(200, floor.release(500));
        assertEquals(-1, floor.release(500));
        assertEquals(500, floor.requestedProgress(500));
        assertEquals(500, refresh(200, 0.5f));
    }

    @Test
    public void releaseDoesNotOverwriteANewerPercentageOrUnconfirmedWrite() {
        floor.update(50, 100, 0.5f);
        assertEquals(-1, floor.release(100));
        floor.update(50, 500, 0.5f);
        assertEquals(-1, floor.release(300));
        assertEquals(300, floor.requestedProgress(300));
    }

    @Test
    public void sunlightDiscardsTheRequestWithoutRestoringIt() {
        floor.update(50, 500, 0.5f);
        floor.clear();
        assertEquals(500, floor.requestedProgress(500));
        assertEquals(-1, floor.release(500));
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
    }
}
