# 本地开发 VM：Android 16 模拟器 + Magisk + Zygisk + LSPosed

本项目的 `system_server` hook 需要 root + LSPosed 才能验证。为不占用用户的一加真机，开发/验证都在本地无头模拟器 `takeover_api36` 上进行。真机只做最终安装（且需用户明确授权）。

## 环境事实（当前状态）

| 项 | 值 |
|---|---|
| AVD | `takeover_api36`（Android 16 / API 36，`google_apis`，x86_64，Pixel 6 机型） |
| 屏幕 | 1080×2400，密度 420，portrait |
| 内存 | AVD 配 2G，模拟器启动时自动提到 2560MB |
| AVD 目录 | `D:\BuildTools\AndroidBuild\AndroidUserHome\avd\takeover_api36.avd` |
| SDK | `D:\BuildTools\AndroidBuild\AndroidSdk`（emulator 37.3.10.0） |
| 加速 | BIOS 开 SVM + AEHD 2.2 驱动 |
| Root | Magisk 31.1 + Zygisk + LSPosed v2.2.3 (7982) |
| 启动方式 | `-no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot` |
| adb 序列号 | `emulator-5554`（冷启动每次约 2–4 分钟） |

启动参数里**没有** `-writable-system`：system 分区只读，所有可写改动都在 userdata（持久化在 `userdata-qemu.img.qcow2`，约 3.8GB），所以装过的 APK / Magisk 模块重启后还在。

## 文件都在哪

全部在 `D:\BuildTools\AndroidBuild\vm-assets\`：

| 文件 | 用途 |
|---|---|
| `start_vm.ps1` | 一键启动无头 VM 并等 `sys.boot_completed=1`，最后 `adb root` |
| `ramdisk_magisk.img` | 打好 Magisk 补丁的 ramdisk（启动时通过 `-ramdisk` 传入） |
| `ramdisk_magisk.cpio` | 上面 img 解压后的 cpio 原始内容（排查用） |
| `mp\` | 从 Magisk APK 取出的 x86_64 工具：`magiskinit` / `magiskboot` / `magisk` / `init-ld`，以及原版 `ramdisk.img` |
| `magisk_extract\`、`magisk_x\` | `Magisk-v31.1.apk` 解包目录 |
| `Magisk-v31.1.apk`、`LSPosed-v2.2.3-7982-release.zip`、`Vector-v2.2-3080-Release.zip` | 安装包原件 |
| `lsposed_x\` | LSPosed zip 解包（含 `customize.sh` 等） |
| `lsposed_mod\` | 可直接 push 上机的 LSPosed Magisk 模块目录（含 `module.prop`、`manager.apk`、`lspd`、`zygisk\`、`lib\`、`bin\`） |
| `lz4\lz4.exe` | 解/压 ramdisk 用（Android 该镜像为 LZ4 legacy 帧，magic `02 21 4c 18`） |
| `emu-run.log` | 模拟器 stdout 日志 |
| `diag.sh` / `diag2.sh` / `lsposed_check*.sh` / `su_check*.sh` / `schema.sh` / `lspctl.sh` / `su_grant.sh` | adb push 上去跑的诊断脚本 |
| `shots\` | 验证截图 |

## 模拟器为什么不能直接装 Magisk

模拟器的 ramdisk 是打包进 `system-images\android-36\google_apis\x86_64\ramdisk.img` 的，没有可刷的 boot 分区，Magisk App 直接安装会失败。做法是离线改 ramdisk：

1. 用 `lz4.exe -d` 解开 stock `ramdisk.img`（LZ4 legacy → cpio），得到 `lz4\ramdisk.cpio`。
2. 用 Magisk APK 里 `lib/x86_64/` 的二进制做 ramdisk 补丁：替换 `/init` 为 `magiskinit`，原 init 备份到 `.backup/init.xz`；加入 `overlay.d/sbin/magisk.xz`、`overlay.d/sbin/init-ld.xz`（模块安装时由 Magisk 解出到 `/debug_ramdisk`）。解压后的 `ramdisk_magisk.cpio` 里可以看到这些条目。
3. 重新 cpio + lz4 压成 `ramdisk_magisk.img`，启动时 `emulator -ramdisk <该镜像>` 覆盖默认 ramdisk。
4. 开机后 Magisk 的 uid 0 进程路径是 `/debug_ramdisk/magisk`，`/data/adb/modules/` 为模块目录，配置库 `/data/adb/magisk.db`（用 `/debug_ramdisk/magisk --sqlite "..."` 查询/修改）。

## 启动与连接

```powershell
powershell -ExecutionPolicy Bypass -File D:\BuildTools\AndroidBuild\vm-assets\start_vm.ps1
adb devices          # 看到 emulator-5554
adb root             # 模拟器 google_apis 镜像允许 adb root
```

**重要**：`adb devices` 里同时可能出现用户的一加真机（`adb-3B66..._adb-tls-connect._tcp`，无线 ADB）。任何命令都要显式 `-s emulator-5554`，`start_vm.ps1` 里的 `adb root` 在只有一台设备时没问题，多设备时会失败/误连，自己跑时注意。

模拟器本身不要用 `Start-Process` 拉（agent Shell 退出会把子进程带走），`start_vm.ps1` 用的是 `Win32_Process.Create`。

## 日常开发循环

### 1. 装 APK

```powershell
cd d:\8G_Project\SystemUI-Takeover
.\gradlew assembleDebug
adb -s emulator-5554 install -r app\build\outputs\apk\debug\app-debug.apk
```

### 2. LSPosed 启用模块（无 manager UI 的做法）

LSPosed 模块目录已 push 到 `/data/adb/modules/zygisk_lsposed`（含 `manager.apk`，所以 lspd 不会因找不到包而停模块）。真正要改的是 `/data/adb/lspd/config/modules_config.db` 里的三张表：

- `modules`：记录模块 `apk_path`（指向 `/data/app/~~.../com.wide.takeover-.../base.apk`）
- `modules_state`：模块启用状态
- `scope`：作用域，必须是 `system`

**`adb install -r` 每次会把 APK 装到新的 `/data/app/~~xxx` 目录**，旧 `apk_path` 失效后 lspd 会直接 disable 模块。所以每次重装后：

1. `adb -s emulator-5554 shell su -c 'pidof lspd'` 拿到 lspd pid，**先 SIGKILL lspd**（它退出时会把内存里的 DB 写回，覆盖在线修改；不先杀，改了也白改）。
2. 用 sqlite 更新 `modules` / `modules_state` / `scope`（`scope` 为 `system`）。没有现成脚本时先 `.schema` 看列名再 UPDATE，改完 `SELECT` 核对。
3. `adb -s emulator-5554 reboot` 正常重启让 Zygisk 重新加载。

`su_grant.sh` 是同样的思路用于 Magisk 授权：`/debug_ramdisk/magisk --sqlite "INSERT OR REPLACE INTO policies (uid, policy, until, logging, notification) VALUES (<uid>, 2, 0, 1, 1)"`，uid 用 `dumpsys package com.wide.takeover | grep userId` 重新确认（记录里是 10217）。

### 3. 验证

```powershell
adb -s emulator-5554 logcat -d | Select-String -Pattern "Takeover|LSPosed|lspd|EdgeX"
adb -s emulator-5554 exec-out screencap -p > shot.png
adb -s emulator-5554 shell "sh /sdcard/diag.sh"     # 先 adb push 诊断脚本
```

模块是否起来主要看 `ps -A | grep lspd`、`ls /data/adb/modules/zygisk_lsposed`、`/data/adb/lspd/log/` 和 logcat 里的 `LSPosed` 行。hook 是否生效看 `HookConfigSnapshot` / `TakeoverBootstrap` / `TakeoverBridge` 相关日志。

## 触摸注入

- 简单点击：`adb -s emulator-5554 shell input tap X Y`。
- 手势（拖动/长滑/多段）：`input swipe` 不够灵活，用 `sendevent` 写 `/dev/input/event2`。**必须带 `ABS_MT_PRESSURE` 和 `ABS_MT_TOUCH_MAJOR`**，否则设备把触摸报成 hover，GestureManager 收不到按下。每条 `sendevent` 都会 spawn 一次 toybox（约 20–30ms），写脚本时按住时长要按实际调用次数折算。

## 踩过的坑（别重试）

- 装完 APK 不更新 `modules_config.db` 就重启：LSPosed 因 `apk_path` 不存在把模块自动 disable，看起来像 hook 没写对。
- 在 lspd 运行时改 sqlite：被 daemon 退出时回写覆盖。先 kill 再改再重启。
- `adb install -r` 不会保留旧路径，永远重新查 `pm path com.wide.takeover` 再写 DB。
- 目标机是 x86_64 模拟器，不是 arm：APK 里 only-arm 的 so 在这个 VM 上不可用。
- 真机（OnePlus/ColorOS Android 17）与模拟器行为有差异，VM 上过了不代表真机一定过；真机验证要用户授权。
