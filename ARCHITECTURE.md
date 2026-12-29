# Architecture

Takeover (`com.wide.takeover`) is an LSPosed/Xposed gesture launcher built on EdgeX's multi-zone input interception engine and Jetpack Compose settings suite, paired with a full-screen Compose takeover destination (`DummyTakeoverActivity`).

## Runtime split

- **App process (`com.wide.takeover`)**:
  - `App` initializes root shell defaults via `libsu`.
  - `MainActivity` hosts `EdgeXApp` (Jetpack Compose navigation across Home, Gestures, Freezer, Keys, Pie, Custom Panel, Side Bars, Multi-Actions, Theme, Edge Lighting, Fluid Effect, Supporter Extras, and About).
  - `TakeoverBootstrap` performs a one-time, flag-guarded initialization on first launch (`has_bootstrapped_takeover`), enabling global gestures (`gestures_enabled = true`), the `bottom` edge zone (`zone_enabled_bottom = true`), and binding `bottom_swipe_up` to `dummy_takeover` before `MainActivity` syncs runtime enable flags and broadcasts the snapshot.
  - `TakeoverHomeActivity` (`MAIN`/`HOME`/`DEFAULT`, `singleTask`, `excludeFromRecents="true"`) is the sole rendered home scene. It reuses its existing instance via `onNewIntent` (no `CLEAR_TOP`, no `clearTaskOnLaunch`) and emits `HomeSceneSignal(mode, route, targetTaskId, seq)`. Its app-owned wallpaper surface stays fixed at the bottom; workspace content scales `1 → 0.94` (alpha 1) while the Recents scrim (`0.72 * smoothRamp(p)`) and pure-progress cards render above it. `TakeoverHomeScreen` drives `sceneProgress` with a linear `tween` of `app_transition_duration_ms` and `RecentsMotion` pure curves for Launcher↔Recents; `App`↔Card live morphs run in `system_server` while Compose keeps an untransformed full-size card grid underneath. Icon bounds go through `IRecentsSession.updateHomeLayoutBounds`; per-card preview `Rect`s go through `updateRecentsCardBounds` and mode sync through `reportHomeMode`.
  - `CustomRecentsActivity` and `DummyTakeoverActivity` are UI-free compatibility entry points that forward to `TakeoverHomeActivity` in Recents or Launcher mode respectively. There is no parallel Recents renderer or dummy takeover screen.
  - `TakeoverBridgeService` + `TakeoverSessionHolder` expose `oneway` `ITakeoverBridge` (`attachRecentsSession`) so `system_server` attaches live `IRecentsSession` Binders and registers `IHomeTransitionCallback` without synchronous cross-process Binder restrictions on non-Binder threads.
  - Legacy `CustomRecentsActivity` intents are forwarded to the unified Home scene; the old standalone Recents screen is not part of the runtime path.
  - `ConfigStore` persists UI settings as string-typed `SharedPreferences`, derives zone/key runtime enable flags, writes a device-protected snapshot file (`HookConfigSnapshot`), and broadcasts incremental diffs to `system_server`.
  - `ShellExecutorService` and `KeystoreVerifierService` expose AIDL interfaces for privileged shell action execution and device keystore verification.

- **System process (`system_server` Xposed hook)**:
  - `app/src/main/assets/xposed_init` registers `com.wide.takeover.hook.MainHook` for the `android` system framework scope.
  - `MainHook` hooks `InputManagerService` (`filterInputEvent`, `interceptKeyBeforeQueueing`, `interceptKeyBeforeDispatching`, `setInputFilter`, `start`), maintains the native `InputFilter` path, installs `ModuleRes`, `ScrollHook`, `UniversalCopyManager`, `ClipboardHook`, `TaskSnapshotCaptureHook`, and `AppTransitionHook`, and forwards events to `GestureManager`.
  - `GestureManager`, `EdgeGestureDetector`, `GestureZoneGeometryCalculator`, and `KeyManager` evaluate all 16 edge zones, directional swipes, taps, sub-gestures, gesture pointer, pie triggers, and hardware keys against lockscreen/game-mode/trigger policies. Bottom-edge `swipe_up` mapped to `home` or `custom_recents` is **excluded from interactive tilt scrub** so normal action dispatch on release/crossing runs the approved Default close shell / App→Recents morph.
  - `UnifiedGestureTransitionController` remains as the legacy finger-following scrub runner (`startRecentsActivity` + `IHomeTransitionCallback` scrub events); `TakeoverHomeScreen` still collects its `scrubEvents` for compatibility, but default bottom `home`/`custom_recents` paths do not enter it.
  - `AppTransitionHook` intercepts `TransitionController.requestStartTransition` in `system_server` for Task-level transitions, injecting a fresh per-request `IRemoteTransition` whose closure holds an immutable `RemoteRouteHint` captured at request time (`appToRecents` or `pendingOrigin`) so slow WM handoffs never lose origin bounds. `startScaleRotateAnimation` selects: `AppCardTransitionEngine(toCard=true)` for `APP_TO_RECENTS`, `AppCardTransitionEngine(toCard=false)` for `RECENTS_TO_APP` (`OriginKind.RECENTS_CARD`), or Default `AppShellTransitionEngine` open/close. Leash cleanup is atomic before finish and `IRemoteTransitionFinishedCallback` is invoked via manual one-way `Parcel` (`IBinder.FLAG_ONEWAY`).
  - `GestureActionDispatcher` executes system actions, panels, queued multi-action/condition flows, `dummy_takeover` (`DummyTakeoverActivity`), and routes `home` / `back` / `custom_recents` through `RecentTasksController` when on Takeover Home/Recents or transitions enabled (`returnToLauncher`, `openUnifiedHome`, or Default `GLOBAL_ACTION_*` fallback).
  - `TaskSnapshotCaptureHook` intercepts `TaskSnapshotController`, `AbsAppSnapshotController`, `TaskSnapshotCache`/`SnapshotCache`, `SnapshotManagerService`, and `ITaskSnapshotListener` inside `system_server` to capture full-resolution previews right when tasks leave the foreground, encoding them via `SnapshotImageCodec` (`HardwareBuffer` + `ColorSpace` -> `ARGB_8888` -> `WEBP_LOSSY`) into `TaskSnapshotCacheStore` before Android 17's 5000 ms low-res eviction.
  - `RecentTasksController` queries `IActivityTaskManager`/`ActivityManager` tasks and filters via `RecentTaskFilter` by HOME **activity class names** (so packages like `com.android.settings` that also declare `.FallbackHome` keep their normal tasks in Recents; `MainActivity` is also preserved). During Recents from an app, the App→Recents target task (`TransitionOriginRegistry.getAppToRecentsTaskId()`) or foreground standard task is pinned at index 0 so its card preview is always composed. `openUnifiedHome` starts `TakeoverHomeActivity` immediately (fast main-thread path without task query or snapshot pre-capture) and pushes session Binder afterwards; tasks and thumbnails stream asynchronously over Binder. Task restoration uses `startActivityFromRecents` with `moveTaskToFront` fallback; `switchToTaskWithBounds` tags `OriginKind.RECENTS_CARD` for card-to-app morph. `RecentTasksDiagnostics` keeps a bounded in-memory backend log exposed through the checked Binder session.
  - `HookConfigRepository` receives live config broadcasts and reads/writes `/data/system/takeover/hook_config.properties` (with device-protected storage fallback).

## Launcher-owned multi-page wallpaper

- `wallpaper-engine` is an Android library that compiles the reusable page repository, bitmap processing, editor UI, and GLES `GpuWallpaperRenderer` from the `vendor/Paged-Wallpaper` submodule (pinned to the `gorilla` branch).
- `LauncherWallpaperSurfaceView` owns the render `Surface`. Its page position is supplied by the Launcher's own `HorizontalPager`; it does not register a `WallpaperService`, call `WallpaperManager`, or rely on system wallpaper offset callbacks.
- The original `WallpaperService`, Vulkan host, `WallpaperRenderCoordinator`, `WallpaperSceneComposer`, and the old `EdgeOverScrollController` touch state machine are deliberately excluded from this library build. Only the renderer's small edge epsilon compatibility constant remains.
- Wallpaper editor/settings launch through the separate `com.example.MainActivity` entry point. EdgeX configuration continues to use its existing `MainActivity` and settings routes.

## Launcher workspace and edge reveal

See [docs/LAUNCHER_LAYOUT_DESIGN.md](docs/LAUNCHER_LAYOUT_DESIGN.md) for the concise launcher layout, backup, overreach, and fit-page motion contract.

The target launcher edit-mode, folder-grid, page-management, and drawer interaction contract is specified in [docs/LAUNCHER_LAYOUT_DESIGN.md](docs/LAUNCHER_LAYOUT_DESIGN.md). App-window and Recents route animations are implemented as described in [docs/TRANSITION_AND_GESTURE_FEEDBACK_DESIGN.md](docs/TRANSITION_AND_GESTURE_FEEDBACK_DESIGN.md); gesture ink feedback and edge/two-stage long-swipe are implemented and verified on API 36 emulator.

- The Home activity owns one stable full-screen scene. Its app-owned wallpaper surface is the fixed bottom layer; the Android system wallpaper is not requested. Workspace controls and icons are a separate foreground content layer and are the only launcher elements scaled/dimmed during the transition to Recents.
- The workspace has three pages by default, all empty unless a package is explicitly pinned. Installed apps remain in the app drawer; long-pressing and dragging an app upward pins it to the current workspace page. No default app dock is auto-populated.
- The Launcher's pager owns edge gestures. At the first or last page, only the pager's unconsumed horizontal delta becomes an edge-pull fraction. Reversing direction consumes that pull back to zero before the pager can scroll the other way. No wallpaper-service touch callbacks, pointer-ID arbitration, velocity threshold, or content slicing are involved.
- Visible launcher icon bounds are refreshed per page/drawer state and cleared when those anchors are no longer visible, so a stale off-screen icon cannot be selected as a transition target.

## 手势墨迹与底部二段 / 边缘长滑

- `gesture/InkGestureLogic.kt`：纯 Kotlin 状态机与矢量折线几何（零 Android 依赖，JVM 单测覆盖）。底部第一段位移 < `recents_arrow_trigger_height_percent`（默认 20% 屏高，范围 10–45）松手回 Home（`isForegroundRecents` 时也回 Home）；达到阈值进入第二段（绿色叠翼箭头），松手派发 `custom_recents`。侧边阈值 `long_swipe_back_threshold_percent`（默认 80% 屏宽，范围 20–100）：未达阈值松手派发 `back`；达到后按 `long_swipe_back_action` 执行 `kill`（`ATM.removeTask` + `forceStopPackage`）或 `background`（`moveTaskToBack`）。
- `hook/InkGestureController.kt`：在 `GestureManager.handleMotionEvent` 中先于 `gestureDetector` 拦截（仍受 `isGesturesEnabled`、游戏模式、锁屏开关约束），仅在 `bottom_swipe_up` 为 `home`/`custom_recents`/`dummy_takeover`/`back`/`none` 时接管底部；侧边若显式绑定非 `back`/`none` 动作则让位给原逻辑。侧边轻点/未过 slop/竖向滚动通过 `NativeTouchHandoff` 转发给底层应用。
- `hook/InkOverlayController.kt`：在 system_server 主线程用 `WindowManager.LayoutParams.TYPE_SYSTEM_ERROR`（`FLAG_NOT_TOUCHABLE`、不拟合系统栏 inset）挂全屏纯矢量 View，绘制青色箭杆/箭头、二段绿色双 chevron、侧边内指 Back 箭头（左 `>` 右 `<`）、kill 红色 X 火花与 background 双 chevron。HOME 收墨 175ms 后执行；RECENTS 先放大 140ms，再随 `custom_recents` 过渡把箭头飞向目标卡图标并缩至 0.32 淡出。（注：`type=2027` 会被 SurfaceFlinger 在非放大状态下从合成中剔除，不可用作墨迹窗。）

## 设置界面（`ui/settings`）与 Web 原型（`/demo/`）

- `MainActivity` 不再加载 EdgeX 设置主页（旧 `EdgeXApp.kt`、`HomeScreen.kt` 及仅被其引用的 `FreezerScreen` / `EdgeLightingScreen` / `FluidEffectScreen` 已删除），改为渲染自有 Material 3 深色设置界面 `TakeoverSettingsApp`（`app/src/main/java/com/wide/takeover/ui/settings/`）。
  - `SettingsModel.kt` 是 Android 端 schema（key、默认值、分组、范围、可见条件、`backendImplemented`），所有写入走 `putConfig` → `SharedPreferences("config")` 的 String 存储并自动同步 `hook_config.properties`。
  - `TakeoverTheme.kt` / `SettingsWidgets.kt` / `TakeoverSettingsApp.kt` 分离主题令牌、开关/滑块/分段控件卡片与五个标签页（概览 / 应用过渡 / 手势与长滑 / 最近任务 / 模块）。仍为 `backendImplemented = false` 的契约项会明确显示「契约预览·待接入后端」徽标，不伪装成已生效的后端功能（二段上滑、箭头墨迹、边缘长滑 5 项已置为 `true`）。
  - 原有 XML 触控区配置页（`GesturesActivity`）、冻结箱、按键映射、布局备份、网格最近任务仍可从「概览」页链接进入；网格最近任务界面本身外观保持原样（仅其宿主仍内部引用 `EdgeXTheme` 以维持编译和现有配色）。
- `/demo/` 是无构建依赖的纯 HTML/CSS/JS 交互原型（普通 `<script>` 标签 + `window.TakeoverDemo` 命名空间，支持直接双击 `index.html` 离线运行，也可 `node demo/serve.js` 本地起服务）；宽屏采用无顶栏三栏单屏布局（左控制、中自适应缩放手机、右紧凑设置，整页 100dvh 不滚动）：
  - `js/config-schema.js` 为 Web 端唯一配置契约源，`js/morph-math.js` 逐行对应 `AppShellMorph.kt`；设置面板由 schema 自动渲染并导出配置契约 JSON / Android 字符串键值。`app_transition_duration_ms` 范围 120–8000 ms（默认 380 ms），Android `SettingsModel` 与 `AppTransitionPolicy` clamp（`120L..8000L`）同步放开。
  - 模拟手机桌面为 3 页横滑翻页工作区（默认停在索引 1，支持空白横滑与页码点切换，Dock 常驻）。动画拆分为纯时间线 `timelines.js`（`prepare/frame(p)/commit`，`frame(p)` 纯渲染可任意 seek）、编排引擎 `anim-engine.js`（实时播放与 `seekScenario/playScenario` 共用 `frame(p)`）与纯矢量墨迹绘制 `ink-feedback.js`（边缘 Back 箭头指向滑动方向内指），场景与 DOM/布局量取在 `phone-scene.js`。
  - 手机下方有「逐帧审视」进度条面板（`scrub-panel.js`）：场景下拉 + 0.1% 进度滑块 + `±1%` 步进 + 播放/暂停，并暴露 `window.TD.demoCtl`（`list/seek/play/pause/toggle/step/state`）供外部脚本或 Agent 直接跳到任意动画百分比，无需模拟手势拖拽。
  - Demo 已完整实现无 Pop-in 契约（硬规则见根目录 `design.md`）：图标首末帧像素级重合（隐藏源图标同帧交接、62% 前景、无额外壳投影、顺序交叉淡化避免 logo 叠文字）、Launcher/App ↔ Recents 四方向空间连续动画（点卡片原地展开，绝不闪回桌面）、Recents 内底部短滑/二段绿箭长滑/侧滑 Back 均动画回桌面、App 内侧滑普通 Back 回上一应用；图标不在当前页时支持“当前页收拢末段溶解（默认）”或“滑到图标页精确收拢”两种策略。提供 `0.3× 慢动作` 预览开关与离屏关闭一键演示按钮。
  - 配置键映射、`implemented` vs `contract` 状态和交互编排契约记录在 `docs/UI_AND_GESTURE_CONTRACT.md` 与根目录 `design.md`。

## App-window transitions（App 打开与关闭过渡）

- `AppTransitionHook` 仍 Hook `TransitionController.requestStartTransition` 并注入 `IRemoteTransition`。当前设置只开放 **Default** 外层壳过渡：`AppTransitionPolicy.resolveStyle` 将任何历史 `classic` / `windows_phone` / `iphone` / `seamless_morph` 配置统一解析为 `DEFAULT`，Classic 旋转角设置项同步从设置模型移除（旧计算函数暂留作内部测试参考，不再由配置触发）。
- **Default 使用外层图标壳分层引擎**：纯几何/交叉淡化时间线在 `AppShellMorph.kt`（纯 Kotlin、JVM 单测覆盖），SurfaceControl 层级与放置/复原在 `AppShellTransitionEngine.kt`，图标无预裁剪分层由 `TransitionPreviewSurface.fromShellAppIcon` 生成。
  - **外层壳**：`shellContainer` 挂在 app leash 原父容器（经 `WindowContainer.fromBinder(...)` 反射取得，失败回退旧路径）下，自身矩阵恒为单位矩阵（不缩放），只改 `setPosition`、隐藏四参 `setCrop`（`nativeSetCrop` 本地裁剪，可传播给子层）和 `setCornerRadius`。圆角半径从 `icon宽/2`（圆形）过渡到 `WindowInsets.getRoundedCorner` 读取的真实屏幕圆角（读不到时回退 `10%` 屏宽）。
  - **固定图层栈（下到上）**：`iconBg`（填满外框，作为不透明铺底）→ `snapshot`（来自 `TaskSnapshotCacheStore`）→ 真实 App 窗口 `leash`（reparent 进壳内）→ `iconFg`（logo 层，不预裁圆形 Path，由外壳统一裁剪）。
  - **内外不同速率**：外壳进度用 `smoothstep(u)`；内层从全屏尺寸的 **66%** 起步，用略滞后的 `smoothstep` 曲线涨到 `100%`，且缩放始终等比（无拉伸）。内层前中期大于外壳、被外壳圆角边界裁切揭示，再缓慢追平外框。
  - **交叉淡化顺序（不叠画）**：打开 = logo 在 `t ∈ [0.12, 0.30]` 先淡出干净 → snapshot 在 `[0.30, 0.48]` 淡入（无快照则 live 直接 `[0.30, 0.72]` 淡入）→ 真实 App 在 `[0.56, 0.88]` 淡入接管。关闭已同步 Demo 慢内缩：外框按 `smoothRamp(1 - t)` 收缩，内层 App 图像以 `closeInnerEndScale`（`app_close_inner_scale` 配置键，默认 `0.85`）慢速 zoom 并居中于外框，live 保持不透明到 `0.54` 再在 `[0.54, 0.82]` 淡出、`iconBg` 铺底、logo `[0.82, 1.0]` 淡入；无真实锚点时占位层在 `[0.80, 1.0]` 溶解。
  - **锚点与收尾**：优先用 `TransitionOriginRegistry` 的真实可见图标 bounds；拿不到（如第三方桌面不上报）时用屏幕内 dock 位置的兜底正方形锚点 `fallbackIconAnchor`，且关闭时 `dissolveAtEnd = true` 让占位图标在末段平滑溶解，不画假图标后突然跳没；有真实图标 bounds 时落点精确叠在真图标上。结束时先在单个事务里把 `primary.leash` reparent 回原父容器、重置矩阵/位置/crop/radius/alpha 并隐藏外壳，释放预览表面后再调用 `finishCallback`（WM 预构建的 `mFinishTransaction` 随后重置 `windowCrop`/layer 并脱离 root leash）。取消与看门狗超时复用同一幂等清理路径。
- 预览 Surface 使用有界 buffer 尺寸并在结束/取消/替换/失败时全部释放；外壳路径不请求系统壁纸，每帧保持传入的 wallpaper leash 可见。

## Recents 2×3 Grid and Four Routes

- `GRID` is fixed to `GridCells.Fixed(2)` (2 columns left→right, 3 rows up→down). `BoxWithConstraints` height is divided evenly into 3 item heights via `RecentsGridSpec.cellHeightPx` (compact 44dp-ish HUD, `6dp` vertical grid padding, `8dp` row gap, `10dp` column gap, `28dp` card header, `16dp` card corner), so 6 cards fit completely in one viewport (more tasks remain scrollable). Bottom hint text is omitted to keep row 3 clear above the dock.
- Each card has a 28.dp header Row (icon 18.dp, label, close button) above the preview `Surface` (`14.dp` rounded corners, directional border, shadow, `ContentScale.Crop` + `Alignment.TopCenter` thumbnail). Preview `onGloballyPositioned` reports exact bounds per `taskId` via `reportRecentsCardPreviewBounds` → `updateRecentsCardBounds` and `onGloballyPositioned` for Card→App `sourceBounds`.
- Card entrance/exit is pure `RecentsMotion` `CardVisual(alpha, scale, translationYDp, headerAlpha)` computed from session `sceneProgress` and route, applied to header and preview separately (target card preview alpha stays 1 under the live shell during App↔Card morphs). There is no per-item `rememberSaveable` entrance gate, so scrolling never replays entrances.
- `AppCardTransitionEngine` (new module `hook/AppCardTransitionEngine.kt`) morphs the original app leash in place (no reparent) with uniform scale `max(w/fullW, h/fullH)` + local crop `0..w/s, 0..h/s` + corner radius, tracking the live target preview rect for App→Recents. Pure JVM tests cover `AppShellMorph` close slow zoom/cover invariants, `AppTransitionPolicy.resolveCloseInnerScale`, and `RecentsMotion`/`RecentsGridSpec` geometry and card curves.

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
- `reference/EdgeX` is a shallow Git submodule (`fcmfcm1999/EdgeX`, tag `v2.1.4` commit `770d3f2`, `shallow = true`, pinned gitlink, no branch auto-tracking). It is used only as an input-interception/API coding reference and is not part of the root Gradle build; its UI is not reused.
- Isolated system data directory: `/data/system/takeover/`
