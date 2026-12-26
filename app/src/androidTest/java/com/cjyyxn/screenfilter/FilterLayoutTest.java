package com.cjyyxn.screenfilter;

import android.os.Build;
import android.view.WindowManager.LayoutParams;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class FilterLayoutTest {
    @Test
    public void overlayFollowsDisplayBoundsIncludingSystemBars() {
        LayoutParams params = FilterViewManager.createLayoutParams();
        assertEquals(LayoutParams.MATCH_PARENT, params.width);
        assertEquals(LayoutParams.MATCH_PARENT, params.height);
        assertEquals(LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, params.type);
        assertTrue((params.flags & LayoutParams.FLAG_NOT_TOUCHABLE) != 0);
        assertTrue((params.flags & LayoutParams.FLAG_LAYOUT_IN_SCREEN) != 0);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            assertEquals(0, params.getFitInsetsTypes());
            assertEquals(LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS, params.layoutInDisplayCutoutMode);
        } else {
            assertEquals(LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES, params.layoutInDisplayCutoutMode);
        }
    }
}
