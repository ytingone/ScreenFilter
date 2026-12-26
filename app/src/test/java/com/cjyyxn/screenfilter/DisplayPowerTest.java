package com.cjyyxn.screenfilter;

import android.view.Display;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DisplayPowerTest {
    @Test
    public void screenOffAndAlwaysOnNeverRunFilterEvenDuringWakeUp() {
        for (int state : new int[]{Display.STATE_OFF, Display.STATE_DOZE, Display.STATE_DOZE_SUSPEND,
                Display.STATE_ON_SUSPEND, Display.STATE_UNKNOWN}) {
            assertFalse(DisplayPower.active(state, true));
            assertFalse(DisplayPower.active(state, false));
        }
    }

    @Test
    public void waitForBothPowerAndDisplayBeforeResuming() {
        assertFalse(DisplayPower.active(Display.STATE_ON, false));
        assertTrue(DisplayPower.active(Display.STATE_ON, true));
        assertTrue(DisplayPower.active(Display.STATE_VR, true));
        assertFalse(DisplayPower.active(Display.STATE_DOZE, true));
        assertTrue(DisplayPower.active(Display.STATE_ON, true));
    }
}
