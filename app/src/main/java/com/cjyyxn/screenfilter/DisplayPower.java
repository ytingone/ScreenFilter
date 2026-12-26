package com.cjyyxn.screenfilter;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.PowerManager;
import android.view.Display;

final class DisplayPower {
    static boolean active(Context context) {
        Display display = context.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        return display != null && active(display.getState(), context.getSystemService(PowerManager.class).isInteractive());
    }

    static boolean active(int state, boolean interactive) {
        return interactive && (state == Display.STATE_ON || state == Display.STATE_VR);
    }
}
