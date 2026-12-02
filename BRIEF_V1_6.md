# Brief v1.6: foreground-service unlock detection (manifest receiver never fires)

## Diagnosis (confirmed on device)
v1.5.1 diagnostics: `Last unlock signal: none yet` after multiple unlocks, while test post = POSTED. The manifest-registered USER_PRESENT receiver is never delivered on Rita's One UI even with battery Unrestricted. Posting path is fully healthy. Replace detection with a foreground service holding a context-registered receiver.

## Design
- New `UnlockWatchService` (foreground service):
  - On create/start: build the current stats notification via existing UnlockNotifier logic and call startForeground(NOTIFICATION_ID=1001, notification, FOREGROUND_SERVICE_TYPE_SPECIAL_USE on API 34+).
  - Registers a context-registered BroadcastReceiver (RECEIVER_NOT_EXPORTED) for ACTION_USER_PRESENT. On each event: record diag (diag_last_present_ms etc., same as v1.5.1), recompute stats off the main thread, and update notification ID 1001 in place (same content rules as v1.5: title unlocks, lines time lost + cap remaining/over/not set).
  - START_STICKY. On destroy: unregister receiver.
  - If toggle OFF or notification permission missing at start: stopSelf (do not crash); MainActivity is responsible for only starting it when appropriate.
- Refactor: extract the "build stats notification" part of UnlockNotifier.postIfAllowed into a reusable function returning (PostOutcome, Notification?) so both the test button path and the service use one implementation. Keep postIfAllowed for the test button (it may keep using notify() directly).
- Manifest:
  - Permissions: add FOREGROUND_SERVICE and FOREGROUND_SERVICE_SPECIAL_USE.
  - Service declaration: exported=false, foregroundServiceType="specialUse", with `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="Detects device unlock to update a screen-time awareness notification"/>`.
  - REMOVE the manifest UnlockReceiver registration (dead path; service is now the only detector). Keep the UnlockReceiver class file deleted or unregistered — prefer deleting the class and its manifest entry.
  - Add a BOOT_COMPLETED receiver (exported=false is NOT allowed for BOOT_COMPLETED; use exported=true with the boot permission) + RECEIVE_BOOT_COMPLETED permission: on boot, if toggle ON and notification permission granted, startForegroundService(UnlockWatchService). Wrap in try/catch.
- MainActivity:
  - Toggle ON -> ensure notification permission (existing flow) -> startForegroundService. Toggle OFF -> stopService + cancel notification 1001.
  - onResume: if toggle ON and permission granted, (re)start the service (idempotent) so opening the app revives it.
  - Diagnostics lines stay and now reflect the service path. Test button stays.
- Widget, patterns, cap: unchanged.

## Version / deliverables
- versionCode 8, versionName "1.6"
- README: update unlock-notification section: now uses a lightweight foreground service whose persistent notification IS the stats notification; boot restart; battery Unrestricted still recommended.
- Do NOT run gradle/builds. Edit code only; report changed files, how startForeground is called (API-level handling), and anything not implemented as specified.
