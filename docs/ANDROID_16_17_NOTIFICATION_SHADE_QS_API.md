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
