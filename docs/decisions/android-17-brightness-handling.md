# Android 17 brightness handling

## Decision

On Android 17 (API 37) and later, ScreenFilter reads and writes the default
display's brightness level through `DisplayManager` using
[`BRIGHTNESS_UNIT_PERCENTAGE`][percentage]. The minimum in both control modes
is a **best-effort floor on the system slider**. A Quick Settings change can
briefly take the display below it before ScreenFilter responds. Android can
also [adjust a write][write] to meet system constraints.

The percentage APIs and brightness event [arrived in SDK 36.1][api-diff].
The API 37 cutoff is a compatibility choice. Android 16 and earlier keep
integer settings (assumed maximum 128 on detected MIUI, 255 otherwise),
a linear minimum and a window brightness override.

**Existing settings keep their numeric value.** A saved 50% minimum now
means 50% on the slider. The old 50% linear minimum could put the slider
near 94% on the original test device. Recheck any OLED dimming threshold
on the device. The available range changes with display conditions, so a
fixed slider position cannot guarantee fixed luminance or flicker behavior.

### Why one reading

On one device the slider reached 100% when the legacy `SCREEN_BRIGHTNESS`
integer was 179. During a change the percentage could read 50% while the
integer still read 179, corrupting the app's range estimate. Serializing
app work cannot make the two reads atomic. Using the percentage alone
eliminates that calibration.

[AppAccessibilityService][service] rounds percentages to 0.1 percentage
points (progress 0–1000). Writes require permission to modify system
settings. [`SCREEN_BRIGHTNESS_MODE`][mode] separately controls automatic
brightness.

## What the two sliders mean

[BrightnessFloor][floor] tracks the **request** shown in ScreenFilter and
the **target** sent to Android. The target is the greater of the request
and the minimum. The **observed** slider can lag behind. ScreenFilter
calculates opacity from the request and target even while a write is pending.

With manual filtering active and the minimum at 50%, select each value
**in ScreenFilter**. After Android accepts the target, expect these results.

| App request | System slider | Overlay |
|---:|---:|---|
| 0% | 50% | Maximum configured opacity |
| 5% | 50% | Dimmed |
| 50% | 50% | Transparent |
| 80% | 80% | Transparent |

Quick Settings can supply a new request only through an observed change.
After requesting 5%, seeing the same 50% again keeps the overlay dimmed.
Select 50% in ScreenFilter to clear it. Moving Quick Settings from a
settled 80% to 50% also clears it.

Setting the minimum to zero removes the floor and its opacity. A retained
5% request can therefore move the system slider from 50% to 5%. Intelligent
control can still change brightness.

## Delayed writes and user input

The [brightness event][event] delivers a [display ID][callback]. It carries
no writer identity or receipt for a particular write. The service reads the
current percentage and serializes updates to the floor.

Brightness events trigger a read on the main thread. Several events can
share a read. For example, Android can apply a correction to 50% and
Quick Settings can select 10% again before ScreenFilter reads either
change. The service then sees only 10%.

When the slider is below the minimum, ScreenFilter sends the first
correction immediately and schedules a read 200 ms later. This interval
limits repeated writes to the same target. Further taps update the
requested dimming immediately and keep the original deadline. A new
selection above the minimum cancels the floor check. Brightness events
at or above the minimum do not start a new 200 ms interval.

- **Target observed.** Keep the request and clear pending history. Another
  app request below that same floor changes only the overlay. If the slider
  reads the minimum within 200 ms of a correction or retry, check it again
  at the end of that interval to catch a late Quick Settings change.
- **Pre-write reading unchanged.** Keep the latest request. If the slider
  is still below the minimum at the deadline, retry once. A fresh display
  brightness event can trigger another correction at the same position,
  immediately if the interval has passed or at the existing deadline.
  UI reads, sensor updates and the timed check itself cannot restart
  retries. If the reading stays unchanged and no further brightness events
  arrive, floor checks stop after the retry.
- **Target replaced while pending.** Send the replacement even when it
  equals the current reading. For example, a pending raise to 80% followed
  by dimming back to 5% must send 50% again. A late 80% can trigger a
  reassertion of 50%. Only the immediately preceding target is tracked,
  and observing 50% ends that protection.
- **Other reading.** Treat it as external input, as with Quick Settings.
  An older write or a system adjustment can look identical. Tracking more
  past targets would also hide more genuine user selections.

## When control changes hands

[BrightnessMonitor][monitor] requests an initial update and watches display
power, brightness, automatic mode and write access. On Android 17 and later,
separate listeners handle power and brightness. An inactive display pauses
filtering immediately so a quick wake cannot replace a queued sleep update.
Other updates coalesce on the main thread. Older Android versions report
level changes through the legacy brightness setting.

When waking from screen off or always-on display with a **manual request
below the minimum**, ScreenFilter immediately reapplies the saved opacity.
It waits for 200 ms of unchanged slider readings before applying the rules
above. The first reading starts the interval. Each distinct reading restarts
it, and a scheduled check reads the slider even if Android sends no further
events. During that interval the app keeps its request and defers slider
writes. A direct app selection or a change to the minimum applies immediately.
Quick Settings changes during wake can therefore take 200 ms to take effect.

[BrightnessManager][manager] checks power and permission through
[GlobalStatus][status] even during temporary control. The Quick Settings
tiles show the saved switches, so they can stay on while the overlay is hidden.

| Event | Overlay, request and system control |
|---|---|
| Screen off or always-on display | Remove the overlay, stop sampling and clear light history. Retain the request. Recheck the slider when interactive with the default display on or in VR. |
| Write access revoked | Remove the overlay and discard the request, even during preview or sleep. The slider can stay at the floor. Regranting access resumes from the current slider if the filter is still enabled. |
| Filter disabled or service disconnected | Release the floor as described below. Disabling also switches off intelligent control. Disconnecting stops the monitor and cancels queued window work. |
| Screenshot tile | Release the floor and close the overlay temporarily. Re-evaluate the slider when the tile's delay ends. |
| App slider drag or preview | Pause automatic updates. A drag supplies the request directly. The curve editor and debug controls can override window brightness during a preview. |
| Filtered light above the high threshold | Discard the request without restoring it, close the overlay and enable Android automatic brightness. Manual mode leaves the slider to Android. Intelligent mode requests 100% on updates that read less, outside the floor's retry rules. |

**Releasing the floor** clears the request. Restore a below-floor request
once, only with write access and only if the slider still reads the target.
A changed slider takes precedence. Checking and restoring are separate
operations. Closing cannot cancel a write already sent to Android, so a
late write can still leave the display at the floor.

[AmbientLightHistory][light] uses the first valid sample immediately, then
the median of three samples. After 600 ms of quiet it accepts the latest
reading. Before the first sample, maintain the floor and leave Android's
brightness mode alone. With a sample at or below the high threshold,
active filtering selects system manual mode. Closing the filter does not
restore an earlier automatic-mode preference.

Manual control reacts to the first sample and threshold crossings.
Intelligent control reacts to filtered changes. Below the low threshold a
zero request stays at zero in intelligent mode. In manual mode zero already
gives maximum opacity with any positive minimum.

## Overlay and intelligent control

For Android 17 calculations, ScreenFilter models a slider fraction $p$ as a
relative linear fraction $G(p)$ using the inverse Hybrid Log-Gamma transfer
function from [ITU-R BT.2100, Table 5][hlg].

$$
G(p) =
\begin{cases}
p^2/3 & p \leq 0.5 \\
(e^{(p-0.55991073)/0.17883277}+0.28466892)/12 & p > 0.5
\end{cases}
$$

For example, 50% on the slider maps to $1/12$ of the modeled range. Android
specifies a perceptual mapping to the current range. The exact curve and
the squared transmission below are modeling assumptions. The debug estimate
uses a 500-nit reference. Measuring luminance or flicker requires hardware.

At or above the minimum, target opacity is zero. Below a positive minimum
$m$, let $q=G(p)/G(m)$ and let $a$ be maximum opacity.

- Manual mode uses $1-\sqrt{(1-a)^2+(1-(1-a)^2)q}$ so the full slider range
  below the minimum remains usable down to maximum opacity at zero.
- Intelligent mode uses $\min(a,1-\sqrt{q})$. The lowest modeled output is
  $G(m)(1-a)^2$. With a 50% minimum and 80% opacity cap, requests from 0%
  through 10% all reach the cap. A changing request can therefore leave
  both the system slider and the visible overlay unchanged.

[BrightnessSmoother][smoother] compares the internal linear value with the
light curve's target. Curve points and tolerances keep their linear units.
The band extends below the target by the increase tolerance and above it by
the decrease tolerance.

On Android 17 and later, the controller uses the following rules.

- Accept a new selection inside the band. If it is outside, place it on
  that side of the target at 71% of the corresponding tolerance.
- With no new selection, halve the distance to the target while outside
  the band. Convert with $G^{-1}$ and remember the rounded request. Seeing
  that request again continues smoothing. A different request counts as
  a new selection.
- Compute successive midpoints that round to the same slider step in one
  update. If a midpoint rounds back to the same linear value, use the
  target. Stop on reaching the band or the target's slider step, even at
  zero tolerance. Otherwise schedule the next step after 200 ms. This
  works even when the opacity cap hides every change.

On Android 16 and earlier, the smoother remembers the last observed
slider position. A light change with an unchanged slider can trigger a
half-step. When Android reports a different integer, the smoother applies
the selection rule even if the app wrote that value. This can end the
sequence of half-steps early. The window animation runs separately.

[FilterViewManager][view] keeps the Android 17 overlay window at system
brightness. Intelligent opacity transitions take 220 ms at normal animation
speed. A new target can interrupt a fade and start from its current opacity.
An unchanged target leaves the fade running. Manual changes, the first
frame and corrections to an already violated limit apply immediately.
On Android 16 and earlier, the window brightness can also interpolate.
Animation frames never write the system slider.

## Verification

Run `./gradlew --max-workers=2 :app:testDebugUnitTest`. [Floor tests][ft]
cover slider mapping, delayed writes, reversals, retries and release.
[Smoothing tests][st] exercise rounded requests, user changes, the opacity
cap and zero tolerance. [Transition][tt], [light history][lt] and [display
power][pt] tests cover interpolation, noisy light and sleep.

On Android 17+, [SystemBrightnessTest][system-test] checks percentage
readback and callbacks. Its write test requires manual system brightness,
write access and a disabled filter. [BrightnessMonitorTest][monitor-test]
checks coalesced events, scheduled reads, cancellation and late callbacks.
With the filter **enabled**, also check these interactions on a device.

1. Run the table in the app. For each Quick Settings row start at a distinct
   settled position. Then repeat the unchanged 50% case after dimming to 5%.
   Tap 10% repeatedly in Quick Settings. Check that the slider returns to
   50% and the app still shows 10%. Repeat and finish at 80% to check that
   the last selection sticks.
2. Raise and dim rapidly. Lower the minimum to zero, take a screenshot and
   close during a pending write in separate runs. Watch for late writes.
3. Hold light steady during intelligent dimming, then cross the sunlight
   threshold both ways. Check automatic mode, screen off, wake and preview.
4. Revoke write access while dimming. Verify the overlay disappears. Disable
   the filter from Quick Settings and regrant access. The overlay should stay
   closed and both tiles should remain off after reopening Quick Settings.
5. In manual mode with a 50% minimum, request 5% and lock and unlock the
   screen. Repeat with always-on display. Check that the app still shows 5%
   and the overlay is dimmed. Repeat while moving Quick Settings to 60% on
   wake and check that the app accepts 60% once the slider settles.

[percentage]: https://developer.android.com/reference/android/hardware/display/DisplayManager#BRIGHTNESS_UNIT_PERCENTAGE
[write]: <https://developer.android.com/reference/android/hardware/display/DisplayManager#setBrightness(int,%20float,%20int)>
[api-diff]: https://developer.android.com/sdk/api_diff/36.1/changes/android.hardware.display.DisplayManager
[mode]: https://developer.android.com/reference/android/provider/Settings.System#SCREEN_BRIGHTNESS_MODE
[event]: https://developer.android.com/reference/android/hardware/display/DisplayManager#EVENT_TYPE_DISPLAY_BRIGHTNESS
[callback]: <https://developer.android.com/reference/android/hardware/display/DisplayManager.DisplayListener#onDisplayChanged(int)>
[hlg]: https://www.itu.int/rec/R-REC-BT.2100/en
[service]: ../../app/src/main/java/com/cjyyxn/screenfilter/AppAccessibilityService.java
[floor]: ../../app/src/main/java/com/cjyyxn/screenfilter/BrightnessFloor.java
[monitor]: ../../app/src/main/java/com/cjyyxn/screenfilter/BrightnessMonitor.java
[status]: ../../app/src/main/java/com/cjyyxn/screenfilter/GlobalStatus.java
[manager]: ../../app/src/main/java/com/cjyyxn/screenfilter/BrightnessManager.java
[light]: ../../app/src/main/java/com/cjyyxn/screenfilter/AmbientLightHistory.java
[smoother]: ../../app/src/main/java/com/cjyyxn/screenfilter/BrightnessSmoother.java
[view]: ../../app/src/main/java/com/cjyyxn/screenfilter/FilterViewManager.java
[ft]: ../../app/src/test/java/com/cjyyxn/screenfilter/BrightnessFloorTest.java
[st]: ../../app/src/test/java/com/cjyyxn/screenfilter/BrightnessSmootherTest.java
[tt]: ../../app/src/test/java/com/cjyyxn/screenfilter/BrightnessTransitionTest.java
[lt]: ../../app/src/test/java/com/cjyyxn/screenfilter/AmbientLightHistoryTest.java
[pt]: ../../app/src/test/java/com/cjyyxn/screenfilter/DisplayPowerTest.java
[system-test]: ../../app/src/androidTest/java/com/cjyyxn/screenfilter/SystemBrightnessTest.java
[monitor-test]: ../../app/src/androidTest/java/com/cjyyxn/screenfilter/BrightnessMonitorTest.java
