package com.cjyyxn.screenfilter;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Display;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
public class SystemBrightnessTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final DisplayManager display = context.getSystemService(DisplayManager.class);

    private AppAccessibilityService service() {
        return new AppAccessibilityService() {
            {
                attachBaseContext(context);
            }
        };
    }

    private float percentage() {
        return display.getBrightness(Display.DEFAULT_DISPLAY, DisplayManager.BRIGHTNESS_UNIT_PERCENTAGE);
    }

    @Test
    public void brightnessMatchesSystemSliderPercentage() {
        assertEquals(percentage(), service().getSystemBrightness() * 100, 0.051f);
    }

    @Test
    public void appSliderWritesAndReadsKnownPercentage() {
        assumeTrue("Requires Modify system settings", Settings.System.canWrite(context));
        assumeTrue("Disable the filter for this test", !AppConfig.isFilterOpenMode());
        assumeTrue("Requires manual brightness", Settings.System.getInt(context.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE, -1) == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);

        AppAccessibilityService service = service();
        float original = percentage();
        int target = original < 50f ? 60 : 40;
        try {
            service.setSystemBrightnessProgress(target * 10);
            long deadline = SystemClock.elapsedRealtime() + 2000;
            while (Math.abs(percentage() - target) > 0.1f && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(20);
            }
            assertEquals(target, percentage(), 0.1f);
            assertEquals(target, service.getSystemBrightness() * 100, 0.1f);
        } finally {
            display.setBrightness(Display.DEFAULT_DISPLAY, original, DisplayManager.BRIGHTNESS_UNIT_PERCENTAGE);
        }
    }
}
