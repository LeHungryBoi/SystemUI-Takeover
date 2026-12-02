# Architecture

Takeover (`com.wide.takeover`) is an LSPosed/Xposed gesture launcher built on EdgeX's multi-zone input interception engine and Jetpack Compose settings suite, paired with a full-screen Compose takeover destination (`DummyTakeoverActivity`).

## Runtime split

- **App process (`com.wide.takeover`)**:
  - `App` initializes root shell defaults via `libsu`.
  - `MainActivity` hosts `EdgeXApp` (Jetpack Compose navigation across Home, Gestures, Freezer, Keys, Pie, Custom Panel, Side Bars, Multi-Actions, Theme, Edge Lighting, Fluid Effect, Supporter Extras, and About).
  - `TakeoverBootstrap` performs a one-time, flag-guarded initialization on first launch (`has_bootstrapped_takeover`), enabling global gestures (`gestures_enabled = true`), the `bottom` edge zone (`zone_enabled_bottom = true`), and binding `bottom_swipe_up` to `dummy_takeover` before `MainActivity` syncs runtime enable flags and broadcasts the snapshot.
  - `TakeoverHomeActivity` (`MAIN`/`HOME`/`DEFAULT`, `singleTask`, `excludeFromRecents="true"`) is the sole rendered home scene. It owns the launcher workspace, Recents overlay, home-gesture destination, and the shared scene progress in one interruptible `TakeoverHomeScreen` backed by `TakeoverHomeViewModel` and `LauncherPageAllocator` (defaulting `launcher_home_page_index` to Page 2 / index `1`, user-pinnable to any page). Its app-owned multi-page wallpaper surface stays fixed at the bottom; only launcher content (icons, search, indicators, and dock) scales/dims as Recents appears above it. The Home window does not request Android's system wallpaper (`windowShowWallpaper=false`). Icon and card `Rect` bounds are reported continuously via `IRecentsSession.updateHomeLayoutBounds`.
  - `CustomRecentsActivity` and `DummyTakeoverActivity` are UI-free compatibility entry points that forward to `TakeoverHomeActivity` in Recents or Launcher mode respectively. There is no parallel Recents renderer or dummy takeover screen.
  - `TakeoverBridgeService` + `TakeoverSessionHolder` expose `ITakeoverBridge` (`attachRecentsSession`) so `system_server` attaches live `IRecentsSession` Binders and registers `IHomeTransitionCallback` (`onScrubStart`, `onScrubProgress`, `onScrubSettle`) for interactive gesture scrubbing.
  - Legacy `CustomRecentsActivity` intents are forwarded to the unified Home scene; the old standalone Recents screen is not part of the runtime path.
  - `ConfigStore` persists UI settings as string-typed `SharedPreferences`, derives zone/key runtime enable flags, writes a device-protected snapshot file (`HookConfigSnapshot`), and broadcasts incremental diffs to `system_server`.
  - `ShellExecutorService` and `KeystoreVerifierService` expose AIDL interfaces for privileged shell action execution and device keystore verification.

- **System process (`system_server` Xposed hook)**:
  - `app/src/main/assets/xposed_init` registers `com.wide.takeover.hook.MainHook` for the `android` system framework scope.
  - `MainHook` hooks `InputManagerService` (`filterInputEvent`, `interceptKeyBeforeQueueing`, `interceptKeyBeforeDispatching`, `setInputFilter`, `start`), maintains the native `InputFilter` path, installs `ModuleRes`, `ScrollHook`, `UniversalCopyManager`, `ClipboardHook`, `TaskSnapshotCaptureHook`, and `AppTransitionHook`, and forwards events to `GestureManager`.
  - `GestureManager`, `EdgeGestureDetector`, `GestureZoneGeometryCalculator`, and `KeyManager` evaluate all 16 edge zones, directional swipes, taps, sub-gestures, gesture pointer, pie triggers, and hardware keys against lockscreen/game-mode/trigger policies. For unlocked bottom-edge `swipe_up` gestures mapped to `custom_recents` or `home` (when transition overrides are enabled), `EdgeGestureDetector` enters interactive transition mode and streams pointer motion to `UnifiedGestureTransitionController`.
  - `UnifiedGestureTransitionController` drives interruptible bottom-edge transitions via `IActivityTaskManager.startRecentsActivity` (`IRecentsAnimationRunner` Binder/Proxy with 200 ms watchdog fallback), animating closing app `SurfaceControl` leashes at vsync (`Choreographer`) with finger-following scale/tilt/corner-radius (`AppTransitionPolicy.computeScrubFrame`), fast-flick settle (`decideOutcome`) into `TransitionOriginRegistry`'s first Recents card bounds (`OUTCOME_SETTLE_TO_RECENTS`), Launcher (`OUTCOME_SETTLE_TO_LAUNCHER`), or back to the foreground app (`OUTCOME_CANCEL_TO_APP`), while pushing `IHomeTransitionCallback` events to `TakeoverHomeScreen`.
  - `AppTransitionHook`, `AppTransitionPolicy`, and `TransitionOriginRegistry` intercept `TransitionController.requestStartTransition` in `system_server` for Task-level App Open/Close/Switch transitions (`TRANSIT_OPEN`, `TRANSIT_CLOSE`, `TRANSIT_TO_FRONT`, `TRANSIT_TO_BACK`), supplying a Binder-backed `IRemoteTransition` that animates `SurfaceControl` leashes at vsync with configurable Scale + Rotation + icon/card `BoundsRect` center-morphing (`anchorBounds`). `TakeoverHomeActivity` is animated when acting as `ACTIVITY_TYPE_HOME` and excluded only as a non-home overlay.
  - `GestureActionDispatcher` executes system actions, panels (`PanelOverlayManager`, `QuickSettingsPanelManager`, `DrawerManager`, `PieManager`), queued multi-action/condition flows (`ActionQueueCoordinator`), launches `DummyTakeoverActivity` for `dummy_takeover`, and delegates `custom_recents` to `RecentTasksController`.
  - `TaskSnapshotCaptureHook` intercepts `TaskSnapshotController`, `AbsAppSnapshotController`, `TaskSnapshotCache`/`SnapshotCache`, `SnapshotManagerService`, and `ITaskSnapshotListener` inside `system_server` to capture full-resolution previews right when tasks leave the foreground, encoding them via `SnapshotImageCodec` (`HardwareBuffer` + `ColorSpace` -> `ARGB_8888` -> `WEBP_LOSSY`) into `TaskSnapshotCacheStore` before Android 17's 5000 ms low-res eviction.
  - `RecentTasksController` queries `IActivityTaskManager`/`ActivityManager` tasks, filters launchers and `TakeoverHomeActivity` via `RecentTaskFilter` (preserving `MainActivity` in Recents), combines `TaskSnapshotCacheStore` capture-time entries with on-demand `TaskSnapshotBridge` queries (Android 17 `TaskSnapshotManager`/`ITaskSnapshotManager` via `getTaskSnapshotManager()`, `getInstance()`, or `task_snapshot`/`snapshot` services, legacy `IActivityTaskManager`, and `WindowManagerService.mTaskSnapshotController`/`mSnapshotController` fallbacks), pushes live `IRecentsSession` Binders over `TakeoverHomeBridgeClient` -> `TakeoverBridgeService`, and routes `custom_recents` / interactive scrub requests to `TakeoverHomeActivity` (`EXTRA_HOME_MODE`). Task restoration (`switchToTask` / `switchToTaskWithBounds`) uses `IActivityTaskManager.startActivityFromRecents` with a verified `moveTaskToFront` fallback; `launchAppWithBounds` launches/unfreezes apps via `FreezerAppLauncher` while recording origin `Rect`s in `TransitionOriginRegistry`. `RecentTasksDiagnostics` keeps a bounded in-memory backend log (including capture-hook telemetry) exposed through the checked Binder session. App-side `RecentDiagnostics` merges app and backend events into a text report written only after the user selects an export destination.
  - `HookConfigRepository` receives live config broadcasts and reads/writes `/data/system/takeover/hook_config.properties` (with device-protected storage fallback).

## Launcher-owned multi-page wallpaper

- `wallpaper-engine` is an Android library that compiles the reusable page repository, bitmap processing, editor UI, and GLES `GpuWallpaperRenderer` from the `vendor/Paged-Wallpaper` submodule (pinned to the `gorilla` branch).
- `LauncherWallpaperSurfaceView` owns the render `Surface`. Its page position is supplied by the Launcher's own `HorizontalPager`; it does not register a `WallpaperService`, call `WallpaperManager`, or rely on system wallpaper offset callbacks.
- The original `WallpaperService`, Vulkan host, `WallpaperRenderCoordinator`, `WallpaperSceneComposer`, and the old `EdgeOverScrollController` touch state machine are deliberately excluded from this library build. Only the renderer's small edge epsilon compatibility constant remains.
- Wallpaper editor/settings launch through the separate `com.example.MainActivity` entry point. EdgeX configuration continues to use its existing `MainActivity` and settings routes.

## Launcher workspace and edge reveal

See [docs/LAUNCHER_LAYOUT_DESIGN.md](docs/LAUNCHER_LAYOUT_DESIGN.md) for the concise launcher layout, backup, overreach, and fit-page motion contract.

The target launcher edit-mode, folder-grid, page-management, and drawer interaction contract is specified in [docs/LAUNCHER_LAYOUT_DESIGN.md](docs/LAUNCHER_LAYOUT_DESIGN.md). App-window animation presets are implemented as described in [docs/TRANSITION_AND_GESTURE_FEEDBACK_DESIGN.md](docs/TRANSITION_AND_GESTURE_FEEDBACK_DESIGN.md). The separate Launcher ↔ Recents and App ↔ Recents motion paths, plus gesture feedback and edge long-swipe, remain target contracts.

- The Home activity owns one stable full-screen scene. Its app-owned wallpaper surface is the fixed bottom layer; the Android system wallpaper is not requested. Workspace controls and icons are a separate foreground content layer and are the only launcher elements scaled/dimmed during the transition to Recents.
- The workspace has three pages by default, all empty unless a package is explicitly pinned. Installed apps remain in the app drawer; long-pressing and dragging an app upward pins it to the current workspace page. No default app dock is auto-populated.
- The Launcher's pager owns edge gestures. At the first or last page, only the pager's unconsumed horizontal delta becomes an edge-pull fraction. Reversing direction consumes that pull back to zero before the pager can scroll the other way. No wallpaper-service touch callbacks, pointer-ID arbitration, velocity threshold, or content slicing are involved.
- Visible launcher icon bounds are refreshed per page/drawer state and cleared when those anchors are no longer visible, so a stale off-screen icon cannot be selected as a transition target.

## App-window transitions

- `AppTransitionPolicy` owns four selectable presets: **Default**, **Windows Phone**, **iPhone**, and **Classic**. Default is used when no preference is saved. The legacy `seamless_morph` preference resolves to Default.
- **Default** opens from the live visible launcher icon bounds into the full app leash bounds. `TransitionPreviewSurface` creates short-lived child buffer surfaces under the app leash: the actual app icon is visible at the start, a cached `TaskSnapshotCacheStore` image is blended over the expanding surface when one is available, and the live app leash takes over at the end. The icon and snapshot are overlays, not a replacement for the live app window.
- Closing reverses toward the currently visible icon bounds. If no valid visible icon exists, Default uses the in-screen curved **Home Portal** destination; it never targets an off-screen or stale icon and does not fade the app away.
- **Windows Phone** uses a curved tile-like trajectory and a restrained tilt. **iPhone** uses a spring/overshoot zoom. **Classic** retains the original scale-and-rotation behavior and exposes the rotation-angle setting.
- Preview surfaces are rendered at a bounded buffer resolution, inherit the app leash transform, and are removed on completion, cancellation, replacement, or failure. Snapshot data is read from the existing bounded in-memory task snapshot cache.

## Grid Recents entrance

- On first entry, only the first six grid cards animate from a slightly reduced scale and a lower offset into their final tile positions.
- The initial cards are staggered by 42 ms with a 190–250 ms overlapping settle. A saveable per-task gate consumes the entrance once, so cards composed later during lazy scrolling or recycled back into the viewport appear immediately.
- Lazy grid scrolling does not apply item-placement entrance animations. App icon and label sit above the snapshot thumbnail; the thumbnail surface uses a directional gradient border and a drop shadow.
- Switching between Grid and Deck uses a vertical slide with a restrained scale change rather than a fade.

## Android 17 `TaskSnapshot` invariants

- **Validate snapshot payloads before returning**: `TaskSnapshotManager.takeTaskSnapshot(...)` and `getTaskSnapshot(...)` can return non-null `android.window.TaskSnapshot` instances whose `getHardwareBuffer()` is `null`. `TaskSnapshotBridge` must validate every candidate via `SnapshotImageCodec.hasUsablePayload` so empty stubs fall through to other resolution parameters, `WindowManagerService.mTaskSnapshotController` (`getSnapshot(int, int, int)`, `getSnapshot(int, int)`, `getSnapshotFromDisk(int, int, boolean, int)`), and live `RootWindowContainer.anyTaskForId` + `controller.snapshot(task)` capture.
- **Do not rely on removed/absent APIs on Android 17 (SDK 37)**: `IActivityTaskManager`/`ActivityTaskManagerService` `takeTaskSnapshot(int, boolean)` and `getTaskSnapshot(int, boolean)`, `com.android.server.wm.SnapshotManagerService`, and `TaskSnapshotManager.registerTaskSnapshotListener` do not exist on tested Android 17 builds. `TaskSnapshot.getSnapshot()` returns `GraphicBuffer`, not `HardwareBuffer`.
- **Never close live `system_server` `HardwareBuffer` instances**: Capture-time hooks (`TaskSnapshotCaptureHook`) must copy `HardwareBuffer` + `ColorSpace` synchronously to `Bitmap.Config.ARGB_8888` via `SnapshotImageCodec` and compress to `WEBP_LOSSY` bytes without calling `HardwareBuffer.close()` on `system_server`'s live snapshot buffer before `SnapshotPersistQueue` persists it.

## Build and runtime requirements

- Package & `applicationId`: `com.wide.takeover`
- Android 15+ (`minSdk = 35`), `compileSdk = 36`, `targetSdk = 36`
- Versioning: `versionName = "1.0.<patch>"` (`0` locally; injected via `-PappVersionPatch="${{ github.run_number }}"` in CI)
- Debug signing uses repo-root `debug.keystore` (`storePassword`/`keyPassword` `android`, alias `androiddebugkey`). The file is gitignored. `:app:ensureDebugKeystore` creates it with `keytool` when missing, matching `.github/workflows/android.yml`. A key created on this machine is not the CI cache key, so an APK signed here will not update over a CI-signed install.
- Xposed API 82+ (`compileOnly("de.robv.android.xposed:api:82")`), enabled for System Framework (`android`) scope in LSPosed
- Isolated system data directory: `/data/system/takeover/`
