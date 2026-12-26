package com.cjyyxn.screenfilter;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.provider.Settings;
import android.view.Display;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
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
    public void appSliderWritesAndReadsKnownPercentage() throws InterruptedException {
        assumeTrue("Requires Modify system settings", Settings.System.canWrite(context));
        assumeTrue("Disable the filter for this test", !AppConfig.isFilterOpenMode());
        assumeTrue("Requires manual brightness", Settings.System.getInt(context.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE, -1) == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);

        AppAccessibilityService service = service();
        float original = percentage();
        int target = original < 50f ? 60 : 40;
        CountDownLatch observed = new CountDownLatch(1);
        BrightnessMonitor monitor = new BrightnessMonitor(context, () -> {
            if (Math.abs(percentage() - target) <= 0.1f) {
                observed.countDown();
            }
        });
        InstrumentationRegistry.getInstrumentation().runOnMainSync(monitor::start);
        try {
            // 先处理启动时的初始读数，后续必须由系统事件触发。
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            service.setSystemBrightnessProgress(target * 10);
            assertTrue("No brightness change callback", observed.await(2, TimeUnit.SECONDS));
            assertEquals(target, percentage(), 0.1f);
            assertEquals(target, service.getSystemBrightness() * 100, 0.1f);
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(monitor::stop);
            display.setBrightness(Display.DEFAULT_DISPLAY, original, DisplayManager.BRIGHTNESS_UNIT_PERCENTAGE);
        }
    }
}
