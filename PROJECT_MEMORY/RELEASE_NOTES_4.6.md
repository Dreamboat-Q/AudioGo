# AudioGo 4.6 发布说明

发布日期：2026-12-30

> 安卓端基础重构版：不改变协议和交互，把自动麦克风、提示音、媒体静音所有权和 UDP 发现监听从两个巨型类里拆出来，状态收口为单一所有者 + 不可变快照，并为关键转换补齐回归单测。电脑端保持 4.5 的音频线程优先级与异步日志修复不倒退。协议与 4.5 兼容，可混连。

## 这次为什么重构

- 4.5 之前一周连发 16 个版本，反复“修一个、坏另一个”的根因不是单点 bug，而是共享状态散落在 `GemaCastService`（3,538 行）和 `MicrophoneCapture`（2,281 行）两个巨类里：几十个 `@Volatile` 布尔、多线程/Handler/Executor 各自直接改状态，单测覆盖不到真实交错。
- 这版先把最容易互相踩的状态拆开、各归一个所有者，用不可变快照和纯转换测试锁住行为，不再往旧地基上按症状打补丁。

## 改动

- **提示音独立（`MicrophoneCuePlayer.kt`）**：提示音 PCM 合成、AudioTrack 生命周期与“每会话只响一次”门控从 `MicrophoneCapture` 拆出；采集只注入采集就绪、已被取代、内置扬声器、蓝牙提示已播四个事实。
- **媒体静音单一所有者（`MicrophoneMediaVolume.kt`）**：进程级媒体音量静音/恢复、代次保护、A2DP 恢复 hold、SCO 强制静音收口到一个类；删除无人调用的死代码 `ensureMediaAudibleForCue()`。
- **自动麦克风状态机（`AutoMicCoordinator.kt` + `AutoMicState.kt`）**：`enabled/armed/pcDemand/autoStarted/suppressed`、UDP 监听、450 ms demand 超时、启动重试（120 ms）、手动停止后的 900 ms 抑制窗口、服务销毁全部由协调器单点管理；状态变更通过纯转换函数计算并发布不可变快照，`MainActivity` 只读快照。
- **发现监听独立（`AutoMicDemandListener.kt`）**：UDP socket/线程/beacon 解析与配对过滤/停机所有权收口，避免旧线程误关新 socket。
- **体量**：`GemaCastService.kt` 3,538 → 3,310 行（-228），`MicrophoneCapture.kt` 2,281 → 1,637 行（-644）。
- **版本与兼容性**：内部 `4.6.0`，对外两位 `4.6`；仅 Android 端内部结构重构，PC 端代码与 4.5 相同，信令/音频/麦克风协议无变化，可与 4.5 混连。

## 验证

- **Gradle JVM 单测**：**63 tests / 0 failed / 0 skipped**；新增 `MicrophoneCuePlayerTest` 3 项、`AutoMicDemandListenerTest` 2 项、`AutoMicStateTest` 5 项。
- **全量回归**：**11/11 PASS** —— Prettier；ESLint 0 error/1 个既有 warning；TypeScript `tsc --noEmit`；bun **355 tests / 777 expects**；Vite 生产构建；cargo fmt；clippy `-D warnings`；cargo test **701 passed / 0 failed / 3 ignored**；Android aarch64 cargo check；Gradle JVM **63 passed / 0 failed**。
- **Windows 端**：`AudioGo-4.6-Setup.exe /S` 退出码 0，静默覆盖安装；`C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.6.0`，SHA256 与 `AudioGo-4.6-portable.exe` 一致；启动后自动 `PriorityClass=AboveNormal`，`[AudioSend] Window` 稳定 200 packets/s、`expired_recv_frames=0`、`max_queue_depth=0`。
- **Android 端（Xiaomi 13 Ultra `b53cde2a`）**：4.6 arm64 release APK 构建成功，含 `assets/index.html`、`libgemacast_mobile_lib.so`、`libc++_shared.so`；`aapt2` 校验 `versionName=4.6 / versionCode=4006000`，`apksigner` 校验 `CN=AudioGo` 发布签名；`adb install -r` 覆盖安装成功，启动后 `GemaCastService` 前台运行、`GemaCastSession` `PLAYING`，媒体键暂停/恢复一轮状态正确，`[AudioReceive]` 约 200–202 datagrams/s、`observed_sequence_missing=0`、`loss=0%`、`window_queue_drops=0`；按 HOME 退到后台后服务与连接保持，无 `FATAL EXCEPTION`/`UnsatisfiedLinkError`。
- **兼容性**：4.6 PC 与 4.5 手机（以及覆盖安装后的 4.6 手机）连接与收包正常，协议无变化。

## 发布资产

| 文件                            | 大小         | SHA256                                                             |
| ------------------------------- | ------------ | ------------------------------------------------------------------ |
| `AudioGo-4.6-Setup.exe`         | 3,576,623 B  | `B330E0A7A3D93340C3BEA0B2D99D669E83017ED58484435D4FC93701C65E399A` |
| `AudioGo-4.6-portable.exe`      | 8,933,376 B  | `C9354FFBD685BA58BB58C99DACD35505E9F4B34063BFC0CCB638787BBC1FBA82` |
| `AudioGo-4.6-android-arm64.apk` | 19,657,192 B | `883CBB22D6671CB1A48E419AED65BF019F154027961B52CB55153FEAADC4095C` |

GitHub：PR #59（CI Validation 全绿后 squash 合并 main `c6f756e21d6e428309f6eb8e708522a7be7953bc`）；annotated tag `v4.6`（tag object `fc499af475115bdd337943722e9eac8e797e579a`）；Release id `503503217`：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.6`（latest，draft=false，prerelease=false，三资产 API digest 与本地 SHA256 一致）。