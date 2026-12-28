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
| `app_transition_scale_rotate_enabled` | `"true"` by default | Enables `AppTransitionHook` and unified interactive scrub transitions |
| `app_transition_rotation_degrees` | `"45"` (`0`–`720`) | Peak rotation angle (degrees) for App Open (`-angle -> 0`) and App Close (`0 -> +angle`) |
| `app_transition_duration_ms` | `"380"` (`120`–`8000`) | Duration in ms for `Choreographer`-driven `SurfaceControl.Transaction` app shell morph animation |
| `launcher_home_page_index` | `"1"` (0-indexed; Page 2 default) | Default home page scrolled to by `TakeoverHomeActivity` and Home actions |

## Action Identifier: `dummy_takeover`

- **Constant**: `AppConfig.DUMMY_TAKEOVER_ACTION = "dummy_takeover"`
- **Visibility (`ActionVisibilityPolicy`)**: Visible in all picker scopes (`GESTURE`, `KEY`, `PIE_SLOT`, `CUSTOM_PANEL_SLOT`, `SIDE_BAR_SLOT`, `MULTI_ACTION_EDITOR`, condition branches, and sub-gestures).
- **Lockscreen Policy (`LockscreenActionPolicy`)**: `requiresUnlock("dummy_takeover") == true` (queued until unlock when keyguard is locked).
- **Execution**:
  - Hook process (`GestureActionDispatcher`): launches `DummyTakeoverActivity` with `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_SINGLE_TOP | FLAG_ACTIVITY_CLEAR_TOP`; this compatibility entry point forwards to `TakeoverHomeActivity` in Launcher mode.
  - App process (`AppActionExecutor`): launches `DummyTakeoverActivity` directly with `500L` ms step settle duration for multi-action previews.

## Unified Launcher & Recents (`custom_recents` / `TakeoverHomeActivity`)

- **Action Constant**: `AppConfig.CUSTOM_RECENTS_ACTION = "custom_recents"`
- **Visibility (`ActionVisibilityPolicy`)**: Visible in all picker scopes (`GESTURE`, `KEY`, `PIE_SLOT`, `CUSTOM_PANEL_SLOT`, `SIDE_BAR_SLOT`, `MULTI_ACTION_EDITOR`, condition branches, and sub-gestures).
- **Lockscreen Policy (`LockscreenActionPolicy`)**: `requiresUnlock("custom_recents") == true` (queued until unlock when keyguard is locked).
- **Unified Destination (`TakeoverHomeActivity`)**:
  - Single-task HOME launcher (`android.intent.category.HOME`) & Recents host using `extra_home_mode` (`MODE_LAUNCHER = 0`, `MODE_RECENTS = 1`).
  - Defaults to `RecentsViewMode.GRID` (2-column Grid Recents with Deck toggle) and Workspace Page 2 (`launcher_home_page_index = 1`) with live search, bottom dock, and page pinning.
  - Reports icon `Rect`s and Card #0 `Rect` via `IRecentsSession.updateHomeLayoutBounds` so `AppTransitionHook` (`TransitionOriginRegistry`) and `UnifiedGestureTransitionController` morph windows continuously to/from real UI bounds.
- **Interactive Scrub & AIDL Contracts**:
  - `ITakeoverBridge` (`TakeoverBridgeService`, verified `SYSTEM_UID`/`"android"` caller):
    - `attachRecentsSession(sessionBinder: IBinder)`: pushes persistent `IRecentsSession` into `TakeoverSessionHolder` (which auto-registers `IHomeTransitionCallback`).
  - `IHomeTransitionCallback` (`oneway`):
    - `onScrubStart(targetMode: Int)`, `onScrubProgress(progress: Float, dragDxPx: Float, dragDyPx: Float)`, `onScrubSettle(outcome: Int)` (`OUTCOME_CANCEL_TO_APP = 0`, `OUTCOME_SETTLE_TO_RECENTS = 1`, `OUTCOME_SETTLE_TO_LAUNCHER = 2`).
  - `IRecentsSession` (UID/package-verified to `com.wide.takeover`):
    - `getTaskSnapshotBytes(taskId: Int): ByteArray?`: primary thumbnail endpoint returning pre-captured, capture-hook-cached, or on-demand `ARGB_8888` `WEBP_LOSSY` image bytes.
    - `getTaskSnapshotBuffer(taskId: Int): HardwareBuffer?`: legacy/fallback endpoint returning raw `HardwareBuffer` when byte encoding is bypassed.
    - `switchToTask(taskId: Int): Boolean` & `switchToTaskWithBounds(taskId: Int, sourceBounds: Rect?): Boolean`: restores the task through `IActivityTaskManager.startActivityFromRecents(taskId, Bundle())` (with verified `moveTaskToFront` fallback) and records origin bounds in `TransitionOriginRegistry`.
    - `launchAppWithBounds(packageName: String?, sourceBounds: Rect?): Boolean`: launches/unfreezes the target app via `FreezerAppLauncher` after recording icon bounds in `TransitionOriginRegistry`.
    - `updateHomeLayoutBounds(iconBoundsBundle: Bundle?, firstRecentsCardBounds: Rect?)`: syncs Launcher icon bounds and Card #0 bounds into `TransitionOriginRegistry`.
    - `registerHomeCallback(callback: IBinder?)`: attaches `IHomeTransitionCallback` in `UnifiedGestureTransitionController`.
    - `refreshRecentTasks(): List<RecentTaskItem>`: queries filtered recent tasks and pre-captures the top foreground snapshot.
    - `removeTask(taskId: Int): Boolean`
    - `clearAllTasks(): Int`
    - `getDiagnosticsReport(): String`: returns the bounded in-memory `system_server` Recent backend log (including `CaptureHook` telemetry) to the verified app caller.
  - App process (`TakeoverHomeViewModel` / `CustomRecentsViewModel`): merges app and backend diagnostics into a SAF-exported text report (`Takeover-Recent-Diagnostics-*.txt`).
  - App process (`AppActionExecutor`): dispatches `HookConfigSnapshot.ACTION_EXECUTE_ACTION` (`"custom_recents"`) to `system_server` (with `CustomRecentsActivity` compatibility forwarding to the same `TakeoverHomeActivity` Recents mode) and `500L` ms step settle duration.

### Android 17 (API 37) `TaskSnapshot` Compatibility & Invariants

- **Payload validation required**: `TaskSnapshotManager.takeTaskSnapshot` / `getTaskSnapshot` may return a non-null `TaskSnapshot` whose `getHardwareBuffer()` is `null`. `TaskSnapshotBridge` must check `SnapshotImageCodec.hasUsablePayload(candidate)` before short-circuiting so resolution sweeps (`RESOLUTION_HIGH`, `0`, `1`, `2`), `latestId` (`0L`, `-1L`), `WindowManagerService.mTaskSnapshotController` (`getSnapshot(int, int)`, `getSnapshot(int, int, int)`, `getSnapshotFromDisk(int, int, boolean, int)`), and live `RootWindowContainer.anyTaskForId` + `controller.snapshot(task)` fallbacks still run.
- **Buffer ownership & color space**: Inside `system_server` capture-time hooks (`TaskSnapshotCaptureHook` on `TaskSnapshotController`, `AbsAppSnapshotController`, and `TaskSnapshotCache`), copy `HardwareBuffer` + `ColorSpace` synchronously to `Bitmap.Config.ARGB_8888` before `WEBP_LOSSY` compression, and never call `HardwareBuffer.close()` on `system_server`'s own live buffer.
- **Incompatible APIs on Android 17**: Do not depend on `ActivityTaskManagerService.takeTaskSnapshot(int, boolean)` / `getTaskSnapshot(int, boolean)` (removed), `com.android.server.wm.SnapshotManagerService` (absent on tested Android 17 builds), `TaskSnapshotManager.registerTaskSnapshotListener` (absent on tested builds), or casting `TaskSnapshot.getSnapshot()` (`GraphicBuffer`) to `HardwareBuffer`.

## Cross-Process Sync & Isolated Paths

- Snapshot file (`HookConfigSnapshot`): `/data/system/takeover/hook_config.properties` (fallback `/data/user_de/0/com.wide.takeover/files/hook_config.properties`).
- Clipboard history (`HookClipboardHistoryStore`): `/data/system/takeover/clipboard_history.properties`.
- Broadcast actions (`HookConfigSnapshot`): prefixed with `com.wide.takeover` (`BuildConfig.APPLICATION_ID`), including `ACTION_REQUEST_HOME_SESSION` (`com.wide.takeover.ACTION_REQUEST_HOME_SESSION`).
- Background services/receivers: `com.wide.takeover.ACTION_BACKGROUND_UPDATE_CHECK`, `com.wide.takeover.ACTION_SKIP_UPDATE_VERSION`, `com.wide.takeover.ACTION_DISABLE_GAME_MODE`, `com.wide.takeover.ACTION_TURN_OFF_FLASHLIGHT`.
