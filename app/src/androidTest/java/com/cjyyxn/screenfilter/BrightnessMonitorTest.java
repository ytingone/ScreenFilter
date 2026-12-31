package com.cjyyxn.screenfilter;

import android.app.Instrumentation;
import android.os.Build;
import android.view.Display;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class BrightnessMonitorTest {
    private BrightnessMonitor monitor;
    private boolean stopped;

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    public void coalescedBrightnessEventsDoNotMarkTheScheduledCheckAsInput() throws InterruptedException {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        CountDownLatch immediate = new CountDownLatch(1);
        CountDownLatch settled = new CountDownLatch(1);
        monitor = new BrightnessMonitor(instrumentation.getTargetContext(), () -> {
            if (monitor.takeBrightnessEvent()) {
                immediate.countDown();
                monitor.checkLater();
            } else if (immediate.getCount() == 0) {
                settled.countDown();
            }
        });

        instrumentation.runOnMainSync(() -> {
            monitor.start();
            monitor.onDisplayChanged(Display.DEFAULT_DISPLAY);
            monitor.onDisplayChanged(Display.DEFAULT_DISPLAY);
            monitor.requestUpdate();
        });
        try {
            assertTrue(immediate.await(2, TimeUnit.SECONDS));
            assertTrue(settled.await(2, TimeUnit.SECONDS));
        } finally {
            instrumentation.runOnMainSync(() -> {
                monitor.onDisplayChanged(Display.DEFAULT_DISPLAY);
                monitor.stop();
            });
        }
        assertFalse(monitor.takeBrightnessEvent());
    }

    @Test
    public void stoppingCancelsPendingChecksAndIgnoresLateCallbacks() throws InterruptedException {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        CountDownLatch initial = new CountDownLatch(1);
        CountDownLatch afterStop = new CountDownLatch(1);
        monitor = new BrightnessMonitor(instrumentation.getTargetContext(), () -> {
            if (stopped) {
                afterStop.countDown();
            } else {
                initial.countDown();
            }
        });

        instrumentation.runOnMainSync(monitor::start);
        try {
            assertTrue(initial.await(2, TimeUnit.SECONDS));
        } finally {
            instrumentation.runOnMainSync(() -> {
                monitor.checkLater();
                monitor.stop();
                stopped = true;
                monitor.onDisplayChanged(Display.DEFAULT_DISPLAY);
            });
        }
        assertFalse(afterStop.await(500, TimeUnit.MILLISECONDS));
    }
}
