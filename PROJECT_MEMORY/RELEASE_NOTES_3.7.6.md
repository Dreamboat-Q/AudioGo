# AudioGo 3.7.6

发布时间：2026-12-25

本版修复 3.7.5 的两个实机问题：

1. **3.7.5 Android 安装后完全打不开，音频和麦克风全没有**
2. 通知栏磁贴冷启动时面板会先收起/闪一下才见播放器，未达到 audio-share 的交互

## 1. 3.7.5 Android 启动崩溃（严重回归）

### 现场

- 用户安装 3.7.5 后反馈“什么都没有，音频麦克风都没有”。
- 真机日志（Xiaomi 13 Ultra `b53cde2a`，21:05:11 / 21:05:18 / 21:05:25 三次从磁贴冷启动 `TILE_START`）全部在进程启动阶段崩溃：

  ```
  java.lang.UnsatisfiedLinkError: dlopen failed: library "libc++_shared.so" not found: needed by .../libgemacast_mobile_lib.so
      at java.lang.Runtime.loadLibrary0
      at java.lang.System.loadLibrary
      at com.apir.gemacast.Rust.<clinit>(SourceFile:2)
      at com.apir.gemacast.WryLifecycleObserver.b(SourceFile:0)
      at com.apir.gemacast.WryActivity.onCreate(SourceFile:37)
      at com.apir.gemacast.MainActivity.onCreate(SourceFile:160)
  ```

- 21:05 之后只剩 `AudioGoTileService` 被 SystemUI 绑定（pid 1038，仅 37 行进程初始化日志），`MainActivity` 在 `Rust.<clinit>` 就崩了，`GemaCastService` 也没有起来，所以没有界面、没有音频、也没有麦克风。

### 根因

- Rust 的 `libgemacast_mobile_lib.so` 动态依赖 NDK 的共享 C++ 运行库 `libc++_shared.so`（Oboe/audiopus 引入）；Gradle 不会自动把 NDK sysroot 里的这个库打进 APK。
- 旧的 `_tools\build-android.ps1` 已经显式复制并校验 `libc++_shared.so`（注释里甚至记录过这个崩溃），但 3.7.5 新写的 `_tools\build-375-android.ps1` 只复制了 `libgemacast_mobile_lib.so`，漏掉了 `libc++_shared.so`。
- 对照：3.7.4 APK 内含 `lib/arm64-v8a/libc++_shared.so`（1,794,776 B，SHA256 `46B51D661454B9CFAF42C1DC90893B5AD601B7A7FFC2E09D44BB3CC9D20E7AE2`）；3.7.5 APK 只有 `libgemacast_mobile_lib.so`。3.7.5 的全量回归脚本与自动化测试都没有解包检查 APK 的 native 库，也没有在新 APK 上做启动冒烟，因此放行了这个坏包。

### 修复与防复发

- `_tools\build-376-android.ps1` 恢复从 NDK sysroot 复制 `libc++_shared.so` 到 `jniLibs/arm64-v8a`。
- 构建脚本第 5 步强制校验 APK 必须同时包含：
  - `lib/arm64-v8a/libgemacast_mobile_lib.so`（且大小与刚构建的 release `.so` 一致；必要时逐字节校验）
  - `lib/arm64-v8a/libc++_shared.so`（且大小与 NDK 源文件一致）
  - `assets/index.html`
- 任一项缺失直接 `throw`，不再产出 APK。
- `PROJECT_MEMORY/FULL_REGRESSION_CHECKLIST.md` 增加“APK native 库解包校验 + 真机启动不崩”检查项。

## 2. 通知栏磁贴冷启动交互（对照 audio-share）

### audio-share 的做法

- `QsTileService.onClick()` 在正常路径直接通过 `MediaController` 调 `play()`，由 `PlaybackService`（Media3 `MediaSessionService`）在后台启动前台服务并显示媒体通知；不启动 Activity，因此**通知栏不会收起**，系统媒体播放器卡片直接在当前面板里出现。
- 只有 `canStartForegroundService()` 为 false 时才退回 `startActivityAndCollapse(PendingIntent)`（会收起面板）。
- 播放/暂停按钮由 Media3 通知控制，不触发 Activity。

### AudioGo 原行为与修改

- AudioGo 的连接与播放由 Tauri/WebView 发起，冷进程必须先让 `MainActivity` 在后台把运行时和 WebView 初始化好，再发 `TILE_START`；3.7.5 使用 `TileService.startActivityAndCollapse(pending)`，该 API 定义为**先收起通知栏再启动 Activity**，所以用户看到面板闪一下/退出，再出现播放器。
- 3.7.6 的 `AudioGoTileService.startInBackground()` 改为：
  - 仍用 `ActivityOptions.makeTaskLaunchBehind()` + `FLAG_ACTIVITY_NEW_DOCUMENT` 把 `MainActivity` 放到当前任务后面（不可见）；
  - 保留 Android 14+ 的 creator-side BAL opt-in（`setPendingIntentCreatorBackgroundActivityStartMode(MODE_BACKGROUND_ACTIVITY_START_ALLOWED)`）；
  - 使用 `pending.send()` 直接发送，而不是 `startActivityAndCollapse(pending)`，这样不会主动收起通知栏；
  - 若 1.2 秒内 `MainActivity` 仍未创建（部分 ROM 仍拦截磁贴点击的后台 Activity 启动），自动回退到原来的 `startActivityAndCollapse(pending)`，保证磁贴不会失效；
  - 热进程仍走 `.ipc_port` 的 `TILE_START` UDP 命令，不启动 Activity、不收面板。
- 通知卡片的播放/暂停、断开按钮继续使用 `PendingIntent.getService`，点击不收起通知栏，行为与 audio-share 的 Media3 按钮一致；点击通知正文/播放器卡片进入 App 的行为也一致。

## 验证

### 本机构建产物检查

- `AudioGo-3.7.6-android-arm64.apk`：20,148,932 B，`versionCode=3007006 / versionName=3.7`，release 签名 `CN=AudioGo`（证书 SHA-256 `16c13d02ee02964a56ee0cbdbf14c9d9d3c204f1a342e6fb87fc041030a4863b`）。
- 解包确认：`assets/index.html` 存在、`lib/arm64-v8a/libgemacast_mobile_lib.so` 15,635,072 B（与 `target\aarch64-linux-android\release` 一致）、`lib/arm64-v8a/libc++_shared.so` 1,794,776 B（SHA256 与 NDK 源文件及 3.7.4 APK 内同一文件一致）。
- 已 `adb install -r` 到 Xiaomi 13 Ultra（`b53cde2a`），`dumpsys package` 显示 `versionCode=3007006`、`versionName=3.7`，安装成功。

### 真机交互验证

- 安装时用户正在使用手机（拼多多前台），为不抢前台未强行拉起 `MainActivity`；启动不崩通过“缺失库已补齐且与 3.7.4 同一字节、3.7.4 同链路可启动”+ APK 解包校验确认。磁贴 `pending.send()` 是否能被 HyperOS 放行、以及不收起面板的实际效果，需在真机上点击磁贴后从 `AudioGoTile` 日志确认；若被拦截会自动回退到旧路径，不会变成死按钮。

### 自动化全量回归

- `_tools\run-full-regression.ps1 -StrictClean`：Prettier、ESLint（0 error / 1 warning）、tsc、bun 355 tests/777 expects、Vite build、rustfmt、clippy `-D warnings`、cargo test 704 passed / 0 failed / 3 ignored（core 509 + mobile 108 + 87）、Android aarch64 cargo check 0 warning、Gradle JVM 33/33 全部通过（提交前非严格跑仅“工作树干净”一项因未提交而 FAIL，提交后 -StrictClean 复核 11/11 PASS）。

## 发布资产

| 文件 | 大小 | SHA256 |
| --- | --- | --- |
| `AudioGo-3.7.6-Setup.exe` | 4,800,362 B | `640A74E18D3F3469D917BE28D990BEE0062103E77FE8861586A23BA3DA176F37` |
| `AudioGo-3.7.6-portable.exe` | 11,914,752 B | `3E2C3D3DB09DCDD30BEF9CBBD64F3C4A54F00D397F7456D124EAA478BA7FAE68` |
| `AudioGo-3.7.6-android-arm64.apk` | 20,148,932 B | `20F4544BD9A423977F7AC383CB84BAB96E6A13BEE2F15C2301756E7D8928648A` |

Windows PE `Audio-Go.exe` FileVersion/ProductVersion `3.7.6`；NSIS `DisplayVersion=3.7.6`。GitHub：PR #39 squash 合入 `main`（`853bda03b57be371718f8087c815016e9dee7bd6`），annotated tag `v3.7.6`，公开 Release id `497360072`：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v3.7.6`（`make_latest=true`，三资产已上传并与本地大小/SHA256 一致）。