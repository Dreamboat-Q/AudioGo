# AudioGo 4.0 发布说明

发布日期：2026-12-28

> 大版本：手机→电脑麦克风通道加入会话令牌鉴权，清理双端历史死代码，修复安装器开始屏幕快捷方式与 Android 模拟器验收脚本，对外版本号统一为两位 `4.0`。

## 安全与协议

- **手机麦克风通道鉴权**：PC `reverse_mic_server`（TCP `17878`）不再接受任意局域网连接。手机连上后必须先发送当前控制会话令牌帧 `AGOMIC1\n<64 位小写 hex 令牌>\n`；PC 用实时 `SessionAuthorizer` 校验通过并回 `AGOOK1\n` 后才接收 PCM、写入 VB-CABLE 或替换已在线手机。无令牌、畸形帧、错误/过期令牌立即关闭并记录警告，不触碰当前音频串流、不打开虚拟麦克风、不顶掉在线手机。
- **令牌下发与轮转**：手机 Rust 在每次控制/音频会话建立成功后，通过 `saveMicrophoneToken` 把该会话令牌持久化到 Android SharedPreferences；手动麦克风和自动待命麦克风共用。PC 重启/重连轮转令牌后，手机 800 ms 重试会在新控制会话写入新令牌后自动重新握手。
- **双端同版**：这是麦克风通道协议升级，手机和电脑都需升级到 4.0 才能使用手机麦克风。旧版 3.11 手机连 4.0 电脑会被拒绝（实测 3.11 手机旧流程每约 520 ms 连接一次，PC 日志均为 `malformed authentication frame`，已在线音频不受影响）。

## 清理与优化

- **PC 旧 updater 死代码**：删除托盘更新菜单、`CheckForUpdates` 命令和事件、`gemacast-pc/src/updater.rs`、`gemacast-core/src/updater/{checker,downloader,manifest,retry}.rs` 及 `reqwest`/`semver`/`futures-util`/`open` 等不再使用的依赖；保留启动时清理 `%TEMP%\gemacast-update` 旧文件的 `cleanup_stale_update_files()`。释放版 exe 从约 11.9 MB 降到 8.5 MB，托盘关于项显示两位 `4.0`。
- **Android 不可达温启动分支**：删除 `BootReceiver` 中 `hasInstance && portFile.exists()` 的旧 UDP 温启动分支及不再使用的 import，只保留冷启动恢复路径。
- **安装器快捷方式与开始屏幕固定**：NSIS 明确 `SetShellVarContext current`，固定把快捷方式建到当前用户开始菜单（`%APPDATA%\Microsoft\Windows\Start Menu\Programs\AudioGo\AudioGo.lnk`），显式指定目标、图标与工作目录；升级时若快捷方式已存在则保留原 `.lnk` 不重写，避免破坏 Windows 开始屏幕固定的身份；诊断日志记录实际 `SMPROGRAMS` 路径。
- **Android 模拟器验收脚本**：`SYNC_STOPPED` 后按 1.4.0+ 的常驻媒体会话语义检查释放多播锁并进入 `dormant`，不再错误要求前台服务退出；`enterDormant()` 在 DEBUG 下补一条 `SERVICE phase=STOPPED held=false` 日志。
- **发版流程**：禁用会在 main 分支自动创建三位 SemVer tag / release PR 的 release-please 与自动 tag 工作流；公众版本固定两位（如 `v4.0`），由本地发布脚本建 annotated tag 与 GitHub Release。

## 验证

- **全量回归** `_tools\run-full-regression.ps1`：**11/11 PASS**（Prettier、ESLint 0 error/1 既有 warning、tsc、bun 355 tests/777 expects、Vite 生产构建、cargo fmt、clippy `-D warnings`、cargo test **699 passed/3 ignored**（含新增 reverse_mic 鉴权与托盘版本单测，删除了旧 updater 单测）、Android aarch64 cargo check、Gradle JVM **36 passed/0 failed**，含新增 `MicrophoneHandshakeTest`）。
- **Windows 端**：`AudioGo-4.0-Setup.exe /S` 静默覆盖安装退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.0.0`，注册表 `DisplayVersion=4.0`；安装后进程重启 `AudioSend` 持续 **200 packets/s**、`send_errors=0`、`expired_recv_frames=0`，单条 `Started inaudible Audio-Go render-session keepalive`。
- **开始屏幕固定**：4.0 覆盖安装前后快捷方式均为 `%APPDATA%\Microsoft\Windows\Start Menu\Programs\AudioGo\AudioGo.lnk`（目标 `C:\Program Files\Audio-Go\Audio-Go.exe`，工作目录 `C:\Program Files\Audio-Go`）；Shell verb 在安装后仍为“从开始屏幕取消固定(&P)”，固定图标保留。
- **Android 端（Xiaomi 13 Ultra `b53cde2a`）**：`adb install -r` 覆盖安装成功，`versionName=4.0 / versionCode=4000000`；方向锁保持 `accelerometer_rotation=0 / user_rotation=0 / cmd window user-rotation lock 0`；HOME 退后台后 `isForeground=true`、`foregroundServiceType=0x82`（mediaPlayback+microphone），音频串流正常。
- **手机麦克风鉴权真机验证**：4.0 手机覆盖安装并重连后，触发 CABLE Output 占用 → PC 日志 `[ReverseMic] Authenticated microphone client` / `Android microphone connected`（首次 09:38:27Z，3 秒后释放）；重启 PC 进程轮转令牌 → 手机自动重连，再次触发占用在 09:38:56Z 重新认证成功；另发 64 位 `a` 错误令牌被拒 `invalid or expired session token`，同时 `AudioSend` 200 packets/s 不掉线、17878 无残留连接。
- **未在本机执行项**：Android API 31/36 emulator 验收脚本已改，由 GitHub Actions 的 emulator job 跑；本机未启动 emulator。

## 发布资产

| 文件 | 大小 | SHA256 |
| --- | --- | --- |
| `AudioGo-4.0-Setup.exe` | 3,560,751 B | `83F1B657B95FC62080A99804DFC7759DAC1DD6702AC1D84A15E73A801188EC7D` |
| `AudioGo-4.0-portable.exe` | 8,898,048 B | `1BA2C35EDCFBD2B9FD015ADC2E5F74A9254CAB1B376642E27C88ABFEE5A62B38` |
| `AudioGo-4.0-android-arm64.apk` | 19,653,224 B | `5F5C8CC8993838FA169B1D561C41CF717AC58EC8806F148F2C57E68CA83EE054` |

`AudioGo-4.0-portable.exe` 与已安装的 `C:\Program Files\Audio-Go\Audio-Go.exe` SHA256 完全一致。

GitHub Release：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.0`

## 已知边界

- 手机麦克风通道现在是“控制会话令牌鉴权”，不是独立密钥或端到端加密；同一局域网内拿到有效令牌的设备仍可连接，符合当前可信局域网模型。
- 4.0 与 3.11 在手机麦克风通道不兼容；音频播放通道和其余控制协议不受影响。