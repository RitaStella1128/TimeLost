# Brief: Time Lost widget (Android, Kotlin)

## Goal
Standalone Android app providing a resizable home-screen AppWidget that Rita will place on his Galaxy S25 lock screen via Good Lock LockStar. Widget shows today's total phone usage framed as lost time.

## Rita's requirements (verbatim in substance — do not alter)
- Text only, 2 lines, center-aligned:
  - Line 1: `Time lost today` (smaller)
  - Line 2: the duration, e.g. `3h 42m` (much larger, bold, high impact)
- Widget background: fully transparent (no background drawable, no pill, no card)
- Text color: white (simple, v1)
- Opacity is adjusted on the LockStar side; the widget itself must not bake in opacity/background

## Functional spec
- Data: UsageStatsManager. Sum totalTimeInForeground across all packages from local midnight (device timezone) to now via queryAndAggregateUsageStats (fallback queryUsageStats INTERVAL_DAILY if aggregate empty).
- Format: >=1h -> `3h 42m` (minutes zero-padded 2 digits); <1h -> `42m`; 0 -> `0m`.
- Permission: android.permission.PACKAGE_USAGE_STATS. Check via AppOpsManager (OPSTR_GET_USAGE_STATS). No permission -> widget line 2 shows `--` and main activity explains + button opens Settings.ACTION_USAGE_ACCESS_SETTINGS.
- Main Activity (launcher): shows same 2-line preview large, permission status, button to usage-access settings, Refresh button (updates all widget instances).
- Widget updates: updatePeriodMillis=1800000; tapping the widget triggers immediate refresh (PendingIntent broadcast ACTION_REFRESH to the provider) AND if no permission, opens main activity instead. Also refresh in onUpdate/onEnabled.
- Widget provider XML: minWidth/minHeight approx 2x1 (110dp x 40dp), targetCellWidth=2 targetCellHeight=1, resizeMode=horizontal|vertical, widgetCategory=home_screen, description set.
- Layout: LinearLayout vertical, gravity center, both TextViews centered, width match_parent. Line1 ~14sp, line2 ~36sp bold. No background attribute anywhere. Text shadow OFF (keep simple per Rita).

## Tech constraints
- New project at ~/workspace/time-lost-widget/ (this dir). Single-module, Kotlin, no Compose, no network, no extra permissions, no analytics.
- Reuse toolchain/versions from ~/workspace/smart-reply/app (copy its gradle wrapper, AGP/Kotlin versions, gradle.properties pattern): compileSdk 36, buildTools 36.0.0, minSdk 29, targetSdk 36, Java 17.
- applicationId: app.rei.timelost ; versionCode 1, versionName "1.0"
- Signing: debug build MUST use pinned keystore ~/workspace/smart-reply/tools/debug.keystore (storePassword android, alias androiddebugkey, keyPassword android) via signingConfig like SmartReply, so reinstalls update in place.
- local.properties: sdk.dir=/home/hatch/workspace/dvcam2003/tools/android-sdk ; JAVA_HOME=/home/hatch/workspace/dvcam2003/tools/jdk17

## Deliverables + evidence (report all)
1. `./gradlew assembleDebug` succeeds.
2. Copy final APK to ~/workspace/time-lost-widget/TimeLost-v1.0.apk
3. Report: APK size; `apksigner verify --print-certs` SHA-256 (must start 9fd72301); `aapt dump badging` package/version; `aapt dump permissions` (must list only PACKAGE_USAGE_STATS); grep proof that layout has no android:background.
4. Short README.md in project root: install steps, granting usage access, adding via LockStar, update-frequency limitation (30 min system cadence + tap to refresh).
