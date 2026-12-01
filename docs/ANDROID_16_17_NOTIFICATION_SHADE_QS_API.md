# Android 16/17 Notification Shade & Quick Settings API Notes

Status: research baseline for the takeover implementation. Keep this file version-specific; verify OEM behavior on the target ROM before relying on hidden framework internals.

## Project baseline

- Current Gradle config: `compileSdk = 36`, `targetSdk = 36`, `minSdk = 35`.
- Android 16 = API 36. Android 17 = API 37.
- Compile against API 36 for the Android 16 baseline. Bump to API 37 only when the Android 17 SDK used by CI is installed and the project intentionally adopts its APIs.
- This project runs LSPosed hooks in `system_server`; that is materially different from an ordinary app. Prefer public framework APIs where they exist, and isolate hidden/SystemUI hooks behind version-specific adapters.

## Terminology

- **Notification shade**: the pull-down surface containing notifications and often the Quick Settings affordance.
- **Quick Settings (QS) panel**: the system tile surface opened by pulling down again or using a QS-only gesture.
- **Quick Settings tile**: one individual tile. Android's public `TileService` API creates an addable tile inside the OS-owned QS panel; it does not let an app replace the whole panel.
- **SystemUI shade**: the actual OS implementation. There is no public SDK API that hands an app ownership of the complete notification shade or QS panel.

## Recommended ownership model

1. Keep gesture recognition and takeover decisions in the existing `system_server` hook layer.
2. Render the custom shade/QS surface as a dedicated overlay/window owned by Takeover, separate from the launcher and existing anchored Quick Settings popup.
3. Keep the notification source behind an adapter. Reuse the existing `NotificationEdgeService` listener rather than registering a second listener.
4. Keep tile state and operations in `QuickSettingsController`; UI code must not call framework services directly.
5. Put all SystemUI interception/hiding behind an Android-version adapter. Do not scatter class names or reflection strings through the UI.

## API matrix

| Feature | Public API | Android 16 / 17 status | Permission / limitation |
|---|---|---|---|
| Read active notifications | `NotificationListenerService.getActiveNotifications()` | Stable, long-standing | Requires the user to enable notification-listener access. Call after `onListenerConnected()`. |
| Observe notification changes | `onNotificationPosted`, `onNotificationRemoved`, `onNotificationRankingUpdate` | Stable | Listener receives ranking and notification callbacks; preserve grouping, ongoing/clearable state, and user/profile boundaries. |
| Dismiss one / all | `cancelNotification(key)`, `cancelAllNotifications()` | Stable | Call from the connected listener service, not an unrelated ordinary app context. |
| Open a notification | `StatusBarNotification.notification.contentIntent.send()` | Stable | Handle missing/canceled PendingIntents. Honor `FLAG_AUTO_CANCEL`; use notification actions separately. |
| Standard app-provided QS tile | `TileService`, `Tile`, `TileService.requestListeningState()` | Stable | The OS owns the panel. Service must declare `BIND_QUICK_SETTINGS_TILE`; user adds the tile. Not a whole-shade takeover API. |
| Wi-Fi | `WifiManager` | Read APIs stable; direct enable/disable is restricted/deprecated for ordinary apps on modern Android | In this project, call from privileged system context only if the framework permission check actually permits it; otherwise route through the platform's supported tile/controller path. |
| Bluetooth | `BluetoothAdapter` | Read state stable; enable/disable restricted for ordinary apps on Android 13+ | System/privileged context or platform QS controller. Do not assume a runtime permission grants toggle authority. |
| Airplane mode | `Settings.Global.AIRPLANE_MODE_ON` | Read is stable; writing the setting and broadcasting the change is not a supported ordinary-app toggle contract | Use privileged framework path and verify radio state after the request. Do not treat a broadcast as the state-changing API. |
| Mobile data | `TelephonyManager.setDataEnabledForReason(DATA_ENABLED_REASON_USER, enabled)` | API 31+; available in API 36 and 37 | Requires `MODIFY_PHONE_STATE` or carrier privileges for user reason. `ACCESS_NETWORK_STATE` is enough to read some state, not to toggle it. |
| DND | `NotificationManager.setInterruptionFilter()` | Stable | Requires notification-policy access; check `isNotificationPolicyAccessGranted()`. |
| Brightness | `DisplayManager` display brightness APIs / `Settings.System` | API surface and privilege requirements vary | Writing system brightness settings normally requires `WRITE_SETTINGS` special access. A system_server/privileged route can use the framework display service, but isolate it. |
| Rotation lock | `Settings.System.ACCELEROMETER_ROTATION` | Stable setting key | Writing requires system-settings write access for ordinary apps; update state from the setting, not an optimistic UI toggle. |
| Flashlight | `CameraManager.setTorchMode()` | Stable | Camera permission/availability and camera-in-use failures must be handled. |
| Hotspot | `TetheringManager.startTethering/stopTethering()` | Stable modern API | Requires privileged tethering permissions; ordinary apps cannot assume they can start tethering. |
| Location master switch | `LocationManager.isLocationEnabled()` | Stable read API | There is no ordinary-app public API to flip the master location switch. Use the privileged platform controller path. |
| Battery Saver | `PowerManager.isPowerSaveMode()` | Stable read API | Public write/toggle API is not available to ordinary apps; privileged framework route required. |
| Auto-sync | `ContentResolver.get/setMasterSyncAutomatically()` | Stable | `WRITE_SYNC_SETTINGS` is normal permission; verify multi-user/profile behavior. |
| Dark theme | `UiModeManager` / configuration | Stable | Public mode APIs exist, but changing global night mode may be policy-/OEM-dependent. Re-read configuration after change. |
| Night Light | `ColorDisplayManager` | API availability varies; some operations are privileged | Treat as platform-specific; don't promise a universal public toggle. |
| Window animation scales | `Settings.Global` keys | Values readable; writes are privileged/restricted | This is an advanced/debug tile, not a normal user-facing QS control. |
| Bypass charging | No cross-OEM Android API | Not supported as a portable tile | Explicitly excluded. OEM/kernel-specific. |


## Third-party Quick Settings tiles: discovery and runtime hosting

There are two separate layers. Do not treat them as one global service.

### 1. Discovery registry: PackageManager

An app advertises a third-party tile by declaring an exported TileService with an intent filter for TileService.ACTION_QS_TILE and android:permission="android.permission.BIND_QUICK_SETTINGS_TILE". PackageManager indexes that service declaration. AOSP SystemUI's TileQueryHelper.addPackageTiles() discovers candidates using the same PackageManager query:

```kotlin
val matches = XposedHelpers.callMethod(
    packageManager,
    "queryIntentServicesAsUser",
    Intent(TileService.ACTION_QS_TILE),
    0,
    currentUserId,
) as List<ResolveInfo>

val candidates = matches.mapNotNull { resolveInfo ->
    val service = resolveInfo.serviceInfo ?: return@mapNotNull null
    if (service.permission != Manifest.permission.BIND_QUICK_SETTINGS_TILE) {
        return@mapNotNull null
    }
    val component = ComponentName(service.packageName, service.name)
    // service.loadLabel(packageManager), service.loadIcon(packageManager), component
}
```

- This returns services that declare the QS action for the requested Android user. It is the correct place to discover available candidates; no manifest scraping or separate third-party app database is needed. The three-argument queryIntentServicesAsUser overload is a hidden/System API (and requires INTERACT_ACROSS_USERS for cross-user queries), so normal compileSdk app code cannot assume it is directly callable. This project can isolate the call in its system_server/Xposed adapter; keep the hidden call out of UI code.
- Use the active/current user ID, not UserHandle.myUserId() by assumption. SystemUI's implementation uses UserTracker.getUserId(). system_server itself runs as the system user, which is not necessarily the foreground user. Query and bind for the same user.
- Filter on the service's required BIND_QUICK_SETTINGS_TILE permission, and handle disabled, missing, unavailable, or icon-less components. AOSP's customizer also excludes components already in its stock-tile list.
- TileQueryHelper can display an unselected candidate using the manifest label and icon. It does not need to bind every discovered app merely to populate the add-tile picker.

### 2. Which tiles the user actually added

The available-service query is not the same as the user's selected tile list. AOSP tracks the ordered current tile specs per user through TileSpecRepository; the persisted setting is Settings.Secure.SYSUI_QS_TILES (sysui_qs_tiles). A third-party tile spec has the form custom(package/class).

For a replacement panel that should show the user's existing tiles, read the current user's selected specs and resolve each custom(...) component. Do not call onTileAdded() for every PackageManager result: that lifecycle callback means the user actually added the tile. Treat changes to sysui_qs_tiles as system-owned state; do not blindly write the setting as a shortcut because SystemUI's repositories can reconcile and overwrite it.

### 3. Runtime host: SystemUI's TileServices

The actual AOSP host is not PackageManager and is not a getSystemService() service:

- CustomTile is SystemUI's QSTileImpl implementation for an app-provided tile.
- TileServices is an @SysUISingleton in the com.android.systemui process. It implements the hidden IQSService Binder interface, tracks CustomTile, TileServiceManager, component and per-tile token mappings, and validates the calling package UID.
- TileServiceManager and TileLifecycleManager manage each app service's binding and lifecycle.
- When binding, SystemUI puts the IQSService Binder and a per-tile Binder token into the service Intent as TileService.EXTRA_SERVICE and TileService.EXTRA_TOKEN, then uses bindServiceAsUser().
- The app-side TileService uses that Binder/token pair to obtain its Tile, report state changes (updateTile()), and receive lifecycle events such as onTileAdded, onStartListening, onClick, onStopListening, and onTileRemoved.

TileServices is therefore the central runtime host for currently-added tiles, but it is an in-process SystemUI object. It is not registered as a named Binder service in ServiceManager, and system_server cannot obtain that Java singleton simply by asking PackageManager or calling getSystemService().

### 4. Permission and what this project can do

AOSP declares android.permission.BIND_QUICK_SETTINGS_TILE as a signature-protected service-binding permission (the current AOSP main manifest also carries the recents protection flag). It is not a runtime permission prompt. The tile provider declares it on its service; the trusted system host is allowed to bind. The android/system_server process has the platform system identity, so the Takeover hook can use its system_server context to perform the same discovery and, subject to the target ROM's checks, bind to provider services. Do not move this binding into the ordinary com.wide.takeover app process and expect it to inherit the system permission.

When code is entered through a Binder callback, clear the incoming Binder identity around PackageManager/bind operations if the call must run as the system host, and always restore it in finally. Do not assume LSPosed injection alone changes the calling UID.

Discovery alone only provides component metadata. To make a third-party tile interactive outside SystemUI, the host must also implement the hidden IQSService side of the protocol: issue unique per-tile tokens, pass the host Binder/token extras, receive and validate callbacks, provide/update the Tile parcelable, dispatch click/listening/lifecycle events, and handle user changes, service death, package removal, dialogs/unlock/activity requests and bind/unbind policy. This is substantially more than calling an app's exported service with a plain Intent.

### 5. Takeover-specific finding and implementation direction

Current repository code does not implement third-party tiles:

- QuickSettingsController is a fixed controller for built-in Wi-Fi, Bluetooth, airplane mode, hotspot, DND, flashlight, rotation, brightness, volume and media controls.
- QuickSettingsPanelManager renders those fixed controls. There is no TileService.ACTION_QS_TILE discovery, IQSService host, custom-tile token map, or third-party service lifecycle in the current QS implementation.
- The gesture hook and this overlay/controller currently execute from the existing system_server hook path, so the right place for PackageManager discovery is the privileged backend, not Compose/UI code.

There are two viable ways to reuse third-party behavior:

1. **Reuse the real SystemUI tile engine (best compatibility with already-added tiles):** add a versioned LSPosed hook for the com.android.systemui process, capture/bridge the active QSHost/CustomTile state and click operations, and expose a narrow Binder bridge to Takeover's overlay. This reuses SystemUI's existing TileServices and lifecycle instead of creating a second host. It is coupled to AOSP/OEM SystemUI internals and requires a new SystemUI process hook; the current MainHook only handles the android package.
2. **Host TileServices independently in system_server (more standalone, much more work):** use PackageManager for discovery and the selected-spec setting for the user's list, then implement a version-isolated IQSService Binder host plus per-tile binding/lifecycle manager. This allows Takeover to own the tile backend, but reimplements a large part of SystemUI's protocol and lifecycle.

Do not start by merely listing queryIntentServicesAsUser() results and treating each result as a live tile. First decide whether the replacement panel will reuse the native SystemUI tile engine or own a separate TileService host. For the current product goal—keeping third-party tiles users have already added working in the replacement Quick Settings—reusing the live SystemUI CustomTile backend is the better first investigation. Validate the exact class/constructor/method signatures against the device's Android 17/OEM SystemUI before coding.

### AOSP implementation references

- [Quick Settings Tiles architecture (Android 16 QPR2)](https://android.googlesource.com/platform/frameworks/base/+/android16-qpr2-release/packages/SystemUI/docs/qs-tiles.md)
- [TileQueryHelper: PackageManager discovery](https://android.googlesource.com/platform/frameworks/base/+/master/packages/SystemUI/src/com/android/systemui/qs/customize/TileQueryHelper.java)
- [TileServices: SystemUI Binder host](https://android.googlesource.com/platform/frameworks/base/+/b18dd359a5f4/packages/SystemUI/src/com/android/systemui/qs/external/TileServices.java)
- [TileLifecycleManager: service binding and lifecycle](https://android.googlesource.com/platform/frameworks/base/+/master/packages/SystemUI/src/com/android/systemui/qs/external/TileLifecycleManager.java)
- [TileService public framework implementation (Android 16 QPR2)](https://android.googlesource.com/platform/frameworks/base/+/android16-qpr2-release/core/java/android/service/quicksettings/TileService.java)
- [BIND_QUICK_SETTINGS_TILE permission declaration (AOSP main; verify the protection flags on the target ROM)](https://android.googlesource.com/platform/frameworks/base/+/main/core/res/AndroidManifest.xml)
- [PackageManager.queryIntentServicesAsUser hidden/System API](https://android.googlesource.com/platform/frameworks/base/+/main/core/java/android/content/pm/PackageManager.java)


## Permission model: do not overgeneralize

- LSPosed gives this module code execution inside hooked processes; it does **not** automatically make every call execute with the permissions of that process. The calling UID, Binder identity, service-side permission checks, and the context/service used still matter.
- Code running in `system_server` can often call privileged services that an app process cannot. Prefer invoking the actual framework service/API from the hook process over adding fake runtime permission prompts.
- `WRITE_SETTINGS`, `WRITE_SYNC_SETTINGS`, `MODIFY_PHONE_STATE`, `MANAGE_NOTIFICATIONS`, `ACCESS_NOTIFICATION_POLICY`, and internal SystemUI permissions are not interchangeable. A normal permission, special app-op, signature permission, and privileged permission have different grant paths.
- Never silently show a tile as working when the underlying operation throws or is rejected. Surface unavailable/unsupported state and refresh from the authoritative system state.

## Android 16 vs Android 17

- The stable notification-listener and TileService contracts remain the foundation on both API 36 and API 37.
- API 37 adds framework surface in various areas, but it does not introduce a public API for taking ownership of the complete SystemUI notification shade or Quick Settings panel.
- Keep the same public-API adapter for API 36/37 unless an API-level check or source inspection demonstrates a real difference.
- SystemUI internals are not SDK contracts. Any hook into `CentralSurfaces`, shade window controllers, QS fragments, or command queues must be validated against the exact AOSP/OEM build and guarded by API/build fingerprints.

## Implementation notes for this repository

- Existing reusable code: `QuickSettingsController`, `SystemQuickSettingsIconResolver`, `QuickSettingsPanelManager`, and `NotificationEdgeService`.
- Do not create a second `NotificationListenerService`; extend the existing listener and expose a narrow, read-only snapshot/action bridge to the overlay.
- Notification data should include at least: key, package, user/profile, post time, ranking/importance, group key, group-summary flag, ongoing/clearable flags, category, title/text, content intent availability, and action metadata.
- Tapping a notification should send its content PendingIntent. Buttons/actions should send their own PendingIntents. Dismiss should call the listener's cancel API. Do not reconstruct app actions from labels.
- First implementation can render app icon + app label + title + text + timestamp in custom cards. Treat RemoteViews, messaging style, media controls, bubbles, inline replies, grouped children, full-screen intents, and work-profile redaction as separate follow-up work.
- QS compact mode should be a curated subset; expanded mode can show the full tile grid and brightness. Tile definitions should be data-driven and each tile should declare read-state, operation, availability, and permission/privilege requirements.
- Preserve the current anchored QS popup as a separate action. The new full shade is a distinct action and must not replace the old action's behavior.

## Official references

- [TileService](https://developer.android.com/reference/android/service/quicksettings/TileService)
- [Tile](https://developer.android.com/reference/android/service/quicksettings/Tile)
- [NotificationListenerService](https://developer.android.com/reference/android/service/notification/NotificationListenerService)
- [TelephonyManager](https://developer.android.com/reference/android/telephony/TelephonyManager)
- [Manifest.permission](https://developer.android.com/reference/android/Manifest.permission)
- [Settings.System](https://developer.android.com/reference/android/provider/Settings.System)
- [PowerManager](https://developer.android.com/reference/android/os/PowerManager)
