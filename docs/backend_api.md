# Takeover Backend & Action Contracts (`com.wide.takeover`)

## Configuration Keys (`AppConfig`)

Preferences are stored as strings in `SharedPreferences("config")` and synchronized to `HookConfigSnapshot` (filtering out `__version` and `*_label` display-only keys).

| Key / Helper | Default / Values | Role |
|---|---|---|
| `gestures_enabled` | `"true"` (seeded once by `TakeoverBootstrap`) | Global edge gesture interception switch |
| `has_bootstrapped_takeover` | `"true"` after first bootstrap | Prevents `TakeoverBootstrap` from overwriting user edits |
| `zone_enabled_bottom` | `"true"` (seeded once by `TakeoverBootstrap`) | Enables the full-edge `bottom` touch zone |
| `bottom_swipe_up` | `"dummy_takeover"` (seeded once) | Action code triggered by swiping up on `bottom` zone |
| `bottom_swipe_up_label` | Localized `@string/action_dummy_takeover` | UI-only display label (excluded from hook snapshot) |
| `app_transition_scale_rotate_enabled` | `"true"` by default | Enables `AppTransitionHook` (`TransitionController.requestStartTransition` `IRemoteTransition` override) |
| `app_transition_rotation_degrees` | `"45"` (`0`–`720`) | Peak rotation angle (degrees) for App Open (`-angle -> 0`) and App Close (`0 -> +angle`) |
| `app_transition_duration_ms` | `"380"` (`120`–`1200`) | Duration in ms for `Choreographer`-driven `SurfaceControl.Transaction` scale+rotate animation |

## Action Identifier: `dummy_takeover`

- **Constant**: `AppConfig.DUMMY_TAKEOVER_ACTION = "dummy_takeover"`
- **Visibility (`ActionVisibilityPolicy`)**: Visible in all picker scopes (`GESTURE`, `KEY`, `PIE_SLOT`, `CUSTOM_PANEL_SLOT`, `SIDE_BAR_SLOT`, `MULTI_ACTION_EDITOR`, condition branches, and sub-gestures).
- **Lockscreen Policy (`LockscreenActionPolicy`)**: `requiresUnlock("dummy_takeover") == true` (queued until unlock when keyguard is locked).
- **Execution**:
  - Hook process (`GestureActionDispatcher`): launches `ComponentName(BuildConfig.APPLICATION_ID, "com.wide.takeover.ui.DummyTakeoverActivity")` with `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_SINGLE_TOP | FLAG_ACTIVITY_CLEAR_TOP`.
  - App process (`AppActionExecutor`): launches `DummyTakeoverActivity` directly with `500L` ms step settle duration for multi-action previews.

## Action Identifier: `custom_recents`

- **Constant**: `AppConfig.CUSTOM_RECENTS_ACTION = "custom_recents"`
- **Visibility (`ActionVisibilityPolicy`)**: Visible in all picker scopes (`GESTURE`, `KEY`, `PIE_SLOT`, `CUSTOM_PANEL_SLOT`, `SIDE_BAR_SLOT`, `MULTI_ACTION_EDITOR`, condition branches, and sub-gestures).
- **Lockscreen Policy (`LockscreenActionPolicy`)**: `requiresUnlock("custom_recents") == true` (queued until unlock when keyguard is locked).
- **Execution & IPC (`IRecentsSession`)**:
  - Hook process (`TaskSnapshotCaptureHook` + `RecentTasksController` + `TaskSnapshotBridge` + `SnapshotImageCodec`): intercepts `TaskSnapshotController`/`AbsAppSnapshotController`/`TaskSnapshotCache`/`SnapshotCache` and `ITaskSnapshotListener` at capture time into `TaskSnapshotCacheStore` (bounded LRU, preserving full-res previews before Android 17's 5000 ms low-res eviction). When `custom_recents` triggers, `RecentTasksController` queries `IActivityTaskManager`/`ActivityManager` tasks, filters out home launchers and Takeover switcher activities via `RecentTaskFilter`, pre-captures the current foreground task via `TaskSnapshotBridge` (Android 17 `TaskSnapshotManager`/`ITaskSnapshotManager`, legacy `IActivityTaskManager`, or `WindowManagerService.mTaskSnapshotController`/`mSnapshotController`), encodes `HardwareBuffer` + `ColorSpace` to `ARGB_8888` `WEBP_LOSSY` bytes via `SnapshotImageCodec`, and launches `com.wide.takeover.ui.CustomRecentsActivity` with `ArrayList<RecentTaskItem>` (`extra_recent_tasks`) and an `IRecentsSession` Binder (`extra_recents_session_bundle`).
  - `IRecentsSession` AIDL contract (UID-verified to `com.wide.takeover`):
    - `getTaskSnapshotBytes(taskId: Int): ByteArray?`: primary thumbnail endpoint returning pre-captured, capture-hook-cached, or on-demand `ARGB_8888` `WEBP_LOSSY` image bytes.
    - `getTaskSnapshotBuffer(taskId: Int): HardwareBuffer?`: legacy/fallback endpoint returning raw `HardwareBuffer` when byte encoding is bypassed.
    - `switchToTask(taskId: Int): Boolean`: restores the actual task through `IActivityTaskManager.startActivityFromRecents(taskId, Bundle())`; non-negative ActivityManager start results are treated as success. If that method is unavailable or fails, `moveTaskToFront` is used only as a fallback and success is verified against the top running task.
    - `removeTask(taskId: Int): Boolean`
    - `clearAllTasks(): Int`
    - `getDiagnosticsReport(): String`: returns the bounded in-memory `system_server` Recent backend log (including `CaptureHook` installation and method discovery telemetry) to the verified app caller.
  - App process (`CustomRecentsViewModel`): collects Binder, Snapshot, byte-decode/`HardwareBuffer`, Bitmap, and task-switch events. The Recent UI export action merges this with the backend report and writes a text file through Android's Storage Access Framework only after the user chooses a destination.
  - App process (`AppActionExecutor`): dispatches `HookConfigSnapshot.ACTION_EXECUTE_ACTION` (`"custom_recents"`) to `system_server` (with direct `CustomRecentsActivity` launch fallback) and `500L` ms step settle duration.

### Android 17 (API 37) `TaskSnapshot` Compatibility & Invariants

- **Payload validation required**: `TaskSnapshotManager.takeTaskSnapshot` / `getTaskSnapshot` may return a non-null `TaskSnapshot` whose `getHardwareBuffer()` is `null`. `TaskSnapshotBridge` must check `SnapshotImageCodec.hasUsablePayload(candidate)` before short-circuiting so resolution sweeps (`RESOLUTION_HIGH`, `0`, `1`, `2`), `latestId` (`0L`, `-1L`), `WindowManagerService.mTaskSnapshotController` (`getSnapshot(int, int)`, `getSnapshot(int, int, int)`, `getSnapshotFromDisk(int, int, boolean, int)`), and live `RootWindowContainer.anyTaskForId` + `controller.snapshot(task)` fallbacks still run.
- **Buffer ownership & color space**: Inside `system_server` capture-time hooks (`TaskSnapshotCaptureHook` on `TaskSnapshotController`, `AbsAppSnapshotController`, and `TaskSnapshotCache`), copy `HardwareBuffer` + `ColorSpace` synchronously to `Bitmap.Config.ARGB_8888` before `WEBP_LOSSY` compression, and never call `HardwareBuffer.close()` on `system_server`'s own live buffer.
- **Incompatible APIs on Android 17**: Do not depend on `ActivityTaskManagerService.takeTaskSnapshot(int, boolean)` / `getTaskSnapshot(int, boolean)` (removed), `com.android.server.wm.SnapshotManagerService` (absent on tested Android 17 builds), `TaskSnapshotManager.registerTaskSnapshotListener` (absent on tested builds), or casting `TaskSnapshot.getSnapshot()` (`GraphicBuffer`) to `HardwareBuffer`.

## Cross-Process Sync & Isolated Paths

- Snapshot file (`HookConfigSnapshot`): `/data/system/takeover/hook_config.properties` (fallback `/data/user_de/0/com.wide.takeover/files/hook_config.properties`).
- Clipboard history (`HookClipboardHistoryStore`): `/data/system/takeover/clipboard_history.properties`.
- Broadcast actions (`HookConfigSnapshot`): prefixed with `com.wide.takeover` (`BuildConfig.APPLICATION_ID`).
- Background services/receivers: `com.wide.takeover.ACTION_BACKGROUND_UPDATE_CHECK`, `com.wide.takeover.ACTION_SKIP_UPDATE_VERSION`, `com.wide.takeover.ACTION_DISABLE_GAME_MODE`, `com.wide.takeover.ACTION_TURN_OFF_FLASHLIGHT`.
