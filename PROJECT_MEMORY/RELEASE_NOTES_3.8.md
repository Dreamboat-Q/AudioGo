# AudioGo 3.8 发布说明

发布日期：2026-12-25

> 修复 3.7.6 安装后只显示 `Failed to request http://localhost:1420/` 白屏，以及点开图标后界面闪一下就被切回桌面/上一个 App 的两个启动问题；从本版起对外版本号只用两位 `x.y`。

## 修复内容

### 1. 3.7.6 白屏根因与修复

- 3.7.6 新写的 `_tools\build-376-android.ps1` 在 `cargo build` 时漏了 `--features custom-protocol`，而且 Gradle 调用没有 `-x rustBuildArm64Release`，`rustBuildArm64Release` 用默认特性重新编译了 `libgemacast_mobile_lib.so`。
- `custom-protocol` 缺失时 Tauri 把包当开发模式，Android WebView 不去读内置的 `assets/index.html`，而是请求不存在的 `http://localhost:1420/`，真机屏幕显示 `Failed to request http://localhost:1420/: error sending request for url`，界面、音频、麦克风都不可用。
- 3.8 改回使用仓库里已验证的 `_tools\build-android.ps1`：它带 `--features custom-protocol`、Gradle `-x rustBuildArm64Release`（防止 Gradle 重编无特性 `.so`）、`RUSTFLAGS=-C link-arg=-Wl,-z,max-page-size=16384`（16 KB page size 对齐），并复制 NDK `libc++_shared.so`、校验 APK 的 UI 与原生库。
- 3.7.6 的 `libc++_shared.so` 修复和磁贴冷启动 `pending.send()`（不收通知栏，1.2 秒兜底）保留在本版中。

### 2. 点开 App 后闪一下就被切回桌面

- 真机日志抓到另一条隐藏根因：`BootReceiver` 同时监听 `BOOT_COMPLETED` 和 `MY_PACKAGE_REPLACED`，收到广播后立刻以 `EXTRA_BOOT_RESTORE=true` 启动 `MainActivity`；该 Activity 在 `onResume` 里调用 `moveTaskToBack(true)` 把自己退到后台，模拟“开机后台恢复”。
- 系统会在覆盖安装后、App 进程下一次启动时补发 `MY_PACKAGE_REPLACED`；另外如果手机重启时 AudioGo 处于 stopped 状态，排队的 `BOOT_COMPLETED` 也会在用户第一次点图标时补发。结果就是用户点开 App 的同一瞬间，恢复广播把刚打开的界面直接切到后台，看上去像“点不开、啥也没有”。实测日志：
  - `AudioGoBoot: android.intent.action.BOOT_COMPLETED received, restoring background session`
  - `AudioGoBoot: moving task to back after boot restore`
- 3.8 修复：
  - `BootReceiver` 只处理真正的 `BOOT_COMPLETED`，并从 Manifest 移除 `MY_PACKAGE_REPLACED`，覆盖安装后不再自动拉起后台恢复。
  - 收到 `BOOT_COMPLETED` 后先等 1.5 秒（`goAsync` 保持广播进程存活），检查 `MainActivity.hasInstance / isUiVisible`：如果用户已经点开 App，直接跳过恢复，不抢前台；确实没人打开时才在后台恢复媒体会话。
  - `MainActivity.onNewIntent` 收到图标/桌面启动（`MAIN` 或 `LAUNCHER`）时取消尚未执行的 `moveTaskToBack`，避免恢复启动和用户点击撞车把界面退到后台。

### 3. 版本号只用两位

- 对外版本号统一 `x.y`：本版为 **3.8**。
- Android：`versionName=3.8`、`versionCode=3008000`。
- GitHub：annotated tag `v3.8`、Release 标题 `AudioGo 3.8`、资产文件名 `AudioGo-3.8-Setup.exe` / `AudioGo-3.8-portable.exe` / `AudioGo-3.8-android-arm64.apk`。
- 内部 `Cargo.toml` / `tauri.conf.json` / `version.txt` 为满足 semver 工具链保留 `3.8.0`，不会显示在 APK 的 `versionName` 或 Release 标题上；以后不再发 3.7.6 这种三位对外版本。

## 验证

- 真机（Xiaomi 13 Ultra `b53cde2a`）安装 3.8 后按桌面图标方式冷启动：5 秒后 `mCurrentFocus` 仍是 `com.apir.gemacast/com.apir.gemacast.MainActivity`，没有退回桌面/上一个 App。
- 截图确认完整界面正常显示：首页显示“已连接 | 5 GHz → 30ms/3帧 / ~54 ms 路径估算”，手机麦克风卡片显示自动待命/立即开启，底部 PC 列表正常；不再出现 `localhost:1420` 白屏或 `FATAL EXCEPTION`。
- 日志确认 `AudioGoBoot: boot restore skipped: app already launched by user`，恢复逻辑没有再把界面移到后台；`AudioReceive` 正常收流。
- APK 校验：`versionName=3.8 / versionCode=3008000`，签名 `CN=AudioGo, OU=Release`；解包含 `assets/index.html`、`assets/assets/index-BNlmSRuh.js`、`lib/arm64-v8a/libgemacast_mobile_lib.so`、`lib/arm64-v8a/libc++_shared.so`。
- Windows 端构建成功，`Audio-Go.exe` 文件版本 `3.8.0`，NSIS `DisplayVersion=3.8`。
- 全量回归 `_tools\run-full-regression.ps1 -StrictClean`：**11/11 PASS**（Prettier、ESLint 0 error/1 warning、tsc、bun 355 tests/777 expects、Vite 生产构建、cargo fmt、clippy `-D warnings`、cargo test 704 passed/3 ignored、Android aarch64 check、Gradle JVM 单测 33 passed/0 failed）；日志 `_tools\full-regression-38-strict.log`。

## 发布资产

| 文件 | 大小 | SHA256 |
| --- | --- | --- |
| `AudioGo-3.8-Setup.exe` | 4,800,484 B | `B081B1D230C597AF200618DF15C809BF7C117063AC55847B425CD0C3E6DE1678` |
| `AudioGo-3.8-portable.exe` | 11,914,240 B | `F325540B8C2CC2AAC0D6594EF735D9C328AE89E02C6BD44FEF225582D5E21B20` |
| `AudioGo-3.8-android-arm64.apk` | 19,834,952 B | `D208A6F339E470399631C6EDB634AC352EC996147189A752B1E1D339A70A5F01` |

GitHub Release：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v3.8`