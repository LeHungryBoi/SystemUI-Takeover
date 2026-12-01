# External Android API Catalog

Last curated: 2026-12-01  
Project target: Android 16 / API 36 and Android 17 / API 37; compile/target SDK 36 as currently recorded in `ARCHITECTURE.md`.

This catalog focuses on the upstream interfaces that matter to Takeover's launcher, Recents, gesture/input interception, window composition, transitions, notification shade, and Quick Settings.

## Classification

- **Public SDK** — documented Android SDK API; still subject to permission and policy limits.
- **AOSP internal** — framework/SystemUI implementation or hidden Binder interface. Not an app compatibility contract.
- **Project-local** — Takeover's own Binder/AIDL boundary; see the backend contract doc.

## 1. Window composition and surfaces

| Area | Upstream reference | Type | Why it matters / warning |
|---|---|---|---|
| Surface compositor handle and transactions | [SurfaceControl](https://developer.android.com/reference/android/view/SurfaceControl) | Public SDK surface with restricted/privileged use cases | Leashes, parent-child surface hierarchy, transforms, crop, Z-order. Understand ownership/lifetime; do not mutate a SurfaceView-owned control except documented operations. |
| SurfaceView lifecycle and SurfaceControl | [SurfaceView](https://developer.android.com/reference/android/view/SurfaceView) | Public SDK | Surface lifecycle, buffer producer, and parent SurfaceControl. Respect surfaceCreated/surfaceDestroyed. |
| Window types and flags | [WindowManager.LayoutParams](https://developer.android.com/reference/android/view/WindowManager.LayoutParams) | Public SDK | TYPE_APPLICATION_OVERLAY is below critical system windows such as status bar and IME; it is not a universal way to replace SystemUI. Requires SYSTEM_ALERT_WINDOW for ordinary apps. |
| Window manager service implementation | [WindowManagerService source](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/master/services/core/java/com/android/server/wm/WindowManagerService.java) | AOSP internal | Window hierarchy, focus, input windows, display policy, and privileged window behavior. Verify exact target tag/commit before using. |
| SurfaceFlinger / compositor architecture | [Android graphics architecture](https://source.android.com/docs/core/graphics) | Platform documentation | Explains buffers, SurfaceFlinger, Hardware Composer, and composition pipeline. |

## 2. Home, tasks, and Recents

| Area | Upstream reference | Type | Why it matters / warning |
|---|---|---|---|
| Activity/task management | [ActivityTaskManager](https://developer.android.com/reference/android/app/ActivityTaskManager) | Public SDK (limited surface) | Public task APIs do not expose full SystemUI/Recents ownership. |
| Recents animation controller | [RecentsAnimationController AOSP source](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/master/services/core/java/com/android/server/wm/RecentsAnimationController.java) | AOSP internal | WindowManager's remote-driven Recents animation, leash lifecycle, cancellation, and finish behavior. Internal implementation changes by release. |
| Recents animation runner Binder | [IRecentsAnimationRunner AIDL](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/master/core/java/android/view/IRecentsAnimationRunner.aidl) | Hidden AOSP interface | Callback contract for starting/canceling remote Recents animations. Check the actual path/signature in the target source tree; branches may move this interface. |
| Recents animation overview | [RecentsAnimationController source snapshot](https://android.googlesource.com/platform/frameworks/base/+/0d6e0d8e360ce10c310fb0d0366d442ded571183/services/core/java/com/android/server/wm/RecentsAnimationController.java) | Pinned AOSP snapshot | A concrete source snapshot for reading the controller; not proof that the same code exists on the device's build. |
| Task snapshots | [TaskSnapshot](https://developer.android.com/reference/android/window/TaskSnapshot) | Public SDK type; access paths vary | Snapshot payloads and HardwareBuffer lifecycle. Validate actual payloads; do not assume a non-null object contains a usable buffer. |
| Shell transition tracing | [Shell transitions and Winscope](https://source.android.com/docs/core/graphics/winscope/analyze/shell) | Platform documentation | Useful for understanding and diagnosing WindowManager/Shell transition timelines. |

## 3. Remote transitions and animation

| Area | Upstream reference | Type | Why it matters / warning |
|---|---|---|---|
| Remote animation framework | [RemoteAnimationTarget](https://developer.android.com/reference/android/view/RemoteAnimationTarget) | Public SDK type with privileged/internal integration | Describes target task/window leashes and metadata used by remote animation paths. |
| Shell transitions | [AOSP WindowManager Shell](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/master/libs/WindowManager/Shell/src) | AOSP internal | Transition handlers, transition info, remote transition plumbing, and Shell-side orchestration. |
| Transition controller | [TransitionController AOSP source](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/master/services/core/java/com/android/server/wm/TransitionController.java) | AOSP internal | System-server transition lifecycle and request/start/finish behavior. |
| Remote transition Binder | [IRemoteTransition AIDL](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/master/core/java/android/window/IRemoteTransition.aidl) | Hidden AOSP interface | Binder contract for remote transition execution. Verify exact package/path and method signatures on each target branch. |
| Transition info | [TransitionInfo](https://developer.android.com/reference/android/window/TransitionInfo) | API visibility varies by method/version | Transition changes, modes, flags, and leash metadata. Treat hidden members as unstable. |

## 4. Input and gesture interception

| Area | Upstream reference | Type | Why it matters / warning |
|---|---|---|---|
| InputManager | [InputManager](https://developer.android.com/reference/android/hardware/input/InputManager) | Public SDK, limited | Public device/input discovery APIs; it does not expose the privileged global input interception used by this project. |
| Input framework source | [InputManagerService AOSP source](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/master/services/core/java/com/android/server/input/InputManagerService.java) | AOSP internal | Input event routing, filters, policy callbacks, and system-server lifecycle. Hook signatures must be checked against the exact ROM build. |
| InputFilter | [InputFilter AOSP source](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/master/core/java/android/view/InputFilter.java) | AOSP internal / hidden | Global input filtering path and event lifecycle. Never assume this is a stable public app API. |
| Input event model | [InputEvent](https://developer.android.com/reference/android/view/InputEvent) | Public SDK | Base event model. Public event access is distinct from privileged interception. |

## 5. Notifications and Quick Settings

The detailed project-specific behavior and permission matrix already lives in [docs/ANDROID_16_17_NOTIFICATION_SHADE_QS_API.md](../docs/ANDROID_16_17_NOTIFICATION_SHADE_QS_API.md). Keep that document as the implementation-oriented source of truth; this catalog links the upstream contracts.

| Area | Upstream reference | Type | Why it matters / warning |
|---|---|---|---|
| Notification listener | [NotificationListenerService](https://developer.android.com/reference/android/service/notification/NotificationListenerService) | Public SDK | Active notifications, posted/removed callbacks, cancellation. Requires explicit user-enabled listener access. |
| Notification data | [StatusBarNotification](https://developer.android.com/reference/android/service/notification/StatusBarNotification) | Public SDK | Key, package, user, grouping, timestamp, and notification payload metadata. |
| Quick Settings tile service | [TileService](https://developer.android.com/reference/android/service/quicksettings/TileService) | Public SDK | Adds an app tile to the OS-owned panel; it does not grant ownership of the entire QS panel. |
| Quick Settings tile state | [Tile](https://developer.android.com/reference/android/service/quicksettings/Tile) | Public SDK | State, label, subtitle, and listening lifecycle for a standard tile. |
| Status bar manager | [StatusBarManager](https://developer.android.com/reference/android/app/StatusBarManager) | Public SDK surface varies | Public controls are limited; hidden/internal status-bar commands are not portable app APIs. |
| SystemUI source | [AOSP SystemUI](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/master/packages/SystemUI/) | AOSP internal | Shade, notification pipeline, QS, status bar, and gesture behavior. OEM SystemUI can diverge substantially. |

## 6. Permissions, identity, and privileged execution

| Area | Upstream reference | Type | Why it matters / warning |
|---|---|---|---|
| Manifest permissions | [Manifest.permission](https://developer.android.com/reference/android/Manifest.permission) | Public SDK | Permission names and protection levels; a declaration does not mean the app can be granted a signature/privileged permission. |
| Binder identity | [Binder](https://developer.android.com/reference/android/os/Binder) | Public SDK surface | Understand calling UID/PID and identity clearing/restoration. Service-side checks still apply. |
| Android permissions model | [Permissions overview](https://developer.android.com/guide/topics/permissions/overview) | Platform documentation | Runtime, special, signature, and privileged permissions are different grant models. |
| LSPosed framework | [LSPosed project](https://github.com/LSPosed/LSPosed) | External project documentation/source | Hooking framework behavior and scope. Hook execution does not automatically confer the target process's permissions to calls made from another process. |

## 7. Version and source discipline

- The repository currently records compile/target SDK 36 and min SDK 35. Android 16 is API 36; Android 17 is API 37.
- AOSP `refs/heads/master` links are discovery links, not immutable evidence. Before changing a hook, resolve the matching Android release tag or device source revision and record a pinned commit permalink in the implementation notes.
- The device's OEM framework may differ from AOSP. For every SystemUI or hidden-framework hook, validate class, method, overload, field, and call timing on the actual target build.
- Never treat a hidden API reference page, a source-code match on another Android release, or an LSPosed hook example as a supported SDK contract.
- When a feature is unavailable to ordinary apps, document the exact execution process, Binder identity, permission check, and fallback behavior. Do not paper over a denied operation with optimistic UI state.

## Maintenance checklist for new research

When adding a new upstream API or implementation finding, record:

1. Feature and project call site.
2. API/class/method and exact overload.
3. Contract type: public SDK, hidden framework, SystemUI internal, OEM-specific, or project-local.
4. Android API level/release and exact AOSP commit/tag tested.
5. Required permission, app-op, calling UID, and Binder identity.
6. Failure modes, lifecycle/ownership constraints, and fallback.
7. Device validation result and OEM/ROM build fingerprint (when available).
