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
  - Hook process (`RecentTasksController` + `TaskSnapshotBridge`): queries `IActivityTaskManager`/`ActivityManager` recent tasks, filters out home launchers and Takeover switcher activities via `RecentTaskFilter`, pre-captures the current task's real-content `TaskSnapshot` `HardwareBuffer` via Android 17 `ITaskSnapshotManager` (`getTaskSnapshotManager()`/`task_snapshot` service), legacy `IActivityTaskManager`, or `WindowManagerService.mTaskSnapshotController` fallbacks, and launches `com.wide.takeover.ui.CustomRecentsActivity` with `ArrayList<RecentTaskItem>` (`extra_recent_tasks`) and an `IRecentsSession` Binder (`extra_recents_session_bundle`). Snapshot access stays in `system_server` and returns the `HardwareBuffer` over the UID/package-verified Binder.
  - `IRecentsSession` AIDL contract (UID-verified to `com.wide.takeover`):
    - `getTaskSnapshotBuffer(taskId: Int): HardwareBuffer?`
    - `switchToTask(taskId: Int): Boolean`: restores the actual task through `IActivityTaskManager.startActivityFromRecents(taskId, Bundle())`; non-negative ActivityManager start results are treated as success. If that method is unavailable or fails, `moveTaskToFront` is used only as a fallback and success is verified against the top running task.
    - `removeTask(taskId: Int): Boolean`
    - `clearAllTasks(): Int`
    - `getDiagnosticsReport(): String`: returns the bounded in-memory `system_server` Recent backend log to the verified app caller.
  - App process (`CustomRecentsViewModel`): collects Binder, Snapshot, HardwareBuffer, Bitmap, and task-switch events. The Recent UI export action merges this with the backend report and writes a text file through Android's Storage Access Framework only after the user chooses a destination.
  - App process (`AppActionExecutor`): dispatches `HookConfigSnapshot.ACTION_EXECUTE_ACTION` (`"custom_recents"`) to `system_server` (with direct `CustomRecentsActivity` launch fallback) and `500L` ms step settle duration.

## Cross-Process Sync & Isolated Paths

- Snapshot file (`HookConfigSnapshot`): `/data/system/takeover/hook_config.properties` (fallback `/data/user_de/0/com.wide.takeover/files/hook_config.properties`).
- Clipboard history (`HookClipboardHistoryStore`): `/data/system/takeover/clipboard_history.properties`.
- Broadcast actions (`HookConfigSnapshot`): prefixed with `com.wide.takeover` (`BuildConfig.APPLICATION_ID`).
- Background services/receivers: `com.wide.takeover.ACTION_BACKGROUND_UPDATE_CHECK`, `com.wide.takeover.ACTION_SKIP_UPDATE_VERSION`, `com.wide.takeover.ACTION_DISABLE_GAME_MODE`, `com.wide.takeover.ACTION_TURN_OFF_FLASHLIGHT`.
