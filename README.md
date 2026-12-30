# AudioGo

<div align="center">

<img src="assets/logo_transparent.svg" width="360" alt="AudioGo logo" />

**低延迟 Windows → Android 局域网音频串流，并支持手机麦克风 → 电脑虚拟麦克风。**

[简体中文](#简体中文) · [English](#english)

[Windows + Android](#支持的平台) · [当前功能](#当前功能范围) · [安装](#安装与使用) · [架构](ARCHITECTURE.md) · [贡献](CONTRIBUTING.md)

</div>

## 简体中文

AudioGo 通过同一个 Wi-Fi 或局域网，把 Windows 电脑的桌面音频低延迟传到 Android 手机，也可以把手机麦克风反向传回电脑，写入 VB-CABLE 虚拟声卡作为电脑麦克风使用。

### 项目状态

**当前正式版本为 [v4.7](https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.7)。** 每个 GitHub Release 提供 Windows 安装程序、Windows 便携版和 Android ARM64 APK。

### 支持的平台

| 角色 | 支持目标 |
| --- | --- |
| 电脑端 | Windows 10 或更新版本，x64 桌面 |
| 手机端 | Android 8.0 或更新版本（API 26+），ARM64 |

macOS、Linux、iOS 和其他平台不属于本项目交付范围。

### 当前功能范围

- 采集 Windows 桌面混音，或单独采集某个应用程序的音频，通过 Wi-Fi / 局域网 UDP 串流到一台或多台 Android 手机。**v1.4.3 起桌面回环采集每 500 ms 跟踪系统默认播放设备；默认输出切换或临时虚拟音频设备消失时自动重绑到新设备，不踢掉已连接的手机。**
- 每台手机有独立的播放、音源、码率和缓冲设置；支持 Opus 或未压缩 PCM、自适应抖动缓冲、丢包隐藏、断线/重启/换 Wi-Fi 自动恢复、音量匹配与手机独立增益（-20..+20 dB）。
- 首次配对使用六位数验证码，控制通道使用经过身份验证的 TLS 连接；通过 mDNS + UDP 自动发现局域网电脑并自动重连。手动输入 IP 只是备用方式。
- 通知栏磁贴后台启动/停止、锁屏媒体键与眼镜双击播放/暂停、离开 Wi-Fi 自动休眠与回来续播。v3.7.3 起界面退到后台、WebView 被系统回收时，媒体键与通知栏的播放/暂停/断开也在服务内立即生效并可再次恢复；v3.7.4 补齐音频焦点状态机（手动暂停不误恢复、瞬断结束只恢复自己暂停的播放、暂停即释放焦点不被其他 App 误断开）、媒体命令严格按顺序执行，以及后端恢复失败时自动回滚暂停面板；v3.7.5 修复通知铃声等短系统声音导致的永久音频焦点丢失：不再断开会话，而是暂停输出、等待铃声结束（2 秒铃声实测约 2.02 秒）后自动重新获取焦点并恢复播放，持续 12 秒以上的真正音乐抢占则保持暂停不互抢；v3.7.6 补回 3.7.5 Android 包漏打的 `libc++_shared.so`（缺库会导致启动即崩、无界面/无音频/无麦克风），并让通知栏磁贴冷启动不再先收起面板（对照 audio-share；ROM 拦截后台启动时 1.2 秒后自动兜底）；v3.8 修复 3.7.6 漏加 `custom-protocol` 导致 WebView 加载 `http://localhost:1420/` 的白屏问题，修复 `BootReceiver` 在覆盖安装或重启后首次点开时误触发后台恢复、把界面立即切回桌面的问题，并改为对外只用两位版本号（3.8）；v3.9 修复麦克风清理/输出路由重启时旧音频轨的 `stopOutput` 异步晚到、A2DP 输出补丁未重建导致眼镜无声的问题（替换旧会话时等待 450 ms 让旧轨彻底释放后再打开新轨）；v3.10 修复自动麦克风采集蓝牙眼镜时系统把正在播放的 AudioGo 改路由到通话窄带 SCO、整段麦克风使用期间声音断断续续/像过度降噪的问题（进入通信模式前先关闭原生输出硬闸，停麦清理完成后再打开）；v3.11 修复 Windows 重复启动音频会话保活导致混音器出现重复 AudioGo 会话、自动麦 UDP 监听快速重绑时旧线程误关新 socket、空主机名清空已保存的自动待命端点，以及服务销毁后异步 A2DP/麦克风回调再提交输出硬闸任务可能崩溃的问题；同时移除无入口的旧 APK 自更新代码与安装权限；v4.0 为手机→电脑麦克风 TCP `17878` 增加基于当前控制会话令牌的握手鉴权（无令牌/过期令牌直接拒绝，不会顶掉已连接手机或打开虚拟麦克风），清理 PC 端无入口的旧 updater 死代码和 `BootReceiver` 不可达的温启动分支，修正安装器开始菜单快捷方式路径并统一对外两位版本号 4.0。新旧手机/电脑需同为 4.0 才能使用手机麦克风；v4.1 将手机→电脑麦克风的鉴权握手提前到 AudioRecord 启动之前，避免握手延迟挤占开麦启动时序（4.0 与 4.1 协议兼容，可混用），同时把崩溃日志里的版本号统一为两位公开版本；v4.2 修复语音结束后偶发无声：PC 的 micDemand 信标加入 `epoch`/`seq` 且在已知手机时只发单播，手机过滤重复/乱序的旧 `in_use=true` 包并在上一轮蓝牙清理释放通信模式前延迟新采集，不再误取消 A2DP 恢复；媒体音量恢复在 4 秒窗口内抵抗 HyperOS 语音退出把 `STREAM_MUSIC` 重置到 30；PC 设备看门狗超时从 15 秒放宽到 30 秒，避免开麦期间 2.4 GHz Wi-Fi 与 SCO 抖动把手机误判离线、吊销会话并造成一串 401；v4.3 修复通知栏与媒体播放器交互：通知更新不再重复调用 `startForeground` 并去除暂停态 15 秒轮询与亮屏重发，点击通知按钮时面板不再收起；媒体播放器卡片可划掉且会真正断开并退出 AudioGo（只作用于 AudioGo 自己持有的卡片）；暂停/待命时不再自动重发播放状态抢占媒体面板，暂停的音乐 App 继续保有自己的播放器卡片；v4.5 补齐真机实测：暂停时若其他音乐 App 正在播放则主动撤下 AudioGo 的 MediaStyle 播放器卡片（保留普通通知、按钮、连接与眼镜双击），音乐暂停后自动把媒体键路由切回 AudioGo，划掉当前占卡的 App 只结束该 App，展开的通知栏点播放/暂停不再缩放；v4.5 让电脑端在重负载下保持顺滑：WASAPI 采集线程注册 MMCSS `Audio` 高优先级（失败退回 `TIME_CRITICAL`），日志改为有界队列异步落盘，并把进程调到 `AboveNormal`，避免日志读写或桌面繁忙时拖住实时音频路径导致过期帧与手机补帧；v4.6.2 修复 4.6 自动麦克风 UDP 监听在 `DatagramSocket.apply` 中误取未绑定端口的 `-1` 导致监听线程启动即退出（麦克风采集与提示音都不触发，音频播放正常），并新增真实绑定 UDP 端口收包的回归测试；v4.6.2 修复电脑重启或电脑端 AudioGo 重启时手机自动暂停的问题：仅在 Wi-Fi 断开时才进入暂停/休眠，电脑暂时不可达时手机保持播放面板与唤醒/组播锁并显示“正在自动重连…”，电脑回来后（即使锁屏）自动恢复串流；v4.7 修复暂停后 AudioGo 播放器卡片被误判为“其他媒体”而退化成普通小通知的问题：暂停接管稳定期 + 持续确认其他 App 真正在播才让出媒体卡片，单独暂停时保留 MediaStyle 暂停卡片，点卡片/通知会回到主界面并自动恢复重连（播放键同样可恢复），同时所有对外版本号（设置页、托盘、卸载项、Release/文件名）统一为两位如 4.7；v4.7 还加严自动麦结束后的蓝牙恢复条件：必须确认 SCO 通话通道真正退出才重建 A2DP 输出/放行声音，避免残留 SCO 把播放绑回窄带造成“人声清楚、背景音一卡一卡”。
- **手机麦克风 → 电脑**（v1.4.0 新增，v1.4.2 无感自动模式，v1.4.7 全自动眼镜麦优先，v3.0 收敛电平控制，v3.7.1 停麦输出硬闸与快速恢复，v3.7.2 后台麦克风前台类型保持、过夜播放器卡片夺回与眼镜 HFP 抖动过滤）：48 kHz 单声道 PCM16，经带会话令牌握手的 TCP `17878` 发到电脑，写入 VB-CABLE 的 `CABLE Input`。手机端不显示增益/降噪/输入源等开关；固定清晰度 EQ 加单级慢速电平控制（目标 -22 dBFS、-3 dBFS 限幅），不再依赖会漂移的持久化增益学习。**默认优先使用蓝牙眼镜/耳机麦克风**；摘掉眼镜或蓝牙断开时自动回退到手机内置麦克风。蓝牙 HFP 与 A2DP 高清播放不能同时工作，所以开麦期间系统会切到通话通道；停麦后主动重连 A2DP 并重建输出，路由切换期间由播放链路硬闸把音频静音，确认 A2DP 恢复后才放行，所以不会从手机扬声器漏出约半秒声音。开始/结束有轻提示音，提示音在录音开始前播放，不会被当成说话内容发给电脑。首次蓝牙握手实测约 1–1.6 秒。电脑端虚拟麦克风保持打开，并在 CABLE Input 失效时自动重开。
- **麦克风自动/无感模式**：始终全自动，不需要设置。电脑上的微信、QQ、输入法语音输入或会议软件开始占用 `CABLE Output` 时，电脑每 50 ms 检测一次并通过局域网 UDP 信标通知手机，手机立即启动采集；电脑释放麦克风后立即发送停止信标（重复三次防丢包）并自动停止，手机端另有 450 ms 兜底超时。自动待命服务常驻，平时不打开录音。

#### 网络连接要求

电脑和手机需要连接到彼此可访问的同一个 Wi-Fi / 局域网；两者都连同一个手机热点也可以。音频数据本身通过 Wi-Fi / 局域网 UDP/TCP 传输。

**不支持 USB 数据线、ADB、USB 网络共享/RNDIS 或以太网共享等有线传输路径。**

访客网络、无线终端隔离、VPN 路由或防火墙规则可能阻止自动发现；此时可临时手动输入电脑 IP。

### 安装与使用

- Windows：下载 `AudioGo-4.7-Setup.exe` 覆盖安装，或使用 `AudioGo-4.7-portable.exe` 绿色版。
- Android：下载 `AudioGo-4.7-android-arm64.apk` 覆盖安装（同一发布签名）。
- 使用手机麦克风功能前，先在 Windows 上安装免费的 VB-CABLE 虚拟声卡，并在需要麦克风的软件里选择 `CABLE Output (VB-Audio Virtual Cable)` 作为输入设备。
- 自动麦克风模式下，手机端会保留一条“自动待命”通知；电脑上的软件真正打开 `CABLE Output` 时才开始录音，用完自动停止。

### 自动模式耗电

- 自动待命：只监听 UDP `17879` 心跳、不发音频、不打开麦克风，按同类后台前台服务估算耗电约 0.2–0.5%/小时（4 小时约 1–2%）。
- 语音采集：只在电脑有软件使用虚拟麦克风时进入，与手动开启手机麦克风相同（48 kHz PCM + Wi-Fi/TCP），预计增加 0.8–1.5%/小时；默认使用蓝牙眼镜麦时会占用 HFP 通话通道并临时静音手机媒体，停止后释放并恢复播放。电脑不用语音时不会消耗这部分电量。

### 音频与延迟

正式音频链路统一为 48 kHz，播放帧长 10 ms；界面显示的延迟是部分链路估算，不是经过校准的声学往返实测。UDP 音频数据包未加密，控制通道使用 TLS 和设备身份验证，请在可信的 Wi-Fi / 局域网中使用。

### 项目文档

| 文档 | 内容 |
| --- | --- |
| [架构说明](ARCHITECTURE.md) | 音频采集、传输、播放、数据包格式和组件边界 |
| [贡献指南](CONTRIBUTING.md) | 工具链、构建命令和验证方式 |
| [开发约束](CLAUDE.md) | 产品边界和工程规则 |
| [项目路线图](docs/PROJECT_ROADMAP.md) | 工作项及验收标准 |
| [项目记忆入口](PROJECT_MEMORY/START_HERE.md) | 项目恢复入口和最新工程交接记录 |
| [手机麦克风说明](docs/PHONE_MICROPHONE.md) | 反向麦克风协议、处理链与本地应用优先逻辑 |
| [第三方许可说明](THIRD_PARTY_NOTICES.md) | 依赖许可证和版权归属 |

### 许可证

本项目采用 [GPL-3.0-or-later](LICENSE)。第三方依赖及其许可证信息见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

---

## English

AudioGo streams Windows desktop audio to an Android phone over a shared Wi-Fi or local network, and can also stream the phone microphone back to Windows as a virtual microphone via VB-CABLE.

### Project status

**The current public release is [v4.7](https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.7).** Each GitHub Release provides a Windows installer, a Windows portable executable and an Android ARM64 APK.

### Supported platforms

| Side | Supported target |
| --- | --- |
| PC | Windows 10 or newer, x64 desktop |
| Phone | Android 8.0 or newer (API 26+), ARM64 |

macOS, Linux, iOS and other platforms are not delivery targets.

### What is in scope

- Capture the Windows desktop mix or an individual application and stream it to one or more Android phones over Wi-Fi / LAN UDP.
- Per-phone playback, source, bitrate and buffer settings; Opus or uncompressed PCM, adaptive jitter buffering, packet-loss concealment, automatic recovery after disconnects/reboots/Wi-Fi changes, volume matching and independent phone gain.
- Six-digit initial pairing, authenticated TLS control traffic, mDNS + UDP LAN discovery and silent reconnection. Manual IP entry is only a fallback.
- Quick-settings tile start/stop in the background, lockscreen/glasses media keys, Wi-Fi leave sleep and automatic resume on return. Since v3.7.3, media-key and notification play/pause/disconnect actions also apply immediately inside the service and can resume again when the UI has been reclaimed and no WebView is available. v3.7.4 adds a proper audio-focus state machine (a manual pause is never auto-resumed, transient interruptions only resume streams they paused, pausing releases focus so another app cannot disconnect the dormant session), strictly ordered media commands, and automatic rollback of the panel when a backend resume fails. v3.7.5 fixes disconnects caused by short notification/ringtone sounds that request permanent audio focus: the stream is no longer torn down; playback pauses, waits for the sound to finish (about 2.02 s for a 2 s ringtone in device testing), then re-acquires focus and resumes automatically, while real music playback that holds focus for more than 12 s leaves AudioGo paused without a focus tug-of-war. v3.7.6 restores `libc++_shared.so` missing from the 3.7.5 Android package (which made every launch crash with no UI, audio or microphone) and keeps the Quick Settings shade open on a cold tile start like audio-share, with a 1.2 s fallback when a ROM blocks background activity starts; v3.8 fixes the 3.7.6 white screen caused by a missing `custom-protocol` feature (WebView requested `http://localhost:1420/`), stops `BootReceiver` from restoring in the background and hiding the UI when the app is opened for the first time after an in-place update or reboot, and uses two-part public versions from now on (3.8); v3.9 fixes silent A2DP playback after microphone cleanup or output-route restarts by waiting 450 ms for the previous output track's asynchronous AudioFlinger `stopOutput` before opening the replacement track, so AudioPolicy rebuilds the Bluetooth audio patch; v3.10 fixes garbled, over-denoised audio while the automatic microphone captures from Bluetooth glasses, where Android rerouted AudioGo's active output track to narrowband call SCO; the native output hard gate now closes before the app enters communication mode and reopens only after microphone cleanup rebuilds the A2DP stream; v3.11 removes the duplicate Windows render-session keepalive that created a second AudioGo mixer entry, fixes a rapid auto-microphone UDP listener rebind race, preserves the saved auto-standby endpoint when discovery has no host yet, guards late microphone/A2DP callbacks after service destruction, and drops the unused APK self-updater and install-packages permission; v4.0 authenticates the phone-to-PC microphone TCP `17878` channel with the live control-session token (connections without a valid token are rejected without replacing the active phone or opening the virtual microphone), removes the dead PC updater code and the unreachable warm-restore branch in `BootReceiver`, fixes the installer Start Menu shortcut context, and keeps public versions two-part (4.0). Phone and PC must both be 4.0 for microphone streaming; v4.1 moves the phone-to-PC microphone authentication handshake ahead of AudioRecord start so it no longer delays the start of capture (4.0 and 4.1 share the same microphone protocol and interoperate), and shows the two-part public version in crash logs as well; v4.2 fixes silent playback after voice input: PC `micDemand` beacons carry `epoch`/`seq` and use unicast only once a phone is known, the phone drops duplicate/reordered stale `in_use=true` packets and briefly defers a new capture until the previous Bluetooth cleanup has left communication mode so it no longer cancels A2DP recovery, media-volume restore resists HyperOS resetting `STREAM_MUSIC` to index 30 within a 4 s window, and the PC device watchdog timeout is relaxed from 15 s to 30 s so a 2.4 GHz Wi-Fi/SCO gap during capture does not evict the phone, revoke its session and trigger 401 reconnect loops; v4.3 fixes notification and system media-player interaction: notification updates no longer call `startForeground` again on every play/pause, the paused-state 15 s repost watchdog and unlock republish are removed so tapping a notification button no longer collapses the shade; the media card can be swiped away and really disconnects and exits AudioGo (only when AudioGo owns the card), and a paused/dormant AudioGo never republishes its state automatically, so a paused music app keeps its own player card; v4.5 finishes the real-device behavior: when paused while another music app is playing, AudioGo drops its MediaStyle player card (keeping its ordinary notification, actions, session and glasses double-tap), reclaims media-key routing back to AudioGo once the music pauses, only lets the app that owns the card be dismissed from the shade, and keeps the expanded notification shade open when play/pause is tapped; v4.5 keeps PC playback smooth under load by registering the WASAPI capture thread with MMCSS `Audio` (falling back to `TIME_CRITICAL`), moving `audiogo.log` to a bounded asynchronous writer queue, and running the process at `AboveNormal`, so log I/O or a busy desktop cannot stall the real-time sender and cause expired frames and phone-side concealment; v4.6.2 fixes the 4.6 automatic-microphone UDP listener reading the unbound `-1` port from `DatagramSocket.port` inside `apply` (which killed the listener thread at startup, so neither microphone capture nor cue tones triggered while played audio stayed normal), and adds a regression test that actually binds a UDP port and receives a demand packet; v4.6.2 stops the phone from auto-pausing when the PC reboots or restarts AudioGo: only leaving Wi-Fi enters paused/dormant, while a PC-only outage keeps the phone's playback panel and wake/multicast locks hot, shows reconnecting, and resumes automatically when the PC returns even with the screen off; v4.7 fixes paused AudioGo mistakenly treating its own settling audio as another media app and dropping its MediaStyle player card: it now keeps the paused player card unless another app's playback stays active through a settle + confirmation window, tapping the card/notification opens the UI and resumes/reconnects like audio-share, and every public version label (settings, tray, uninstall entry, release/assets) stays two-part such as 4.7.
- **Phone microphone to PC** (v1.4.0; automatic mode in v1.4.2; glasses-mic-first in v1.4.7; fixed single-level control in v3.0; output hard gate and faster recovery in v3.7.1; background microphone FGS hold, overnight media-panel reclaim and glasses HFP route-jitter filtering in v3.7.2): 48 kHz mono PCM16 over session-token-authenticated TCP `17878`, written to VB-CABLE `CABLE Input`. There are no gain/noise/source knobs on the phone; a fixed clarity EQ and a single slow level controller (target -22 dBFS, -3 dBFS limiter) replace drifting learned gains. It prefers the **Bluetooth glasses/headset microphone** and falls back to the phone's built-in mic when the glasses are off or disconnected. Because HFP and high-quality A2DP cannot run together, capture switches the system to the call route; after stopping, AudioGo reconnects A2DP and rebuilds output while a playback-side hard gate silences the stream until A2DP is verified, so no half-second leak comes out of the phone speaker. Short start/stop cue tones play around capture and are never sent to the PC. The first Bluetooth handshake takes ~1–1.6 s. The Windows virtual mic stays open and automatically reopens if the CABLE Input stream becomes unavailable.

#### Connection requirements

Both devices must be on the same reachable Wi-Fi / LAN (a phone hotspot works when both join it). Audio is carried over Wi-Fi / LAN UDP/TCP.

**Wired paths are not supported:** no USB data cable, ADB, USB tethering/RNDIS or Ethernet tethering.

Guest networks, client isolation, VPN routing or firewall rules may block discovery; manual IP entry can be used as a temporary fallback.

### Install and use

- Windows: download `AudioGo-4.2-Setup.exe` and install over the previous version, or use `AudioGo-4.2-portable.exe`.
- Android: download `AudioGo-4.2-android-arm64.apk` and install over the previous version (same release signing key).
- Before using the phone microphone feature, install the free VB-CABLE virtual audio cable on Windows and select `CABLE Output (VB-Audio Virtual Cable)` as the microphone in the target application.

### Audio and latency

All production audio is normalized to 48 kHz with 10 ms playback frames. The displayed latency is a partial path estimate, not calibrated acoustic round-trip latency. UDP audio packets are not encrypted; the control channel uses TLS and device authentication. Use a trusted Wi-Fi/LAN.

### Documentation

| Document | Purpose |
| --- | --- |
| [Architecture](ARCHITECTURE.md) | Capture, transport, playback, packet format and component boundaries |
| [Contributing](CONTRIBUTING.md) | Toolchains, build commands and validation |
| [Development constraints](CLAUDE.md) | Product boundaries and engineering rules |
| [Project roadmap](docs/PROJECT_ROADMAP.md) | Tracked work items and acceptance criteria |
| [Project memory](PROJECT_MEMORY/START_HERE.md) | Recovery entry point and current engineering handoff |
| [Phone microphone](docs/PHONE_MICROPHONE.md) | Reverse microphone protocol, processing chain and local-app priority |
| [Third-party notices](THIRD_PARTY_NOTICES.md) | Dependency licenses and attribution |

### License

[GPL-3.0-or-later](LICENSE). Third-party dependencies and notices are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).