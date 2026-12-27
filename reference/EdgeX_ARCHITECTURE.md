# EdgeX Architecture Reference

> Purpose: this file is a navigation index for understanding how the EdgeX reference implementation is built. Use it when tracing an existing EdgeX feature or looking for the original implementation pattern before changing the Takeover application.

## 1. Scope and repository layout

The EdgeX source indexed here is the shallow Git submodule at `reference/EdgeX/` (URL `https://github.com/fcmfcm1999/EdgeX.git`), pinned to release tag `v2.1.4` (commit `770d3f26e2a4154eba811528775a30e48b62bd21`) with `shallow = true` and no branch tracking. It is a deliberate, version-locked reference, not an automatically updated checkout; to move to a newer EdgeX release, fetch the tag shallowly inside `reference/EdgeX`, check out the new tag commit, review the diff, and commit the updated gitlink in the root repo. Its application ID and Kotlin namespace are both `com.fan.edgex`. Only EdgeX's hook/gesture capabilities and system APIs are used as reference—never its UI.

Do not confuse it with the active project at the repository root:

| Project | Source root | Application ID | Build inclusion |
| --- | --- | --- | --- |
| Takeover (active root project) | `app/` | `com.wide.takeover` | Included by the root `settings.gradle.kts` |
| EdgeX (reference submodule) | `reference/EdgeX/app/` | `com.fan.edgex` | A separate Gradle project; not included by the root build |

The root build includes only `:app`. EdgeX has its own `settings.gradle.kts`, version catalog, `buildSrc/`, and wrapper. Its source is useful for understanding the upstream/reference design, but editing it does not change the root application's build output. For a feature in the active Takeover app, compare the reference implementation and then inspect the corresponding file under root `app/src/main/java/com/wide/takeover/`.

The EdgeX project is split into `:app` and `:premium-api`. Its settings also include an optional `:premium` implementation project only when a local `premium/` directory exists. That proprietary implementation is not present in this checkout.

## 2. Runtime model

EdgeX is an LSPosed/Xposed module, not an ordinary app that detects gestures using a permanently visible overlay. Its work is divided between two processes:

- **App process — `com.fan.edgex`:** configuration UI, persistent preferences, configuration snapshot publication, app-side services, and privileged-operation bridges.
- **System process — `android` / `system_server`:** input interception, gesture and hardware-key recognition, action dispatch, and system-level overlays.

The module must be enabled in LSPosed for the `android` (System Framework) scope. The reference build targets Android 15+ and uses Xposed API 82.

### Hook bootstrap and input path

Entry points (v2.1.4):

- Legacy Xposed API 82: `app/src/main/assets/xposed_init` names `com.fan.edgex.hook.MainHook` (`IXposedHookLoadPackage`, `IXposedHookZygoteInit`). It installs `LegacyXposedBackend` via `HookBridge.installBackend`, initializes `ModuleRes` and `ScrollHook` in Zygote, and calls `SystemServerHooks.install(lpparam.classLoader)` for package `"android"`. Takeover's own active hook still uses this legacy API 82 path (`app/src/main/assets/xposed_init` → `com.wide.takeover.hook.MainHook`).
- Modern libxposed API 101/102: `app/src/main/resources/META-INF/xposed/java_init.list` names `com.fan.edgex.hook.LibXposedModule`, which installs the same `SystemServerHooks` through a different `HookBackend` in `HookBridge`.
- `hook/SystemServerHooks.kt` holds the framework-agnostic `InputManagerService` hook installation (`interceptKeyBeforeQueueing`, `interceptKeyBeforeDispatching`, `filterInputEvent`, native InputFilter enabling, `setInputFilter` re-arming) via `ReflectHelper` and `HookBridge`; `hook/MainHook.kt` itself is now only the legacy entry shim. When comparing with Takeover's `MainHook.kt`, compare Takeover's inline hook logic against `SystemServerHooks.kt` plus `LegacyXposedBackend.kt`.

The input hook covers multiple framework paths because keys do not all travel through the same stage:

- `interceptKeyBeforeQueueing` handles Power-key interception and keys that must be considered while the display is non-interactive.
- `interceptKeyBeforeDispatching` handles interactive hardware-key events before normal dispatch. Power is handled in the queueing path.
- `filterInputEvent` receives touch events and eligible non-Power key events.
- The hook enables the native InputFilter path so the native InputDispatcher continues calling `filterInputEvent`. It also watches `setInputFilter` so its filter path can be restored when a real filter is removed.
- `UniversalCopyManager` and `ClipboardHook` install their additional framework hooks from the same system-process bootstrap.

High-level motion flow:

```text
InputManagerService.filterInputEvent
              |
              v
       GestureManager
              |
              v
       EdgeGestureDetector
       /       |         \\
  zone hit   gesture     no match
     |       recognized      |
     |          |            v
     |          v       NativeTouchHandoff
     |   GestureActionDispatcher
     |          |
     v          v
 zone/config   system action or overlay
 evaluation
```

The detector uses `NativeTouchHandoff` to preserve normal touch behavior. It saves the original DOWN event, cancels the native stream when it takes ownership, and can inject the saved DOWN/current events to resume normal delivery when a touch does not resolve to a configured gesture. Synthetic/injected events are guarded against re-entry by the hook's own-call checks and key-event bookkeeping.

High-level key flow:

```text
InputManagerService key hook
          |
          v
    GestureManager
          |
          v
       KeyManager
          |
   click / double-click /
      long-press state
          |
          v
 GestureActionDispatcher
```

`KeyManager.kt` contains a separately testable key interception state machine. It tracks key states, pending click/double-click decisions, long-press timeouts, passthrough, injected events, screen/keyguard policy, and wake-lock transitions.

## 3. Gesture recognition and zone geometry

The main runtime coordinator is `hook/GestureManager.kt`. It owns the system context and connects configuration, gesture recognition, key recognition, action dispatch, debug UI, and overlay managers.

Recognition is mostly separated into smaller components:

- `hook/EdgeGestureDetector.kt`: motion-event state machine for edge gestures, including click, double-click, long press, directional swipes, sub-gestures, Pie interaction, gesture-pointer interaction, and continuous brightness/volume adjustment.
- `config/GestureZoneGeometryCalculator.kt`: split-point clamping, segment selection, and per-zone edge thickness.
- `hook/NativeTouchHandoff.kt`: cancel/resume/proxy behavior between the module and the native touch stream.
- `hook/DebugOverlayController.kt`: debug visualization of gesture zones and geometry.
- `hook/GesturePointerController.kt`: pointer-style gesture interaction and its native touch handoff.
- `hook/TriggerConditionPolicy.kt` and `hook/LockscreenActionPolicy.kt`: policy decisions for when triggers/actions may run.

`config/AppConfig.kt` is the contract for gesture identifiers and preferences. It defines 16 logical zones: three segments plus a full-edge fallback for each of the four edges. The split percentages and edge thickness are calculated by `GestureZoneGeometryCalculator`. A segmented zone can fall back to its full-edge action when no specific action is configured.

Gesture types include `click`, `double_click`, `long_press`, and four swipe directions. The detector also supports special action modes such as `sub_gesture`, `pie`, and `gesture_pointer`; these are interactions rather than ordinary one-shot leaf actions.

For hardware keys, start with `hook/KeyManager.kt`, then inspect `hook/TriggerConditionPolicy.kt` and `hook/LockscreenActionPolicy.kt` for screen-off, lockscreen, and action gating.

## 4. Action execution

Action execution is deliberately split between reusable Android operations and operations that depend on the Xposed/system process.

- `action/AppActionExecutor.kt` contains operations usable from ordinary app context where available: volume and brightness changes, media-key dispatch, app/shortcut launch, shell commands, and related common actions. Its `execute()` return value tells the caller whether it handled an action; a `false` result means the caller may need a system-process implementation.
- `hook/GestureActionDispatcher.kt` is the system-process dispatcher. It handles privileged/global operations, lockscreen deferral, app switching, system UI actions, overlays, and the app-side shell service connection.
- `hook/GlobalActionHelper.kt` centralizes framework/global actions.
- `hook/FreezerAppLauncher.kt` handles unfreeze-and-launch and retry behavior for freezer entries.
- `hook/FlashlightManager.kt`, `hook/GameModeManager.kt`, `hook/SystemBarController.kt`, and `hook/ScrollHook.kt` own specialized system interactions.

A gesture or key resolves to an action code in configuration. The dispatcher interprets that code and routes it to the appropriate implementation. When adding an action, check both the action-selection UI and the execution path; adding a label or picker entry alone does not make the action executable.

### Multi-actions, conditions, repeats, and delays

These are represented as composable action codes rather than being hard-coded into each gesture:

- `config/MultiActionStore.kt` stores named multi-action definitions and their ordered steps as JSON in preferences.
- `config/ActionFlowStore.kt` defines delay/repeat/abort/stop-all action-code helpers and limits.
- `config/ConditionStore.kt` stores conditional branches and foreground-app package selection.
- `hook/ActionQueueEngine.kt` implements lazy cursors for sequences, conditions, and repeats, plus the queue coordinator for timed execution and cancellation.
- `hook/ConditionEvaluator.kt` evaluates supported device/runtime conditions (network, radio state, orientation, charging, media state, brightness mode, foreground app, and others).

The cursor-based engine resolves a condition at execution time and can re-evaluate it inside repeated execution. It also bounds recursive action expansion. Prefer extending these components over creating a separate ad-hoc multi-action runner.

## 5. Configuration and cross-process synchronization

The app process is the source of truth for user-editable settings. Hook-side code consumes a filtered runtime snapshot rather than reading app-process preferences directly.

1. **Preference contract:** `config/AppConfig.kt` defines stable string keys, zone/key identifiers, action-code helpers, and defaults.
2. **App-side writes:** `config/ConfigStore.kt` provides `putConfig`, `putConfigsSync`, typed reads, runtime enable-flag derivation, and full/incremental config broadcasts. Values are stored as strings to keep the hook snapshot schema consistent.
3. **Snapshot format and IPC names:** `config/HookConfigSnapshot.kt` defines broadcast actions/extras, filters UI-only label keys, and reads/writes the hook-readable Properties snapshot.
4. **Snapshot receiver:** `config/ConfigSnapshotReceiver.kt` publishes a full snapshot on boot, package replacement, or an explicit hook request; it also handles the hook-active response.
5. **Hook-side cache:** `hook/HookConfigRepository.kt` applies incremental broadcasts, loads full snapshots asynchronously, updates key configuration, and throttles missing-snapshot requests.

The EdgeX snapshot file is `hook_config.properties` under `/data/system/edgex/`; the device-protected app files directory is the fallback read location. Writes use a temporary file followed by rename/copy and adjust readability for the hook process. Do not substitute the Takeover root application's `/data/system/takeover/` path when reading this EdgeX reference.

The AIDL contracts under `app/src/main/aidl/com/fan/edgex/` define the app-process bridges:

- `IShellExecutor.aidl` and `IShellCallback.aidl`: command execution and callback contract for hook-triggered shell work.
- `IKeystoreVerifier.aidl`: device-keystore verification bridge used by premium installation/runtime checks.

Implement configuration changes through `ConfigStore` and the snapshot contract. Writing preferences directly can leave the system-process cache stale.

## 6. System overlays and feature subsystems

System UI-like surfaces are owned by overlay/window managers in the hook process. Keep input/gesture policy separate from how a surface is drawn or attached.

| Feature | Primary implementation |
| --- | --- |
| Custom action panel and sidebars | `overlay/PanelOverlayManager.kt`, `overlay/OverlayTheme.kt` |
| Pie/radial menu | `overlay/PieManager.kt`, `overlay/PieWindow.kt`, `overlay/PieView.kt` |
| Quick Settings panel/anchor | `overlay/QuickSettingsPanelManager.kt`, `overlay/QuickSettingsController.kt`, `overlay/QuickSettingsAnchor.kt`, `overlay/SystemQuickSettingsIconResolver.kt` |
| Freezer drawer | `overlay/DrawerManager.kt`, `overlay/DrawerWindow.kt`, `config/FreezerAppPolicy.kt`, `config/FreezerBootstrap.kt`, `hook/FreezerAppLauncher.kt` |
| Edge-lighting notification bridge | `service/NotificationEdgeService.kt`, `service/NotificationLifecycleManager.kt`, `overlay/EdgeLightingView.kt` and the premium runtime |
| Fluid Effect | Gesture callbacks in `hook/GestureManager.kt`, settings/preview in `ui/compose/screens/FluidEffectScreen.kt`, premium plugin API |
| Clipboard history | `hook/ClipboardHook.kt`, `hook/ClipboardOverlay.kt`, `config/HookClipboardHistoryStore.kt` |
| Universal copy / text selection | `hook/UniversalCopyManager.kt` and its copy/selection overlay implementation |
| Partial screenshot | `hook/PartialScreenshotOverlay.kt` |
| Gesture debug display | `hook/DebugOverlayController.kt` |
| Gesture pointer | `hook/GesturePointerController.kt` and `hook/NativeTouchHandoff.kt` |

The notification listener runs in the app process and communicates events through the project broadcast/config contract. The system-side overlay or premium implementation is responsible for the visible edge effect. For notification lifecycle bugs, trace both the listener and the system-side presentation/dismissal path.

## 7. Premium extension boundary

The open app defines the extension contract in `premium-api/src/main/java/com/fan/edgex/premium/IPremiumPlugin.kt`. The interface includes installation verification and callbacks for edge lighting and Fluid Effect.

The hook process loads the optional implementation through `hook/PremiumPluginLoader.kt` and exposes it through `hook/PremiumRuntime.kt`. Installation metadata, device key handling, and signature verification are separated into:

- `hook/PremiumInstallMetadata.kt`
- `hook/PremiumSignatureVerifier.kt`
- `license/DeviceKeystore.kt`
- `license/KeystoreVerifierService.kt`
- `license/PremiumActivator.kt`

Treat the API module as the stable boundary. Do not add references from ordinary app/UI code to implementation-only premium classes. The optional proprietary `:premium` module is conditionally included by EdgeX's own settings file and is absent from this checkout.

## 8. App UI, services, and background work

The app process is not the gesture engine. It configures the module and publishes state.

- `ui/MainActivity.kt` synchronizes runtime enable flags, requests module activation status, broadcasts a full configuration snapshot, runs freezer migration, syncs update scheduling, and launches the Compose UI.
- `ui/compose/EdgeXApp.kt` owns the Compose route stack and top-level UI state.
- `ui/compose/screens/` contains feature screens; `ui/compose/components/` contains reusable sheets and components.
- `ui/` also contains Android Activities used for focused selection/settings flows and legacy/non-Compose surfaces.
- `App.kt` configures the libsu shell builder.
- `config/ShellExecutorService.kt` and `license/KeystoreVerifierService.kt` expose app-process binder services.
- `service/UpdateCheckReceiver.kt` and `service/UpdateCheckJobService.kt` coordinate scheduled update checks.
- `service/NotificationEdgeService.kt` is the notification listener entry point.

When changing a setting, trace the Compose screen -> `ConfigStore` -> snapshot/broadcast -> hook repository -> runtime consumer. When changing a system behavior, begin at the hook-side consumer and only then identify the app-side setting that configures it.

## 9. Feature-to-code lookup

Use this table as the shortest route into the codebase:

| Task / behavior | Start here | Then inspect |
| --- | --- | --- |
| Edge-zone detection or swipe recognition | `hook/EdgeGestureDetector.kt` | `hook/GestureManager.kt`, `config/GestureZoneGeometryCalculator.kt`, `hook/NativeTouchHandoff.kt` |
| Hardware-key click/double-click/long-press | `hook/KeyManager.kt` | `hook/MainHook.kt`, `hook/TriggerConditionPolicy.kt`, `hook/LockscreenActionPolicy.kt` |
| Add or change an action | `hook/GestureActionDispatcher.kt` | `action/AppActionExecutor.kt`, `ui/compose/components/ActionSelectionSheet.kt`, action tests |
| Multi-action sequencing | `hook/ActionQueueEngine.kt` | `config/MultiActionStore.kt`, `config/ActionFlowStore.kt`, `hook/GestureActionDispatcher.kt` |
| Conditional action | `hook/ConditionEvaluator.kt` | `config/ConditionStore.kt`, `ui/compose/components/ConditionPickerSheet.kt`, `hook/ActionQueueEngine.kt` |
| Preference key or action code | `config/AppConfig.kt` | `config/ConfigStore.kt`, `config/HookConfigSnapshot.kt` |
| Hook configuration not updating | `hook/HookConfigRepository.kt` | `config/ConfigStore.kt`, `config/ConfigSnapshotReceiver.kt`, `config/HookConfigSnapshot.kt` |
| Shell command from a gesture | `hook/GestureActionDispatcher.kt` | `config/ShellExecutorService.kt`, AIDL files, `action/AppActionExecutor.kt` |
| Pie menu | `overlay/PieManager.kt` | `overlay/PieWindow.kt`, `overlay/PieView.kt`, `ui/compose/screens/KeysPieScreens.kt` |
| Custom panel or sidebars | `overlay/PanelOverlayManager.kt` | `ui/compose/screens/PanelScreens.kt`, `config/AppConfig.kt` |
| Freezer drawer | `overlay/DrawerManager.kt` | `overlay/DrawerWindow.kt`, `hook/FreezerAppLauncher.kt`, `config/FreezerAppPolicy.kt` |
| Clipboard history or text injection | `hook/ClipboardHook.kt` | `hook/ClipboardOverlay.kt`, `config/HookClipboardHistoryStore.kt` |
| Global copy selection | `hook/UniversalCopyManager.kt` | `hook/CopyPanelOverlay.kt` |
| Edge lighting | `service/NotificationEdgeService.kt` | `service/NotificationLifecycleManager.kt`, `overlay/EdgeLightingView.kt`, premium API/runtime |
| Fluid Effect | `hook/GestureManager.kt` | `ui/compose/screens/FluidEffectScreen.kt`, `premium-api/.../IPremiumPlugin.kt` |
| Licensing / premium activation | `license/PremiumActivator.kt` | `license/DeviceKeystore.kt`, `hook/PremiumSignatureVerifier.kt`, `hook/PremiumPluginLoader.kt` |
| Theme or overlay colors | `config/ThemeColorResolver.kt` | `overlay/OverlayTheme.kt`, `ui/ThemeManager.kt`, `ui/compose/theme/EdgeXTheme.kt` |
| Update checks and notifications | `utils/UpdateChecker.kt` | `hook/UpdateCheckScheduler.kt`, `service/UpdateCheckJobService.kt`, `service/UpdateCheckReceiver.kt` |
| Scroll injection | `hook/ScrollHook.kt` | `hook/MainHook.kt`, `hook/GestureActionDispatcher.kt` |

Paths in the tables are relative to `reference/EdgeX/app/src/main/java/com/fan/edgex/`, unless they begin with `premium-api/` or refer to a project-level file.

## 10. Tests and build entry points

EdgeX has JVM tests under `reference/EdgeX/app/src/test/java/com/fan/edgex/` and Android/instrumented tests under `reference/EdgeX/app/src/androidTest/`. Existing JVM coverage is grouped around configuration contracts, zone geometry, key interception, action queues, conditions, freezer launch policy, premium verification, notification lifecycle, overlay anchors, update checks, and utility conversions. Relevant test names include:

- `config/AppConfigContractTest.kt`, `GestureZoneGeometryCalculatorTest.kt`, `ActionVisibilityPolicyTest.kt`
- `hook/KeyManagerTest.kt`, `ActionQueueEngineTest.kt`, `ConditionEvaluatorTest.kt`, `TriggerConditionPolicyTest.kt`
- `hook/FreezerAppLauncherTest.kt`, `PremiumSignatureVerifierTest.kt`, `LockscreenActionPolicyTest.kt`
- `service/NotificationLifecycleManagerTest.kt`, `overlay/QuickSettingsAnchorTest.kt`
- `utils/UpdateCheckerTest.kt`, `BrightnessLevelConverterTest.kt`
- Compose smoke test: `app/src/androidTest/java/com/fan/edgex/ui/compose/EdgeXComposeSmokeTest.kt`

Build EdgeX from its own project directory, not from the repository root:

```bash
cd reference/EdgeX
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

At this checkout, `buildSrc/Configs.kt` sets namespace/application ID `com.fan.edgex`, version `2.1.3`, `minSdk 35`, `compileSdk 36`, `targetSdk 36`, and Java/Kotlin target 11. The EdgeX app uses Xposed API 82 as `compileOnly`, libsu for shell operations, and Jetpack Compose for the settings UI.

## 11. Practical change-tracing rules

1. **Find the runtime owner first.** Input recognition and system-only actions belong to the hook side; preferences and most user-facing configuration belong to the app side.
2. **Keep action identifiers consistent.** Trace an action from its selector/label, through its stored code, to the dispatcher branch that executes it.
3. **Preserve the config contract.** Add runtime keys to the appropriate config model and ensure they are included in the hook snapshot. UI-only labels should remain out of the hook payload.
4. **Keep process boundaries explicit.** Use the existing broadcast/snapshot or AIDL contract instead of assuming app-process singletons are visible in `system_server`.
5. **Test pure logic at its extracted boundary.** Geometry, key state transitions, action cursors, condition evaluation, and policy helpers have JVM tests that should be extended with behavior changes.
6. **Check Android-version-sensitive hooks.** Framework methods and InputFilter internals vary by Android release; keep reflection fallbacks and log failures when changing hook installation.

For general project context and supported features, see `reference/EdgeX/README.md` or `reference/EdgeX/README_CN.md`. For the current Takeover application's architecture, use the root `ARCHITECTURE.md` instead.

