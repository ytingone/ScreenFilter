# Android 17 brightness handling

## Decision

On Android 17 (API 37) and later, ScreenFilter reads and writes the default
display's brightness level through `DisplayManager` using
[`BRIGHTNESS_UNIT_PERCENTAGE`][percentage]. In both modes the minimum now
applies to the [accessibility window][window]. Manual Quick Settings changes
only update the overlay. The app slider and intelligent control still write
their requested percentages to Android, including values below the minimum.

The percentage APIs and brightness event [arrived in SDK 36.1][api-diff].
The API 37 cutoff is a compatibility choice. Android 16 and earlier keep
integer settings (assumed maximum 128 on detected MIUI, 255 otherwise),
a linear minimum and a window brightness override.

**The saved minimum stays unchanged.** A 50% minimum still means that
filtering begins below the 50% slider position. Check the actual OLED
dimming threshold again on the device. Android can [adjust a write][write]
or limit a window override.

### Why one reading

On one device the slider reached 100% when the legacy `SCREEN_BRIGHTNESS`
integer was 179. During a change the percentage could read 50% while the
integer still read 179, corrupting the app's range estimate. Serializing
app work cannot make the two reads atomic. Using the percentage alone
eliminates that calibration.

[AppAccessibilityService][service] accepts finite percentages from 0% through
100% and rounds them to 0.1 percentage points (progress 0–1000). Android
can [return −1 when brightness information is unavailable][unavailable].
ScreenFilter rejects invalid readings before rounding. They cannot confirm
a pending write, settle a wake reading, renew an override or trigger a
slider write. The UI can keep showing the last request or reading.

After an invalid reading, the active controller keeps the previous window
target and checks again after 200 ms. Each consecutive failed update doubles
the delay up to 5 seconds, including failures just before a write. A new
event triggers an immediate check. A successful update or deactivating
the filter resets the delay. Wake settling, pending writes and smoothing
keep their normal timing when readings are valid.

A drag during an outage cannot write a new slider value. The app does
not queue that selection for later.
At startup it waits for a valid reading before applying a floor. Power,
permission and sunlight handoffs still apply. Writes require permission to
modify system settings. [`SCREEN_BRIGHTNESS_MODE`][mode] separately controls
automatic brightness.

## What the two sliders mean

[BrightnessFloor][floor] converts the minimum to a linear window brightness
when the request is below it. At or above the minimum it releases the override
and makes the filter transparent. A zero minimum always follows the system.

With manual filtering active and the minimum at 50%, select each value in
either ScreenFilter or Quick Settings. Once the system accepts the selection,
both sliders should agree.

| Both sliders | Window brightness request | Overlay |
|---:|---|---|
| 0% | 0.0833 | Maximum configured opacity |
| 5% | 0.0833 | Dimmed |
| 50% | Follow system | Transparent |
| 80% | Follow system | Transparent |

Android 17 [reads the saved setting][display-service] separately from the
[window override][root-window]. The system maps its percentage to the
currently available brightness range. ScreenFilter uses the normalized
linear fraction directly as the window value. These can give different
luminance at the boundary, especially when the available range changes.
The debug screen reports the window request. Actual panel brightness
requires an independent measurement.

### Quick Settings during a window override

The [original Android 17 slider][slider] can block input while a window
controls brightness. On [Android 17 QPR2][qpr-slider] a feature flag lets
the user change brightness anyway. The [display controller][controller]
can then ignore that window's brightness until the override is released.
The overlay can still report its old brightness and opacity.

When an external change moves between two positions below the minimum,
ScreenFilter releases the brightness override for one layout pass and
reapplies the latest target. The overlay stays attached. The display can
briefly use the slider brightness. A callback with the same slider value
does not restart this sequence, since changing the override itself can
produce a callback. A tap that leaves the reported percentage unchanged
can therefore go undetected.

## Delayed writes and user input

The [brightness event][event] delivers a [display ID][callback] without a
writer identity. Several events can share a read. After an app write,
ScreenFilter gives the old reading and the immediately preceding target
a 200 ms grace period in manual mode. This keeps delayed readings from undoing
a drag. Reversing a drag while a write is pending can send the original
position again to supersede the pending write. A different reading takes
effect immediately. The first valid read at or after the deadline accepts
the system value if the write remains unconfirmed. There are no minimum
corrections or write retries.

## When control changes hands

[BrightnessMonitor][monitor] requests an initial update and watches display
power, brightness, automatic mode and write access. On Android 17 and later,
separate listeners handle power and brightness. An inactive display pauses
filtering immediately so a quick wake cannot replace a queued sleep update.
Other updates coalesce on the main thread. Older Android versions report
level changes through the legacy brightness setting.

When waking from screen off or always-on display with a **manual request
below the minimum**, ScreenFilter reapplies the saved opacity on the first
valid reading. It waits for 200 ms of unchanged slider readings before
accepting the observed value. Each distinct valid reading restarts the
interval. A scheduled check reads the slider even if Android sends no
further events. With a valid reading, a direct app selection or a change
to the minimum applies immediately.
Quick Settings changes during wake can therefore take 200 ms to take effect.

[BrightnessManager][manager] checks power and permission through
[GlobalStatus][status] even during temporary control. The Quick Settings
tiles show the saved switches, so they can stay on while the overlay is hidden.

| Event | Overlay, request and system control |
|---|---|
| Screen off or always-on display | Remove the overlay, stop sampling and clear light history. Retain the request. Recheck the slider when interactive with the default display on or in VR. |
| Write access revoked | Remove the overlay and discard the request, even during preview or sleep. Regranting access resumes from the current slider if the filter is still enabled. |
| Filter disabled or service disconnected | Remove the overlay and discard the request without changing the slider. Disabling also switches off intelligent control. Disconnecting stops the monitor and cancels queued window work. |
| Screenshot tile | Close the overlay temporarily. Re-evaluate the slider when the tile's delay ends. |
| App slider drag or preview | Pause automatic updates. A drag supplies the request directly. The curve editor and debug controls can override window brightness during a preview. |
| Filtered light above the high threshold | Discard the request, close the overlay and enable Android automatic brightness. Manual mode leaves the slider to Android. Intelligent mode requests 100% on updates that read less. |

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

Raising the high threshold leaves saved curve points in place. If the curve
ends before the threshold, its final brightness holds through the threshold
itself. For example, a curve ending at 75% linear brightness at 5,000 lux
still targets 75% at 6,000 lux when the threshold is 6,000 lux. Sunlight
mode begins strictly above that value. The [curve editor][editor] draws
the horizontal extension without adding a marker or a saved point.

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

The overlay caps opacity at **99%** on all Android versions, including
previews and animated frames. A saved 100% limit takes effect as 99%
without rewriting the preference. The default remains 90%. The cap prevents
full opacity but cannot guarantee readability on a particular panel.

At or above the minimum, target opacity is zero. Below a positive minimum
$m$, let $q=G(p)/G(m)$ and let $a$ be maximum opacity.

- Manual mode uses $1-\sqrt{(1-a)^2+(1-(1-a)^2)q}$ so the full slider range
  below the minimum remains usable down to maximum opacity at zero.
- Intelligent mode uses $\min(a,1-\sqrt{q})$. The lowest modeled output is
  $G(m)(1-a)^2$. With a 50% minimum and 80% opacity cap, requests from 0%
  through 10% all reach the cap. The slider can move while the
  visible overlay remains unchanged.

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

[FilterViewManager][view] applies or releases a window override without
interpolating through the system default value of −1. Intelligent opacity
transitions take 220 ms at normal animation speed. A new target can interrupt
a fade and start from its current opacity.
An unchanged target leaves the fade running. Manual changes, the first
frame and corrections to an already violated limit apply immediately.
Changes between two explicit window brightness values can also interpolate.
Animation frames never write the system slider.

## Verification

Run `./gradlew --max-workers=2 :app:testDebugUnitTest`. [Floor tests][ft]
cover invalid percentages, slider mapping, the opacity limit, overrides,
delayed writes, reversals and wake. [Manager tests][ct] check the retry
delays, interpolation and the sunlight boundary. [Editor tests][et]
check where the extension appears and that saved points stay unchanged.
[Smoothing tests][st] exercise rounded requests, user changes, the opacity
cap and zero tolerance. [Transition][tt], [light history][lt] and [display
power][pt] tests cover interpolation, noisy light and sleep.

On Android 17+, [SystemBrightnessTest][system-test] checks percentage
readback and callbacks. Its write test requires manual system brightness,
write access and a disabled filter. [BrightnessMonitorTest][monitor-test]
checks coalesced events, scheduled reads, cancellation and late callbacks.
With the filter **enabled**, also check these interactions on a device.

1. Run the table from both sliders. With intelligent control off and a 50%
   minimum, go from 25% to 10% in Quick Settings and close the shade.
   Verify that dimming persists without toggling the filter. Raise to 20%
   and check that opacity decreases and the window minimum returns.
2. Drag back and forth across 50% and check for visible brightness jumps or
   a disabled Quick Settings slider. Lower the minimum to zero, take a
   screenshot and close the filter in separate runs. Check that the slider
   stays where you left it. Verify the panel response independently.
3. Hold light steady during intelligent dimming, then cross the sunlight
   threshold both ways. Check automatic mode, screen off, wake and preview.
4. Revoke write access while dimming. Verify the overlay disappears. Disable
   the filter from Quick Settings and regrant access. The overlay should stay
   closed and both tiles should remain off after reopening Quick Settings.
5. In manual mode with a 50% minimum, request 5% and lock and unlock the
   screen. Repeat with always-on display. Check that the app still shows 5%
   and the overlay is dimmed. Repeat while moving Quick Settings to 60% on
   wake and check that the app accepts 60% once the slider settles.

[slider]: https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/packages/SystemUI/src/com/android/systemui/brightness/ui/compose/BrightnessSlider.kt#200
[qpr-slider]: https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-qpr2-release/packages/SystemUI/src/com/android/systemui/brightness/ui/compose/BrightnessSlider.kt#343
[controller]: https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-qpr2-release/services/core/java/com/android/server/display/brightness/DisplayBrightnessController.java#764
[window]: https://developer.android.com/reference/android/view/WindowManager.LayoutParams#screenBrightness
[display-service]: https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/services/core/java/com/android/server/display/DisplayManagerService.java#4564
[unavailable]: https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/services/core/java/com/android/server/display/DisplayManagerService.java#6157
[root-window]: https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/services/core/java/com/android/server/wm/RootWindowContainer.java#943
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
[editor]: ../../app/src/main/java/com/cjyyxn/screenfilter/ui/BrightnessPointActivity.java
[light]: ../../app/src/main/java/com/cjyyxn/screenfilter/AmbientLightHistory.java
[smoother]: ../../app/src/main/java/com/cjyyxn/screenfilter/BrightnessSmoother.java
[view]: ../../app/src/main/java/com/cjyyxn/screenfilter/FilterViewManager.java
[ft]: ../../app/src/test/java/com/cjyyxn/screenfilter/BrightnessFloorTest.java
[ct]: ../../app/src/test/java/com/cjyyxn/screenfilter/BrightnessManagerTest.java
[et]: ../../app/src/test/java/com/cjyyxn/screenfilter/ui/BrightnessPointActivityTest.java
[st]: ../../app/src/test/java/com/cjyyxn/screenfilter/BrightnessSmootherTest.java
[tt]: ../../app/src/test/java/com/cjyyxn/screenfilter/BrightnessTransitionTest.java
[lt]: ../../app/src/test/java/com/cjyyxn/screenfilter/AmbientLightHistoryTest.java
[pt]: ../../app/src/test/java/com/cjyyxn/screenfilter/DisplayPowerTest.java
[system-test]: ../../app/src/androidTest/java/com/cjyyxn/screenfilter/SystemBrightnessTest.java
[monitor-test]: ../../app/src/androidTest/java/com/cjyyxn/screenfilter/BrightnessMonitorTest.java
