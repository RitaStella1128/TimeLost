# Time Lost (app.rei.timelost)

A home-screen / lock-screen widget that shows how long you've used the phone today, framed as time lost.

```
Time lost today
    3h 42m
```
White text, center-aligned, fully transparent background. Set opacity in LockStar.

## Install
1. Copy the latest `TimeLost-v*.apk` in this folder (`TimeLost-v<version>.apk`) to the phone and open it (allow "Install unknown apps" for your file manager if asked).
   It is signed with the same pinned debug key as SmartReply, so later versions install over it as updates.
2. Or over adb: `adb install -r TimeLost-v<version>.apk`

## Grant usage access (required)
1. Open the **Time Lost** app.
2. Tap **Open usage access settings**, find **Time Lost**, and turn on "Allow usage access".
3. Go back to the app. The preview now shows today's total and the status reads "granted".
Until you grant access, the widget shows `--`. Tapping it then opens the app.

## Add to the lock screen (Good Lock → LockStar)
1. Good Lock → LockStar → turn it on → open the lock-screen editor.
2. Add a widget → pick **Time Lost** (2×1, resizable).
3. Resize and place it, then set its opacity in LockStar. The widget has no background or opacity of its own.
It also works as a normal home-screen widget.

## Update frequency (limitation)
- Android updates the widget on its own **about every 30 minutes** (`updatePeriodMillis=1800000`, the system's minimum). The number can be up to ~30 minutes old.
- **Tap the widget** to refresh it right away. Opening the app or pressing **Refresh** updates every instance.
- Totals are rebuilt from the raw usage-event stream as foreground sessions, and apps on screen at the same time are counted once in the total. Since v2.6 this uses a **single-foreground model**: exactly one app is foreground at a time — another app's activity resuming ends the current app's session, the current app pausing/stopping ends it, and turning the screen off or shutting down ends it. Why: the earlier per-activity tracking kept an app "open" until *all* its activities paused, so one leaked activity (a resume whose matching pause never arrives, common in Samsung Settings' sub-screens) made that app absorb nearly every screen-on period (Settings credited 4h 31m on 2026-12-01). The single-foreground model is robust against such leaks. An app whose first event in the range is a pause (it was already on screen at midnight) is counted from the range start. Android's aggregate daily buckets are used only as a fallback when the event stream is empty. Figures can still differ slightly from Digital Wellbeing (picture-in-picture / split-screen attribution).
- `Of waking hours today` / `N% lost` (pattern D): screen time since wake-up (4:30) divided by the time elapsed since 4:30, capped at 100%; skipped until 30 minutes after wake-up.

## Daily cap (v1.4)
1. Open the **Time Lost** app and scroll to the **Cap** section (it shows `Cap: 5h 00m` or `Cap: not set`).
2. Pick hours (0–16) and minutes (5-minute steps), then tap **Save cap**. Tap **Clear cap** to remove it.
3. Widgets refresh immediately. With a cap set, the rotation adds three cap displays:
   - `Cap remaining` / `1h 05m left`, or `Over your cap` / `+42m` once you pass it
   - `Will today stay under 5h?` / today's total
   - `Under cap this week` / `3 of 4 days` (Monday through today)
   With no cap set, these are skipped.
- The weekly count uses daily totals the app stores on each widget update and each time the app is opened. **This history only accumulates from v1.4 onward**, so days before installing v1.4 (or days the widget never updated) are left out of both numbers. A past day's stored total is the last value seen that day, so it can be slightly low if the widget didn't update near midnight. History older than 14 days is deleted.

## Unlock alert + big overlay (v2.0: rebuilt on an accessibility service)
Every time you unlock the phone, Time Lost posts an alert notification (sound, vibration, pop-up) and shows a large overlay across the middle of the screen:
```
Time lost today
3h 33m
Unlocks today: 23 · Cap remaining: 1h 05m left
```
(the cap part reads "Over your cap: +42m", or is left out when no cap is set). The notification has the same numbers:
```
Unlocks today: 23
Time lost: 3h 33m
Cap remaining: 1h 05m left      (or "Over your cap: +42m", or "Cap: not set")
```

### Why an accessibility service
v1.6–v1.8 detected unlocks with a foreground service. On One UI 9 / Android 17 that service was killed or never received unlocks (diagnostics showed "Last unlock signal: none yet" even with everything allowed). An **accessibility service** is bound and kept running by Android itself, so One UI can't put it to sleep like an ordinary app service, and the overlay window it owns needs no "Display over other apps" permission. v2.0 builds the whole unlock feature on that one service instead of layering more workarounds.

The service does not read the screen or any app content (`canRetrieveWindowContent=false`). It only listens for the system "user unlocked" signal.

### Setup (one time)
1. Install v2.0, open **Time Lost**, and grant usage access (above). On Android 13+ allow notifications when asked (or tap **Allow notifications**).
2. **Allow restricted settings** (needed because the app is sideloaded): Settings → Apps → **Time Lost** → top-right **⋮** menu → **Allow restricted settings** → confirm. If that menu item isn't there, first try step 3 once; Android blocks it and then the item appears.
3. In the app, tap **Open accessibility settings** → **Installed apps** (or "Downloaded apps") → **Time Lost** → turn it on → confirm.
4. Go back to the app. The line reads **Accessibility service: ON**.

The app shows the same hint under the button: "If Android blocks enabling it: Settings > Apps > Time Lost > top-right menu > Allow restricted settings, then try again."

### Behaviour
- **Notify on every unlock** (on by default) gates everything: when off, unlocks are still recorded in diagnostics but nothing is posted or shown, and turning it off removes a still-visible alert right away.
- **Alert notification:** posted on every unlock on the **Unlock alerts** channel (high importance, default sound + vibration). It removes itself after 10 seconds. Sound and vibration come from that channel, so change them under Android's notification settings for Time Lost → **Unlock alerts**. No sound is played by the app itself.
- **Big overlay on unlock** (on by default): appears about 0.6 s after unlock; if the lock screen is still up it retries up to 3 times, 0.4 s apart; if the system drops it right after it appears, it is shown once more. It shows for **4 seconds**, **tap to dismiss**. It needs usage access but not notification permission.
- **Send test notification** posts the alert notification once so you can preview the sound and pop-up. It can't show the overlay (only the accessibility service can); unlock the phone to see that.
- **The count can lag by one:** the unlock that triggers the alert may not be counted yet when the stats are built.

### Diagnostics
Three lines in the app, refreshed when you open it:
- `Last unlock signal: HH:mm:ss` — the service received an unlock. "none yet" means the service isn't enabled or hasn't seen an unlock.
- `Last post result: <result>` — `POSTED`, `SKIPPED_TOGGLE_OFF`, `SKIPPED_NO_USAGE_PERMISSION`, `SKIPPED_NO_NOTIF_PERMISSION`, `SKIPPED_NO_DATA`, `FAILED_EXCEPTION`. The test button writes `TEST: <result>`.
- `Last overlay: HH:mm:ss / <result>` — `SHOWN`, `SHOWN_AFTER_READD` (dropped once, shown again), `KEYGUARD_TIMEOUT` (lock screen still up after the retries), `ADD_FAILED (<reason>)` (the system refused the window). Nothing is recorded while the overlay switch is off.

### What v2.0 removed, and why
- **Foreground service** (and its persistent stats notification): the part that was being killed on One UI 9. The accessibility service replaces it. A leftover persistent notification from v1.8 is removed when you turn the toggle off.
- **Boot receiver:** Android rebinds an enabled accessibility service after reboot by itself.
- **"Display over other apps" overlay:** the overlay is now an accessibility overlay window, which needs no permission. The `NO_PERMISSION` overlay result is gone.
- **Full-screen intent** on the alert: it was a fallback for the unreliable overlay and needed its own special permission.
- **App-played sound** (v1.7): the alert channel plays the sound now, so it follows your notification settings.
- Permissions dropped: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `RECEIVE_BOOT_COMPLETED`, `USE_FULL_SCREEN_INTENT`, `SYSTEM_ALERT_WINDOW`. The battery "Never sleeping apps" advice is no longer needed for unlock detection.

## Today's breakdown (v2.5, diagnostic)
At the bottom of the app, **Show breakdown** lists the top 12 packages by foreground time today (`<app> — <time>`), followed by `Union total` (the number the widget shows) and `Sum of apps` (per-package times added up). Nothing is excluded — launcher (One UI Home), System UI and Time Lost itself are included — so you can see exactly which packages make Time Lost's total larger than Digital Wellbeing's. Tap again to refresh. It changes no computation.

## Build
```
cd ~/workspace/time-lost-widget
./gradlew assembleDebug        # thin script: sources smart-reply/tools/env.sh, runs local Gradle 8.14.3 in-process
cp app/build/outputs/apk/debug/app-debug.apk TimeLost-v<versionName>.apk   # versionName from app/build.gradle.kts
```
Toolchain is the same as SmartReply: AGP 8.13.2, Kotlin 1.9.24, compileSdk/targetSdk 36, minSdk 29, build-tools 36.0.0, JDK 17.
`gradlew` is not the standard Gradle wrapper. This sandbox can't download Gradle or fork a daemon, so it calls the local install the same way SmartReply does.
