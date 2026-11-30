# API & Feature Progress Log

**Status**: Done — Verified working on device (OnePlus `PLR110`, Android 17 / SDK 37).

Tracks tested, failed, and verified system APIs for **Takeover** (`com.wide.takeover`), especially **Android 17 (API 37)** Recents / `TaskSnapshot` compatibility. Keep this reference intact before modifying `system_server` hooks or Recents snapshot acquisition so failed approaches are never retried.

---

## Target Test Device Baseline

- **Device**: OnePlus `PLR110`
- **OS**: Android 17 (SDK 37)
- **Hook Scope**: LSPosed `android` (System Framework / `system_server`)

---

## Failed / Incompatible APIs (Do Not Retry)

| API / Signature | Context | Failure Reason | Evidence |
|---|---|---|---|
| `ActivityTaskManagerService.takeTaskSnapshot(int, boolean)` | `system_server` on-demand snapshot capture on Android 17 (SDK 37) | `NoSuchMethodError` — removed in Android 17 when snapshots moved to `TaskSnapshotManager` | `Takeover-Recent-Diagnostics-20261130-152718_ef85b2f3.txt` |
| `ActivityTaskManagerService.getTaskSnapshot(int, boolean)` | `system_server` cached snapshot lookup on Android 17 (SDK 37) | `NoSuchMethodError` — removed in Android 17 | `Takeover-Recent-Diagnostics-20261130-152718_ef85b2f3.txt` |
| `com.android.server.wm.SnapshotManagerService` | Class lookup in `system_server` on OnePlus PLR110 (Android 17) | Class does not exist in `system_server` on this build | `Takeover-Recent-Diagnostics-20261130-172418_7f109dc6.txt` |
| `TaskSnapshotManager.registerTaskSnapshotListener(...)` | Listener registration on `android.window.TaskSnapshotManager` | Method does not exist on `android.window.TaskSnapshotManager` on this build | `Takeover-Recent-Diagnostics-20261130-172418_7f109dc6.txt` |
| `TaskSnapshotManager.takeTaskSnapshot(taskId, false, false, false)` & `getTaskSnapshot(taskId, -1L, 1)` returning unvalidated `TaskSnapshot` | `TaskSnapshotBridge` v1.0.18 on Android 17 | Both calls returned non-null `android.window.TaskSnapshot` whose `getHardwareBuffer()` was `null`; short-circuiting on `result != null` prevented trying other resolution values, `TaskSnapshotController`, or `getSnapshotFromDisk` | `Takeover-Recent-Diagnostics-20261130-172418_7f109dc6.txt` |
| `TaskSnapshot.getSnapshot()` cast to `HardwareBuffer` | Extracting `HardwareBuffer` from `TaskSnapshot` | Returns `GraphicBuffer`, not `HardwareBuffer`; fails cast | `TaskSnapshotBridge.kt` |
| Raw `HardwareBuffer` IPC with `ColorSpace = null` and immediate `buffer.close()` on `HARDWARE` `Bitmap` | Sending `HardwareBuffer` over Binder without copying to `ARGB_8888` | Risks HWUI/Compose rendering failures or missing color-space metadata across processes | Replaced by `ARGB_8888` WebP byte IPC (`getTaskSnapshotBytes`) + `ARGB_8888` copy fallback |
| Closing `snapshot.getHardwareBuffer()` inside a `system_server` capture-time hook | Calling `HardwareBuffer.close()` on a live `TaskSnapshot` during `recordSnapshot` | Closes `system_server`'s own buffer before `SnapshotPersistQueue` persists it | Avoided in `SnapshotImageCodec.copyToArgbBitmap` |

---

## Discovered Device Signatures (OnePlus PLR110 / Android 17 SDK 37)

Confirmed via runtime reflection in `Takeover-Recent-Diagnostics-20261130-172418_7f109dc6.txt`:

- `com.android.server.wm.TaskSnapshotController`:
  - `getSnapshot(int, int) -> TaskSnapshot`
  - `getSnapshot(int, int, int) -> TaskSnapshot`
  - `getSnapshotFromDisk(int, int, boolean, int) -> TaskSnapshot`
  - `recordSnapshot(Task) -> void`, `recordSnapshot(Task, Transition$ChangeInfo) -> void`
  - `getRecordSnapshotSupplier(Task, int) -> AbsAppSnapshotController$SnapshotSupplier`
  - `createSnapshot(WindowContainer, float, Rect, Builder, boolean) -> ScreenshotHardwareBuffer`
- `com.android.server.wm.AbsAppSnapshotController`:
  - `snapshot(WindowContainer) -> TaskSnapshot`, `snapshot(WindowContainer, float) -> TaskSnapshot`, `snapshot(WindowContainer, boolean) -> TaskSnapshot`
  - `recordSnapshotInner(WindowContainer, boolean, Consumer) -> AbsAppSnapshotController$SnapshotSupplier`
  - `lambda$recordSnapshotInner$0(WindowContainer, Consumer, TaskSnapshot) -> void`
- `com.android.server.wm.TaskSnapshotCache`:
  - `putSnapshot(Task, TaskSnapshot) -> void`, `putSnapshot(WindowContainer, TaskSnapshot) -> void`
  - `getSnapshot(int, int, int) -> TaskSnapshot`, `getSnapshotFromDisk(int, int, boolean, int) -> TaskSnapshot`

---

## Verified Working Solution

1. **Payload-Validated `TaskSnapshotBridge` & `TaskSnapshotController` Fallbacks**:
   - `TaskSnapshotBridge` validates every candidate with `SnapshotImageCodec.hasUsablePayload` and never short-circuits when `TaskSnapshot.getHardwareBuffer()` is `null`.
   - Tries `TaskSnapshotManager` + underlying `mService` across resolution candidates (`RESOLUTION_HIGH`, `0`, `1`, `2`), `latestId` (`0L`, `-1L`), and `takeTaskSnapshot` flag combinations.
   - Falls through to `WindowManagerService.mTaskSnapshotController` (`getSnapshot(int,int,int)`, `getSnapshot(int,int)`, `getSnapshotFromDisk(int,int,boolean,int)`) and live `RootWindowContainer.anyTaskForId` + `controller.snapshot(task)`.
   - Logs `TaskSnapshotManager` static constants/methods and a full `TaskSnapshot` field/method dump once per session if all attempts fail.
2. **Capture-Time Interception (`TaskSnapshotCaptureHook` + `TaskSnapshotCacheStore`)**:
   - Hooks `TaskSnapshotController` (`recordSnapshot`, `createSnapshot`, `lambda$getRecordSnapshotSupplier$0`), `AbsAppSnapshotController` (`recordSnapshotInner`, `prepareTaskSnapshot`, `snapshot`, `createSnapshot`, `lambda$recordSnapshotInner$0`), and `TaskSnapshotCache`/`SnapshotCache` (`putSnapshot`).
   - Captures `TaskSnapshot` and `ScreenshotHardwareBuffer` into `TaskSnapshotCacheStore` (24-entry LRU) by synchronously copying `HardwareBuffer` + `ColorSpace` into `Bitmap.Config.ARGB_8888` without closing `system_server`'s buffer, then encoding `WEBP_LOSSY` bytes for `IRecentsSession.getTaskSnapshotBytes`.

## Regression Guards

- Never short-circuit `TaskSnapshotBridge` on `result != null` without verifying `SnapshotImageCodec.hasUsablePayload(result)`.
- Never call `HardwareBuffer.close()` on a live `TaskSnapshot` buffer inside `system_server` hooks.
- Never reintroduce `ActivityTaskManagerService.takeTaskSnapshot(int, boolean)` or `getTaskSnapshot(int, boolean)` as primary paths on Android 17+, and never cast `TaskSnapshot.getSnapshot()` (`GraphicBuffer`) to `HardwareBuffer`.
