# Android 17 brightness handling

## Decision

On Android 17 (API 37) and later, ScreenFilter reads and writes system
brightness exclusively through `DisplayManager` with
`BRIGHTNESS_UNIT_PERCENTAGE` on the default display. Both manual and
intelligent control use the system slider position for the minimum.

**Existing settings keep their numeric value.** A saved minimum of 50% now
means 50% on the Android slider. The old 50% linear minimum could put the
slider near 94% on the original test device. Users who rely on a particular
OLED dimming threshold should check the new setting on their device.

For example, with a 50% minimum and manual filtering active, the selector in
ScreenFilter shows the requested position even when Quick Settings shows
the minimum.

| Requested position | System slider | Overlay |
|---:|---:|---|
| 0% | 50% | Maximum configured opacity |
| 5% | 50% | Dimmed |
| 50% | 50% | Transparent |
| 80% | 80% | Transparent |

A zero minimum disables enforcement. Android 16 and earlier retain their
integer brightness controls, MIUI detection and linear minimum.

## Why one system value

The previous implementation paired a percentage with the legacy
`Settings.System.SCREEN_BRIGHTNESS` integer to estimate the available
linear range. On one device the system slider reached 100% at integer 179.
During a change, the slider could report 50% while the integer still read
179, corrupting the estimate.

Android's `BrightnessSynchronizer` propagates changes asynchronously.
Serializing app operations in another message queue cannot make Android
return both readings from the same instant. Using the percentage alone
removes the need for range calibration and matching two acknowledgements.
See [DisplayManager](https://developer.android.com/reference/android/hardware/display/DisplayManager#BRIGHTNESS_UNIT_PERCENTAGE)
and the [Android 17 SDK source](https://dl.google.com/android/repository/source-37.0_r02.zip).

[AppAccessibilityService](../../app/src/main/java/com/cjyyxn/screenfilter/AppAccessibilityService.java)
rounds each percentage to steps of 0.1 percentage points (0–1000). A write
requires the existing permission to modify system settings.
`SCREEN_BRIGHTNESS_MODE` still controls automatic brightness in sunlight.

## Requests and delayed writes

[BrightnessFloor](../../app/src/main/java/com/cjyyxn/screenfilter/BrightnessFloor.java)
keeps the requested progress separate from the system target. The target is
the greater of the request and the minimum. The service serializes access
to this state. The manual timer samples Quick Settings every 200 ms and
checks the filter, temporary control and sunlight flags before applying a
change. Dragging the app slider supplies the request directly.

- When Android reports the target, keep the request. A new request below
  the same minimum changes only the overlay.
- While a write is pending, the pre-write reading can still be visible.
  Keep the latest request and retry once on the second unchanged update.
  Reading the UI never consumes a retry.
- If a new target supersedes a pending write, send the new target even
  when it matches the current reading. Recognize the immediately preceding
  target until the new one is observed. This covers raising the slider and
  immediately dimming again.
- Treat other slider positions as Quick Settings input. A user selecting
  exactly the tracked position can be indistinguishable from a write
  acknowledgement.

Disabling the filter, taking a screenshot or disconnecting the service
restores a below-minimum request once, only if the system still reports
the target. A changed slider takes precedence. Closing before a write
arrives can leave the display at the minimum if Android completes it later.
Entering sunlight discards the saved request and enables automatic brightness.

## Overlay and intelligent brightness

Both control modes let the overlay window follow system brightness.
[FilterViewManager](../../app/src/main/java/com/cjyyxn/screenfilter/FilterViewManager.java)
applies window operations in order on the main thread. The brightness
curve editor and debug controls can still preview a window override.

For calculations, ScreenFilter maps a slider fraction $p$ to a relative
linear fraction $G(p)$ using Android's Hybrid Log Gamma curve.

$$
G(p) =
\begin{cases}
p^2/3 & p \leq 0.5 \\
(e^{(p-0.55991073)/0.17883277}+0.28466892)/12 & p > 0.5
\end{cases}
$$

At or above the minimum, opacity is zero. Below a positive minimum $m$,
let $q=G(p)/G(m)$ and let $a$ be maximum opacity.

- Manual mode uses $1-\sqrt{(1-a)^2+(1-(1-a)^2)q}$. The slider stays
  responsive down to zero, where opacity reaches $a$.
- Intelligent mode uses $\min(a,1-\sqrt{q})$ to track the light curve.
  The stored curve points and tolerances keep their values in relative
  linear units. [BrightnessManager](../../app/src/main/java/com/cjyyxn/screenfilter/BrightnessManager.java)
  converts the result back to a slider position with the inverse HLG curve.

The available brightness range can change with display conditions. A fixed
slider position cannot guarantee fixed panel output or flicker behavior.
The debug estimate uses relative linear brightness and the existing 500-nit
reference. Measuring actual luminance or flicker requires hardware.

## Verification

[BrightnessFloorTest](../../app/src/test/java/com/cjyyxn/screenfilter/BrightnessFloorTest.java)
sweeps the slider range, checks both opacity calculations and HLG conversion,
and exercises delayed writes, Quick Settings changes, minimum changes,
restoration and sunlight.

[SystemBrightnessTest](../../app/src/androidTest/java/com/cjyyxn/screenfilter/SystemBrightnessTest.java)
checks percentage readback on Android 17+. Its write test requires manual
system brightness, permission to modify settings and a disabled filter.

On a device, try the example table using both sliders. Check rapid changes
across the minimum, lowering the minimum to zero, closing during a pending
write, screenshots, intelligent mode and sunlight transitions. Android
can briefly lower display brightness before the timer restores the minimum.
