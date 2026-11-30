# API & Feature Progress Log

Tracks tested, failed, and active system APIs for **Takeover** (`com.wide.takeover`), especially **Android 17 (API 37)** Recents / `TaskSnapshot` compatibility. Read this before modifying `system_server` hooks or Recents snapshot acquisition so failed approaches are never retried.

---

## Target Test Device Baseline

- **Device**: OnePlus `PLR110`
- **OS**: Android 17 (SDK 37)
- **Hook Scope**: LSPosed `android` (System Framework / `system_server`)

---

## Failed / Incompatible APIs (Do Not Retry)

| API / Signature | Context | Failure Reason | Evidence |
|---|---|---|---|
| `ActivityTaskManagerService.takeTaskSnapshot(int, boolean)` | `system_server` on-demand snapshot capture on Android 17 (SDK 37) | `NoSuchMethodError` — removed in Android 17 when snapshots moved to `TaskSnapshotManager` / `SnapshotManagerService` | `public/assets/aistudio/Takeover-Recent-Diagnostics-20261130-152718_ef85b2f3.txt` |
| `ActivityTaskManagerService.getTaskSnapshot(int, boolean)` | `system_server` cached snapshot lookup on Android 17 (SDK 37) | `NoSuchMethodError` — removed in Android 17 | `public/assets/aistudio/Takeover-Recent-Diagnostics-20261130-152718_ef85b2f3.txt` |
| `TaskSnapshot.getSnapshot()` cast to `HardwareBuffer` | Extracting `HardwareBuffer` from `TaskSnapshot` | Returns `GraphicBuffer`, not `HardwareBuffer`; fails cast. Use `TaskSnapshot.getHardwareBuffer()` instead | `TaskSnapshotBridge.kt` |
| Raw `HardwareBuffer` IPC with `ColorSpace = null` and immediate `buffer.close()` on `HARDWARE` `Bitmap` | Sending `HardwareBuffer` over Binder to `CustomRecentsViewModel` without copying to `ARGB_8888` | Risks HWUI/Compose rendering failures or missing color-space metadata across processes | Replaced by `ARGB_8888` WebP byte IPC (`getTaskSnapshotBytes`) + `ARGB_8888` copy fallback |
| Closing `snapshot.getHardwareBuffer()` inside a `system_server` capture-time hook | Calling `HardwareBuffer.close()` on a live `TaskSnapshot` during `recordSnapshot` | Closes `system_server`'s own buffer before `SnapshotPersistQueue` persists it; copy to `ARGB_8888` without closing the system buffer | Implemented in `SnapshotImageCodec.copyToArgbBitmap` |

---

## Implemented / Active Approaches (Under Verification on Device)

1. **Capture-Time Interception (`TaskSnapshotCaptureHook` + `TaskSnapshotCacheStore`)**:
   - Hooks `com.android.server.wm.TaskSnapshotController` (`recordSnapshot`, `recordSnapshotInner`, `prepareTaskSnapshot`, `snapshot`), `AbsAppSnapshotController`, `TaskSnapshotCache` / `SnapshotCache` (`putSnapshot`), and `SnapshotManagerService` in `system_server`.
   - Also attempts `ITaskSnapshotListener` registration via `TaskSnapshotManager.registerTaskSnapshotListener(...)`.
   - Synchronously copies `HardwareBuffer` + `ColorSpace` to an `ARGB_8888` `Bitmap` and compresses asynchronously to `WEBP_LOSSY` in a 24-entry LRU cache (`TaskSnapshotCacheStore`) before Android 17's `onlyCacheLowResTaskSnapshot` replaces high-res buffers after 5000 ms.
2. **On-Demand Android 17 Bridge (`TaskSnapshotBridge`)**:
   - Resolves `ATM.getTaskSnapshotManager()`, `android.window.TaskSnapshotManager.getInstance()`, and `ServiceManager` (`"task_snapshot"`, `"snapshot"`, `"snapshot_manager"`).
   - Queries `ITaskSnapshotManager.takeTaskSnapshot(...)` / `getTaskSnapshot(...)`, legacy `ATM` overloads, and `WindowManagerService.mTaskSnapshotController` / `mSnapshotController`.
   - Logs all discovered snapshot method signatures once per session if acquisition fails.
3. **ColorSpace-Aware Image IPC (`SnapshotImageCodec` + `IRecentsSession.getTaskSnapshotBytes`)**:
   - Encodes `TaskSnapshot` (`wrapHardwareBuffer(buffer, colorSpace)` -> `Bitmap.Config.ARGB_8888` -> max 1080px `WEBP_LOSSY`) inside `system_server` and serves `byte[]` over `IRecentsSession`, keeping `getTaskSnapshotBuffer(int)` as a fallback.

---

## Next Verification Steps on Device

1. Build and install the updated APK, enable **Takeover** for System Framework (`android`) in LSPosed, and reboot.
2. Switch between 2–3 apps (so `recordSnapshot` fires for background tasks), then trigger **Custom Recents**.
3. If any cards still show fallback icons instead of screenshots, tap the top-right **Info** button in Custom Recents to export a diagnostics report and check:
   - `CaptureHook:` lines showing which Android 17 classes/methods were discovered and hooked on the device.
   - `capture-hook cache keys=` and `RecentTasks: serving task ...` lines.
   - Any `A17 manager methods:` / `controller snapshot methods:` dumps if on-demand lookup failed.
