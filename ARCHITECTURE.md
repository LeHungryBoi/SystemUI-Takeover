# Architecture

Takeover (`com.wide.takeover`) is an LSPosed/Xposed gesture launcher built on EdgeX's multi-zone input interception engine and Jetpack Compose settings suite, paired with a full-screen Compose takeover destination (`DummyTakeoverActivity`).

## Runtime split

- **App process (`com.wide.takeover`)**:
  - `App` initializes root shell defaults via `libsu`.
  - `MainActivity` hosts `EdgeXApp` (Jetpack Compose navigation across Home, Gestures, Freezer, Keys, Pie, Custom Panel, Side Bars, Multi-Actions, Theme, Edge Lighting, Fluid Effect, Supporter Extras, and About).
  - `TakeoverBootstrap` performs a one-time, flag-guarded initialization on first launch (`has_bootstrapped_takeover`), enabling global gestures (`gestures_enabled = true`), the `bottom` edge zone (`zone_enabled_bottom = true`), and binding `bottom_swipe_up` to `dummy_takeover` before `MainActivity` syncs runtime enable flags and broadcasts the snapshot.
  - `DummyTakeoverActivity` (`singleTask`, `excludeFromRecents="true"`, `exported="true"`) renders an edge-to-edge full-screen crimson Jetpack Compose screen with Back/Dismiss handling and a direct shortcut into `MainActivity`.
  - `CustomRecentsActivity` (`singleTask`, `excludeFromRecents="true"`, `exported="true"`, translucent theme) hosts `CustomRecentsScreen` and `CustomRecentsViewModel`, presenting live `TaskSnapshot` cards in a 3D perspective deck or 2-column grid with a synchronized bottom quick-switch icon dock, swipe-up-to-close gestures, and Clear All support over `IRecentsSession` AIDL IPC (preferring `ARGB_8888` WebP thumbnail bytes with `HardwareBuffer` fallback).
  - `ConfigStore` persists UI settings as string-typed `SharedPreferences`, derives zone/key runtime enable flags, writes a device-protected snapshot file (`HookConfigSnapshot`), and broadcasts incremental diffs to `system_server`.
  - `ShellExecutorService` and `KeystoreVerifierService` expose AIDL interfaces for privileged shell action execution and device keystore verification.

- **System process (`system_server` Xposed hook)**:
  - `app/src/main/assets/xposed_init` registers `com.wide.takeover.hook.MainHook` for the `android` system framework scope.
  - `MainHook` hooks `InputManagerService` (`filterInputEvent`, `interceptKeyBeforeQueueing`, `interceptKeyBeforeDispatching`, `setInputFilter`, `start`), maintains the native `InputFilter` path, installs `ModuleRes`, `ScrollHook`, `UniversalCopyManager`, `ClipboardHook`, `TaskSnapshotCaptureHook`, and `AppTransitionHook`, and forwards events to `GestureManager`.
  - `GestureManager`, `EdgeGestureDetector`, `GestureZoneGeometryCalculator`, and `KeyManager` evaluate all 16 edge zones, directional swipes, taps, sub-gestures, gesture pointer, pie triggers, and hardware keys against lockscreen/game-mode/trigger policies.
  - `AppTransitionHook` and `AppTransitionPolicy` intercept `TransitionController.requestStartTransition` in `system_server` for Task-level App Open/Close/Switch transitions (`TRANSIT_OPEN`, `TRANSIT_CLOSE`, `TRANSIT_TO_FRONT`, `TRANSIT_TO_BACK`), supplying a Binder-backed `IRemoteTransition` that animates `SurfaceControl` leashes at vsync (`Choreographer`) with configurable Scale + Rotation transforms.
  - `GestureActionDispatcher` executes system actions, panels (`PanelOverlayManager`, `QuickSettingsPanelManager`, `DrawerManager`, `PieManager`), queued multi-action/condition flows (`ActionQueueCoordinator`), launches `DummyTakeoverActivity` for `dummy_takeover`, and delegates `custom_recents` to `RecentTasksController`.
  - `TaskSnapshotCaptureHook` intercepts `TaskSnapshotController`, `AbsAppSnapshotController`, `TaskSnapshotCache`/`SnapshotCache`, `SnapshotManagerService`, and `ITaskSnapshotListener` inside `system_server` to capture full-resolution previews right when tasks leave the foreground, encoding them via `SnapshotImageCodec` (`HardwareBuffer` + `ColorSpace` -> `ARGB_8888` -> `WEBP_LOSSY`) into `TaskSnapshotCacheStore` before Android 17's 5000 ms low-res eviction.
  - `RecentTasksController` queries `IActivityTaskManager`/`ActivityManager` tasks, filters launchers/self-switchers via `RecentTaskFilter`, combines `TaskSnapshotCacheStore` capture-time entries with on-demand `TaskSnapshotBridge` queries (Android 17 `TaskSnapshotManager`/`ITaskSnapshotManager` via `getTaskSnapshotManager()`, `getInstance()`, or `task_snapshot`/`snapshot` services, legacy `IActivityTaskManager`, and `WindowManagerService.mTaskSnapshotController`/`mSnapshotController` fallbacks), and serves encoded bytes (`getTaskSnapshotBytes`) and fallback buffers (`getTaskSnapshotBuffer`) through a package/UID-verified `IRecentsSession` Binder. Task restoration uses `IActivityTaskManager.startActivityFromRecents` with a verified `moveTaskToFront` fallback; task dismissal and Clear All use `removeTask`. `RecentTasksDiagnostics` keeps a bounded in-memory backend log (including capture-hook telemetry) and exposes it only through the checked Binder session. App-side `RecentDiagnostics` merges app and backend events into a text report written only after the user selects an export destination.
  - `HookConfigRepository` receives live config broadcasts and reads/writes `/data/system/takeover/hook_config.properties` (with device-protected storage fallback).

## Android 17 `TaskSnapshot` invariants

- **Validate snapshot payloads before returning**: `TaskSnapshotManager.takeTaskSnapshot(...)` and `getTaskSnapshot(...)` can return non-null `android.window.TaskSnapshot` instances whose `getHardwareBuffer()` is `null`. `TaskSnapshotBridge` must validate every candidate via `SnapshotImageCodec.hasUsablePayload` so empty stubs fall through to other resolution parameters, `WindowManagerService.mTaskSnapshotController` (`getSnapshot(int, int, int)`, `getSnapshot(int, int)`, `getSnapshotFromDisk(int, int, boolean, int)`), and live `RootWindowContainer.anyTaskForId` + `controller.snapshot(task)` capture.
- **Do not rely on removed/absent APIs on Android 17 (SDK 37)**: `IActivityTaskManager`/`ActivityTaskManagerService` `takeTaskSnapshot(int, boolean)` and `getTaskSnapshot(int, boolean)`, `com.android.server.wm.SnapshotManagerService`, and `TaskSnapshotManager.registerTaskSnapshotListener` do not exist on tested Android 17 builds. `TaskSnapshot.getSnapshot()` returns `GraphicBuffer`, not `HardwareBuffer`.
- **Never close live `system_server` `HardwareBuffer` instances**: Capture-time hooks (`TaskSnapshotCaptureHook`) must copy `HardwareBuffer` + `ColorSpace` synchronously to `Bitmap.Config.ARGB_8888` via `SnapshotImageCodec` and compress to `WEBP_LOSSY` bytes without calling `HardwareBuffer.close()` on `system_server`'s live snapshot buffer before `SnapshotPersistQueue` persists it.

## Build and runtime requirements

- Package & `applicationId`: `com.wide.takeover`
- Android 15+ (`minSdk = 35`), `compileSdk = 36`, `targetSdk = 36`
- Versioning: `versionName = "1.0.<patch>"` (`0` locally; injected via `-PappVersionPatch="${{ github.run_number }}"` in CI)
- Xposed API 82+ (`compileOnly("de.robv.android.xposed:api:82")`), enabled for System Framework (`android`) scope in LSPosed
- Isolated system data directory: `/data/system/takeover/`
