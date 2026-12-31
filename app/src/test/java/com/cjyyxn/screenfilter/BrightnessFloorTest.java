package com.cjyyxn.screenfilter;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class BrightnessFloorTest {
    private final BrightnessFloor floor = new BrightnessFloor();

    private int refresh(int system, float minimum) {
        return floor.refreshManual(system, minimum, 0);
    }

    @Test
    public void minimumUsesSystemSliderPercentage() {
        assertEquals(500, floor.update(50, 900, 0.5f, 0));
        assertEquals(50, floor.requestedProgress(900));
        assertEquals(50, floor.requestedProgress(500));
        assertEquals(-1, refresh(500, 0.5f));
        assertEquals(600, floor.update(600, 500, 0.5f, 0));
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
        assertEquals(-1, floor.release(600));
    }

    @Test
    public void onlyAnExplicitRequestCanClearDimmingAtAnUnchangedMinimum() {
        floor.update(50, 500, 0.5f, 0);
        assertEquals(-1, refresh(500, 0.5f));
        assertEquals(50, floor.requestedProgress(500));
        assertTrue(floor.opacity(0.8f, false) > 0f);

        assertEquals(-1, floor.update(500, 500, 0.5f, 0));
        assertEquals(500, floor.requestedProgress(500));
        assertEquals(0f, floor.opacity(0.8f, false), 0f);
        assertEquals(-1, floor.release(500));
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
        assertEquals(-1, floor.release(940));
    }

    @Test
    public void bothSlidersStayMonotonicAcrossMinimums() {
        for (int minimum : new int[]{0, 10, 500, 940, 1000}) {
            float previous = 1f;
            for (int p = 0; p <= 1000; p++) {
                float min = minimum / 1000f;
                BrightnessFloor external = new BrightnessFloor();
                assertEquals(p < minimum ? minimum : -1, external.update(external.requestedProgress(p), p, min, 0));
                floor.update(p, minimum, min, 0);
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
    public void missingDisplayCallbackSchedulesOnlyOneRetry() {
        assertEquals(0, floor.nextCheckAt());
        assertEquals(500, refresh(100, 0.5f));
        assertEquals(200, floor.nextCheckAt());
        assertEquals(-1, floor.refreshManual(100, 0.5f, 199));
        assertEquals(200, floor.nextCheckAt());
        assertEquals(500, floor.refreshManual(100, 0.5f, 200));
        assertEquals(0, floor.nextCheckAt());
        assertEquals(-1, floor.refreshManual(100, 0.5f, 1000));
        assertEquals(0, floor.nextCheckAt());
        assertEquals(100, floor.requestedProgress(100));
        assertTrue(floor.opacity(0.9f, false) > 0f);
        assertEquals(100, floor.requestedProgress(500));
    }

    @Test
    public void rapidQuickSettingsTapsRateLimitWritesWithoutPostponingThemForever() {
        assertEquals(500, floor.refreshManual(100, 0.5f, 1000));
        float opacity = floor.opacity(0.9f, false);
        for (long due = 1200; due <= 1800; due += 200) {
            for (long now = due - 150; now < due; now += 50) {
                floor.onBrightnessEvent();
                assertEquals(-1, floor.refreshManual(100, 0.5f, now));
                assertEquals(due, floor.nextCheckAt());
            }
            assertEquals(500, floor.refreshManual(100, 0.5f, due));
        }

        assertEquals(0, floor.nextCheckAt());
        assertEquals(-1, floor.refreshManual(100, 0.5f, 2000));
        assertEquals(-1, floor.refreshManual(500, 0.5f, 2100));
        assertEquals(100, floor.requestedProgress(500));
        assertEquals(opacity, floor.opacity(0.9f, false), 0f);
    }

    @Test
    public void sameQuickSettingsTapAfterRetryCanReapplyUnobservedMinimum() {
        assertEquals(500, floor.refreshManual(100, 0.5f, 0));
        floor.onBrightnessEvent();
        assertEquals(-1, floor.refreshManual(100, 0.5f, 50));
        assertEquals(500, floor.refreshManual(100, 0.5f, 250));

        // 两次回调之间滑块又回到 10%，服务没有读到中间的 50%。
        floor.onBrightnessEvent();
        assertEquals(-1, floor.refreshManual(100, 0.5f, 255));
        assertEquals(450, floor.nextCheckAt());
        assertEquals(-1, floor.refreshManual(100, 0.5f, 449));
        assertEquals(500, floor.refreshManual(100, 0.5f, 450));
        assertEquals(-1, floor.refreshManual(500, 0.5f, 460));
        assertEquals(100, floor.requestedProgress(500));
    }

    @Test
    public void laterBrightnessEventCanRetryImmediatelyButOrdinaryUpdatesCannot() {
        assertEquals(500, floor.update(120, 100, 0.5f, 0));
        assertEquals(500, floor.update(120, 100, 0.5f, 200));
        assertEquals(-1, floor.update(150, 100, 0.5f, 800));
        assertEquals(0, floor.nextCheckAt());

        floor.onBrightnessEvent();
        assertEquals(500, floor.update(150, 100, 0.5f, 801));
        assertEquals(150, floor.requestedProgress(500));
        assertEquals(1001, floor.nextCheckAt());
        assertEquals(500, floor.update(150, 100, 0.5f, 1001));
        assertEquals(-1, floor.update(150, 100, 0.5f, 2000));
        assertEquals(0, floor.nextCheckAt());
    }

    @Test
    public void onlyFloorCorrectionsScheduleVerificationAndCatchLateTaps() {
        floor.onBrightnessEvent();
        assertEquals(-1, floor.refreshManual(800, 0.5f, 0));
        assertEquals(0, floor.nextCheckAt());
        floor.onBrightnessEvent();
        assertEquals(-1, floor.refreshManual(500, 0.5f, 10));
        assertEquals(0, floor.nextCheckAt());

        assertEquals(500, floor.refreshManual(100, 0.5f, 20));
        floor.onBrightnessEvent();
        assertEquals(-1, floor.refreshManual(500, 0.5f, 40));
        assertEquals(220, floor.nextCheckAt());
        assertEquals(500, floor.refreshManual(150, 0.5f, 220));
        assertEquals(150, floor.requestedProgress(500));
        // 关闭下限时要覆盖仍在途的 50% 写入，即使当前已经读到 15%。
        assertEquals(150, floor.refreshManual(150, 0f, 250));
        assertEquals(0, floor.nextCheckAt());
        assertEquals(-1, floor.refreshManual(150, 0f, 420));
    }

    @Test
    public void earlyAcknowledgmentOfRetryStillChecksForALateCommit() {
        assertEquals(500, floor.refreshManual(100, 0.5f, 0));
        assertEquals(500, floor.refreshManual(100, 0.5f, 200));
        assertEquals(0, floor.nextCheckAt());

        floor.onBrightnessEvent();
        assertEquals(-1, floor.refreshManual(500, 0.5f, 205));
        assertEquals(400, floor.nextCheckAt());
        assertEquals(500, floor.refreshManual(100, 0.5f, 400));
        assertEquals(-1, floor.refreshManual(500, 0.5f, 600));
        assertEquals(0, floor.nextCheckAt());
    }

    @Test
    public void newQuickSettingsSelectionSupersedesDeferredRetry() {
        assertEquals(500, refresh(100, 0.5f));
        floor.onBrightnessEvent();
        assertEquals(-1, floor.refreshManual(100, 0.5f, 25));
        floor.onBrightnessEvent();
        assertEquals(-1, floor.refreshManual(200, 0.5f, 50));
        assertEquals(200, floor.nextCheckAt());
        assertEquals(200, floor.requestedProgress(500));

        floor.onBrightnessEvent();
        assertEquals(-1, floor.refreshManual(800, 0.5f, 100));
        assertEquals(0, floor.nextCheckAt());
        assertEquals(-1, floor.refreshManual(800, 0.5f, 200));
        assertEquals(800, floor.requestedProgress(800));
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
    }

    @Test
    public void acknowledgmentAndTemporaryCloseStopChecksUntilFilteringResumes() {
        assertEquals(500, refresh(100, 0.5f));
        assertEquals(-1, floor.refreshManual(500, 0.5f, 200));
        assertEquals(0, floor.nextCheckAt());
        assertEquals(700, floor.refreshManual(500, 0.7f, 250));
        assertTrue(floor.nextCheckAt() > 0);
        assertEquals(100, floor.release(700));
        assertEquals(0, floor.nextCheckAt());
        assertEquals(700, floor.refreshManual(100, 0.7f, 300));
        assertTrue(floor.nextCheckAt() > 0);
        floor.clear();
        assertEquals(0, floor.nextCheckAt());
    }

    @Test
    public void delayedWriteRetriesOnceAndKeepsLatestRequest() {
        assertEquals(700, floor.update(50, 100, 0.7f, 0));
        for (int i = 0; i < 10; i++) {
            assertEquals(50, floor.requestedProgress(100));
        }
        assertEquals(-1, floor.update(200, 100, 0.7f, 100));
        for (int tick = 2; tick <= 20; tick++) {
            assertEquals(tick == 2 ? 700 : -1, floor.refreshManual(100, 0.7f, tick * 100L));
            assertEquals(200, floor.requestedProgress(100));
        }
        assertEquals(-1, floor.refreshManual(700, 0.7f, 2100));
        assertEquals(200, floor.release(700));
    }

    @Test
    public void quickSettingsCanDimAndRaiseEvenDuringPendingWrite() {
        assertEquals(700, refresh(50, 0.7f));
        assertEquals(100, floor.requestedProgress(100));
        assertEquals(700, floor.refreshManual(100, 0.7f, 200));
        assertEquals(100, floor.requestedProgress(700));
        assertEquals(-1, floor.refreshManual(700, 0.7f, 220));
        assertEquals(700, floor.refreshManual(0, 0.7f, 400));
        assertEquals(0, floor.requestedProgress(700));
        assertEquals(-1, floor.refreshManual(1000, 0.7f, 450));
        assertEquals(1000, floor.requestedProgress(1000));
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
        assertEquals(-1, floor.release(1000));
    }

    @Test
    public void unchangedTimerReadingDoesNotUndoPendingAppRaise() {
        floor.update(50, 700, 0.7f, 0);
        assertEquals(1000, floor.update(1000, 700, 0.7f, 0));
        assertEquals(1000, floor.requestedProgress(700));
        assertEquals(-1, refresh(700, 0.7f));
        assertEquals(-1, refresh(1000, 0.7f));
        assertEquals(700, floor.requestedProgress(700));
    }

    @Test
    public void delayedAppRaiseCannotCancelNewerDimming() {
        floor.update(50, 700, 0.7f, 0);
        assertEquals(1000, floor.update(1000, 700, 0.7f, 0));
        assertEquals(700, floor.update(50, 700, 0.7f, 0));
        assertEquals(50, floor.requestedProgress(1000));
        assertEquals(700, refresh(1000, 0.7f));
        assertEquals(-1, refresh(700, 0.7f));
        assertEquals(1000, floor.requestedProgress(1000));
    }

    @Test
    public void dimmingSupersedesPendingRaiseWhenPreviousTargetArrives() {
        assertEquals(500, floor.update(50, 100, 0.5f, 0));
        assertEquals(800, floor.update(800, 100, 0.5f, 0));
        assertEquals(500, floor.update(50, 500, 0.5f, 0));
        assertEquals(500, refresh(800, 0.5f));
        assertEquals(-1, refresh(500, 0.5f));
        assertEquals(50, floor.requestedProgress(500));
        assertTrue(floor.opacity(0.9f, false) > 0f);
    }

    @Test
    public void wakeTransientReturningToMinimumKeepsDimming() {
        floor.update(50, 500, 0.5f, 0);
        float opacity = floor.opacity(0.9f, false);
        floor.onScreenOff();

        assertEquals(-1, floor.refreshManual(501, 0.5f, 1000));
        assertEquals(50, floor.requestedProgress(501));
        assertEquals(opacity, floor.opacity(0.9f, false), 0f);
        assertEquals(-1, floor.refreshManual(500, 0.5f, 1100));
        assertEquals(-1, floor.refreshManual(500, 0.5f, 1300));
        assertEquals(50, floor.requestedProgress(500));
        assertEquals(opacity, floor.opacity(0.9f, false), 0f);
        assertEquals(0, floor.nextCheckAt());

        assertEquals(-1, floor.refreshManual(501, 0.5f, 1301));
        assertEquals(501, floor.requestedProgress(501));
    }

    @Test
    public void onlyDistinctWakeReadingsRestartTheQuietInterval() {
        floor.update(50, 500, 0.5f, 0);
        floor.onScreenOff();
        assertEquals(-1, floor.refreshManual(500, 0.5f, 0));
        assertEquals(200, floor.nextCheckAt());
        assertEquals(-1, floor.refreshManual(498, 0.5f, 100));
        assertEquals(300, floor.nextCheckAt());
        assertEquals(-1, floor.refreshManual(600, 0.5f, 180));
        assertEquals(-1, floor.refreshManual(600, 0.5f, 379));
        assertEquals(50, floor.requestedProgress(600));
        assertEquals(380, floor.nextCheckAt());
        assertEquals(-1, floor.refreshManual(600, 0.5f, 380));
        assertEquals(600, floor.requestedProgress(600));
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
        assertEquals(0, floor.nextCheckAt());
    }

    @Test
    public void anotherSleepRestartsRecoveryAndStableDimmingReappliesTheFloor() {
        floor.update(50, 500, 0.5f, 0);
        floor.onScreenOff();
        assertEquals(-1, floor.refreshManual(300, 0.5f, 0));
        floor.onScreenOff();
        assertEquals(0, floor.nextCheckAt());
        assertEquals(-1, floor.refreshManual(300, 0.5f, 1000));
        assertEquals(50, floor.requestedProgress(300));
        assertEquals(500, floor.refreshManual(300, 0.5f, 1200));
        assertEquals(300, floor.requestedProgress(500));
        assertTrue(floor.nextCheckAt() > 0);
    }

    @Test
    public void explicitSelectionMinimumChangeAndReleaseOverrideWakeReadings() {
        floor.update(50, 500, 0.5f, 0);
        floor.onScreenOff();
        floor.refreshManual(501, 0.5f, 0);
        assertEquals(800, floor.update(800, 501, 0.5f, 0));
        assertEquals(0, floor.nextCheckAt());
        assertEquals(800, floor.requestedProgress(501));

        floor.update(50, 500, 0.5f, 0);
        floor.onScreenOff();
        floor.refreshManual(501, 0.5f, 0);
        assertEquals(50, floor.refreshManual(501, 0f, 10));
        assertEquals(0, floor.nextCheckAt());

        floor.update(50, 500, 0.5f, 0);
        floor.onScreenOff();
        floor.refreshManual(501, 0.5f, 0);
        assertEquals(-1, floor.release(501));
        assertEquals(0, floor.nextCheckAt());
        assertEquals(500, floor.requestedProgress(500));
    }

    @Test
    public void wakeWithoutRetainedDimmingAcceptsQuickSettingsImmediately() {
        floor.onScreenOff();
        assertEquals(-1, floor.refreshManual(800, 0.5f, 0));
        floor.onScreenOff();
        assertEquals(500, floor.refreshManual(300, 0.5f, 1000));
        assertEquals(300, floor.requestedProgress(500));
        assertEquals(1200, floor.nextCheckAt());
        assertEquals(-1, floor.refreshManual(800, 0.5f, 1001));
        assertEquals(800, floor.requestedProgress(800));
        assertEquals(0, floor.nextCheckAt());
    }

    @Test
    public void provisionalReadingsDoNotConsumePendingWriteRetry() {
        assertEquals(500, floor.update(50, 300, 0.5f, 0));
        floor.onScreenOff();
        assertEquals(-1, floor.refreshManual(300, 0.5f, 0));
        assertEquals(-1, floor.refreshManual(300, 0.5f, 100));
        assertEquals(-1, floor.refreshManual(300, 0.5f, 200));
        assertTrue(floor.nextCheckAt() > 0);
        assertEquals(500, floor.refreshManual(300, 0.5f, 400));
        assertEquals(0, floor.nextCheckAt());
    }

    @Test
    public void quickSettingsCanMoveOneStepEitherSideOfTheFloor() {
        floor.update(50, 500, 0.5f, 0);
        assertEquals(500, refresh(499, 0.5f));
        assertEquals(499, floor.requestedProgress(500));
        assertEquals(-1, refresh(500, 0.5f));
        assertEquals(-1, refresh(501, 0.5f));
        assertEquals(501, floor.requestedProgress(501));
        assertEquals(-1, floor.release(501));
    }

    @Test
    public void confirmedReversalDoesNotHideLaterQuickSettingsRaise() {
        floor.update(1000, 700, 0.7f, 0);
        floor.update(50, 700, 0.7f, 0);
        assertEquals(-1, refresh(700, 0.7f));
        assertEquals(1000, floor.requestedProgress(1000));
    }

    @Test
    public void minimumCanChangeOrBeDisabledWhileDimmed() {
        floor.update(200, 500, 0.5f, 0);
        assertEquals(730, refresh(500, 0.73f));
        assertEquals(200, floor.requestedProgress(730));
        assertEquals(200, refresh(730, 0f));
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
        assertEquals(-1, refresh(200, 0f));
        assertEquals(-1, floor.release(200));
    }

    @Test
    public void temporaryCloseRestoresLatestRequestOnlyOnce() {
        assertEquals(-1, floor.update(50, 500, 0.5f, 0));
        assertEquals(-1, floor.update(200, 500, 0.5f, 0));
        assertEquals(200, floor.release(500));
        assertEquals(-1, floor.release(500));
        assertEquals(500, floor.requestedProgress(500));
        assertEquals(500, refresh(200, 0.5f));
    }

    @Test
    public void releaseDoesNotOverwriteANewerPercentageOrUnconfirmedWrite() {
        floor.update(50, 100, 0.5f, 0);
        assertEquals(-1, floor.release(100));
        floor.update(50, 500, 0.5f, 0);
        assertEquals(-1, floor.release(300));
        assertEquals(300, floor.requestedProgress(300));
    }

    @Test
    public void sunlightDiscardsTheRequestWithoutRestoringIt() {
        floor.update(50, 500, 0.5f, 0);
        floor.clear();
        assertEquals(500, floor.requestedProgress(500));
        assertEquals(-1, floor.release(500));
        assertEquals(0f, floor.opacity(0.9f, false), 0f);
    }
}
