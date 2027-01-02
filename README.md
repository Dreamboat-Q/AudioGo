<div align="center">

<img src="assets/logo_transparent.svg" width="300" alt="AudioGo logo" />

# AudioGo

**把 Windows 声音低延迟送到 Android，也把手机或蓝牙眼镜的麦克风送回电脑。**

[功能](#功能) · [不做什么](#不做什么) · [未来计划](#未来计划) · [安装与使用](#安装与使用) · [技术说明](#技术说明) · [English](#english)

</div>

<p align="center">
  <img src="assets/mobile-stream-demo.gif" width="300" alt="手机端界面演示：连接电脑、查看链路状态并切换播放源" />
  <img src="assets/stream-choose-process-audio-demo.jpeg" width="300" alt="手机端界面：查看延迟并选择电脑上的单个应用音频" />
</p>

<p align="center">手机端界面：连接电脑、查看实时链路状态、切换桌面或单个应用音频源。</p>

## 功能

AudioGo 通过同一个 Wi-Fi / 局域网，在 Windows 电脑和 Android 手机之间做双向实时音频串流：

- **电脑声音 → 手机（可同时连接多台）**：串流 Windows 桌面混音，或只采集某个应用的音频；每台手机可以独立选择音源、缓冲、码率和音量增益。
- **低延迟与弱网自适应**：48 kHz 采样、10 ms 音频帧、Opus 或未压缩 PCM；自适应抖动缓冲、丢包隐藏、播放速率微调，界面可查看缓冲、RTT、抖动等链路状态。
- **自动连接与恢复**：局域网自动发现电脑、六位验证码首次配对、TLS 加密控制通道；断线、电脑重启或切换 Wi-Fi 后自动重连，电脑暂时离线时手机保持“正在自动重连”，不会直接停播。
- **手机麦克风 → 电脑虚拟麦克风**：优先使用蓝牙眼镜/耳机麦克风，断开时回退到手机内置麦克风；声音写入 VB-CABLE 虚拟声卡，在微信、会议软件、OBS、游戏里选择 `CABLE Output` 即可当麦克风使用。
- **自动无感麦克风**：电脑上有软件真正开始使用虚拟麦克风时，手机自动开麦；软件释放麦克风后自动停麦，不需要在手机上按开关。
- **后台与系统交互**：Android 快捷设置磁贴、锁屏/通知栏媒体控制、蓝牙眼镜双击播放/暂停、后台保活与省电悬挂；Windows 端常驻系统托盘并可开机自启。
- **声音细节**：声音偏小的背景会单独做低电平补偿而不整体抬高人声；带峰值保护避免大音量破音，并支持电脑音量同步/静音同步。

## 不做什么

AudioGo 只专注“同一局域网内的 Windows ↔ Android 实时音频”，以下事情**不在范围内**：

- **不做其他平台客户端**：只支持 Windows 10 或更新版本，以及 Android 8.0 或更新版本（ARM64）手机；不提供 macOS、Linux、iOS 客户端。
- **不走有线连接**：只通过 Wi-Fi / 局域网无线传输；不支持 USB 数据线、ADB、USB 网络共享/RNDIS 或以太网共享，也没有 USB 模式。
- **不做互联网远程串流**：不提供公网中转、内网穿透、云游戏、账号系统或跨公网连接；两端必须在彼此可达的同一局域网（或同一手机热点）。
- **不是媒体播放器或文件传输工具**：不播放/下载/缓存视频，不同步文件，不提供媒体库；只转发实时音频。
- **不打包虚拟声卡驱动**：手机麦克风功能需要自行安装免费的 VB-Audio Virtual Cable；AudioGo 不安装、不捆绑第三方驱动。
- **不提供手机麦克风手动调音台**：自动模式下没有增益、降噪、AGC、输入源等手动开关；处理链固定并自动适应当前麦克风。部分只允许厂商 SDK 录音的蓝牙眼镜无法被系统枚举，只能回退到手机内置麦克风。
- **不保证所有蓝牙设备同时高清播放和用麦克风**：蓝牙 HFP 通话通道和 A2DP 高清播放通常不能同时工作；开麦时系统会临时切到通话通道并静音媒体，停麦后自动恢复。
- **不加密局域网音频数据**：控制通道使用 TLS，局域网 UDP 音频本身不加密、不认证；请只在可信网络使用，不要把相关端口映射到公网。

## 未来计划

不承诺具体版本和日期，方向按优先级大致如下：

- **更低延迟、更快响应**：继续压缩连接、恢复、通知和播放链路的等待时间，评估更低延迟的音频帧与缓冲策略，持续优化加载和交互速度。
- **长期稳定性和兼容性**：重点验证长时间播放、锁屏/后台、电脑重启、Wi-Fi 切换以及不同 Android 版本/OEM 的通知、媒体卡片和蓝牙路由差异；新改动以根因修复和回归测试为主，不靠补丁层层叠加。
- **麦克风体验**：继续优化自动开麦/停麦切换速度、蓝牙耳机/眼镜回退和语音清晰度，保持全自动无感。
- **保持产品边界**：暂无计划支持 USB/ADB/有线传输、macOS/Linux/iOS、公网远程串流或把 AudioGo 做成媒体播放器；如有变化会在 README 和 Release 中说明。

## 安装与使用

- **下载**：到 [GitHub Releases](https://github.com/Dreamboat-Q/AudioGo/releases) 下载最新 Windows 安装程序/便携版和 Android ARM64 APK。
- **Windows**：运行安装程序覆盖安装，或使用便携版。
- **Android**：安装 APK；首次连接输入电脑显示的六位验证码完成配对。
- **网络**：电脑和手机连接同一个 Wi-Fi / 局域网（手机热点也可以）。访客网络、无线隔离、VPN 或防火墙可能挡住自动发现，此时可手动输入电脑 IP。
- **使用手机麦克风**：先在 Windows 安装 [VB-Audio Virtual Cable](https://vb-audio.com/Cable/)，在目标软件里把麦克风选为 `CABLE Output (VB-Audio Virtual Cable)`；AudioGo 会自动把手机麦克风声音写入 `CABLE Input`。

## 技术说明

> 面向想了解实现细节的读者；边界与协议格式的完整参考见 [ARCHITECTURE.md](ARCHITECTURE.md)，反向麦克风细节见 [docs/PHONE_MICROPHONE.md](docs/PHONE_MICROPHONE.md)。

### 组件与技术栈

- **核心与桌面端（Rust）**：`gemacast-core` 负责采集、编码、传输、抖动缓冲、控制面与协议；`gemacast-pc` 是 Windows 托盘程序。使用 Tokio 异步运行时、CPAL / Windows WASAPI、Opus（libopus 绑定）、ringbuf、rubato 重采样、rustls/TLS、axum（HTTPS/WSS 控制服务）、`mdns-sd` 等。
- **Android 端**：Tauri 2 承载 Rust 核心服务，界面使用 React 19 + TypeScript + Zustand + Vite；平台层是 Kotlin + JNI 前台服务，音频输出使用 Oboe（底层 AAudio / OpenSL ES），负责通知栏、MediaSession 媒体卡片、快捷设置磁贴、音频焦点、蓝牙 SCO/A2DP 路由与麦克风采集。
- **网站**：`web/` 使用 Vue 3 + Vite + Pinia + Tailwind CSS。
- 源码目录和 Android 包名保留历史 `gemacast-*` / `com.apir.gemacast` 标识，以兼容已有安装与升级路径；产品对外名称统一为 AudioGo。

### 正向音频链路（电脑 → 手机）

1. **采集**：Windows 桌面使用 WASAPI loopback；单应用音频优先使用 Windows Application Loopback API，排除 AudioGo 自身进程树；桌面回环在需要时回退到 CPAL。输入统一为 48 kHz 立体声 `f32` 帧，每帧 10 ms（每声道 480 个采样，交织 960 个采样）。
2. **共享与编码**：`CapturePool` 让选择同一音源的多台手机共享一次采集（上限 8 个音源）；每台手机独立拥有编码器和码率，最后一个订阅者离开后停止采集。编码格式支持 Opus 和未压缩 PCM，并带自动电平补偿（整体自动增益 + 安静段低电平提升 + 平滑峰值保护）。
3. **传输**：音频走 UDP（手机端端口 23556，PC 使用临时源端口）。基础帧格式为：8 字节大端序号 + 1 字节格式（0=Opus，1=PCM，2=静音）+ 负载；静音包只有 9 字节头。PCM 帧拆成 4 个 978 字节的数据报（含帧序号、格式 3、发送代际、分片号 0–3 与 960 字节 PCM 分片），在 10 ms 帧时钟上批量发送；发送年龄上限 40 ms，未在 100 ms 内拼齐的分片过期。
4. **抖动缓冲与播放**：接收端先校验并重组 PCM，再送入抖动管线：固定 512 槽序号缓冲、自适应目标深度（带迟滞与渐变）、WSOLA 时间尺度微调、交叉淡化、Opus 丢包隐藏（PLC）和静音处理；Android 通过 Oboe 输出。每台手机有独立时钟和缓冲，界面显示的延迟是路径估算（缓冲驻留 + RTT/2 + 输出队列等），不是声学往返实测。

### 控制面、发现与安全

| 用途 | 传输 | 端口 | 说明 |
| --- | --- | --- | --- |
| 局域网发现 | UDP | 23555 | presence / probe 广播 + mDNS；手动输入 IP 也走同一无线局域网 |
| 控制通道 | TCP | 23559 | HTTPS 请求 + WSS 事件，TLS 加密 |
| 正向音频 | UDP | 23556（手机） | PC 临时源端口发送；不加密 |
| 反向麦克风 | TCP | 17878 | 开麦前用当前控制会话令牌握手鉴权 |
| 麦克风需求信标 | UDP | 17879 | PC 广播 `micDemand` JSON，通知手机自动开/停麦克风 |

首次配对通过 HTTPS 上的 P-256 挑战（绑定电脑证书）和六位比较码完成；控制会话下发设备令牌与 generation，用于认证后续变更请求并拒绝过期请求/连接。局域网 UDP 音频本身不加密、不带报文完整性校验，序号和代际字段只用于排序与识别发送方，因此应只在可信 Wi-Fi / 局域网使用。

### 反向麦克风链路（手机 → 电脑）

- Android 采集 48 kHz 单声道 PCM16，20 ms 一帧（960 采样），通过带会话令牌握手的 TCP 17878 发给 Windows；Windows 把音频写入 VB-CABLE 的 `CABLE Input`（约 60 ms 有界队列，队列满时丢最新帧，避免延迟累积），其他软件从 `CABLE Output` 读取。
- 自动模式：电脑端每 50 ms 枚举音频会话，发现真实应用在 `CABLE Output` 上活动就通过 UDP 17879 发送 `in_use=true` 信标，应用释放后立即发送 `in_use=false`（重复三次抗丢包）；手机端带 450 ms 超时兜底，自动启停。
- 默认优先蓝牙眼镜/耳机麦克风（Android 12+ 用 `availableCommunicationDevices` / `setCommunicationDevice`，旧版本走经典 SCO），蓝牙不可用时回退手机内置麦克风。因为 HFP/SCO 与 A2DP 不能同时工作，采集期间先关闭输出硬闸、静音媒体并临时进入通信模式，停麦后确认 SCO 退出、重建 A2DP 才重新放行声音。
- 手机端不做手动调音台：固定清晰度 EQ 加单级慢速电平控制（目标电平与限幅保护）。当手机本机有其他应用或通话开始使用麦克风时，AudioGo 主动让出录音与蓝牙路由，释放后自动恢复。

### Android 后台与系统集成

- 前台服务同时覆盖媒体播放与麦克风采集类型；使用 MediaSession/MediaStyle 播放器卡片，只在确实有其他媒体持续播放时让出卡片，其他媒体停止后自动收回；划掉 AudioGo 自己的卡片会断开并退出，熄屏系统清理和亮屏 `onStop` 均不会杀进程。
- 快捷设置磁贴支持后台启动/停止；通知点击和磁贴恢复通过本地 UDP IPC 重放 `TILE_START`，统一 120 ms 轮询并带超时。
- 电脑暂时不可达时进入 `Reconnecting` 热重连状态：保留播放面板、唤醒锁、组播锁和 Wi-Fi 锁，电脑回来（含锁屏）自动续播；只有断 Wi-Fi 才进入休眠暂停。
- 单任务 `singleInstancePerTask` + 旧任务清理，避免重复的 AudioGo 任务/WebView 实例。

### 工程与文档

- 源码结构：`gemacast-core`（核心库）、`gemacast-pc`（Windows 端）、`gemacast-mobile`（Android 端及 Tauri/React 前端）、`web`（下载站）；Android 手写 Kotlin 位于 `gemacast-mobile/src-tauri/gen/android/`。
- 构建、测试与真机验收流程见 [CONTRIBUTING.md](CONTRIBUTING.md)；开发约束见 [CLAUDE.md](CLAUDE.md)；架构参考见 [ARCHITECTURE.md](ARCHITECTURE.md)；依赖与许可证见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
- 许可证：[GPL-3.0-or-later](LICENSE)。

---

## English

AudioGo streams Windows desktop or per-application audio to Android phones over a shared Wi-Fi/LAN, and can send a phone or Bluetooth headset/glasses microphone back to Windows as a virtual microphone via VB-CABLE. It is **Windows + Android only**, **wireless LAN only** (no USB/ADB/Ethernet tethering, no internet relay), and is not a media player or file-transfer tool. Roadmap focus: lower latency and faster response, long-run stability and Android/Bluetooth compatibility, and smoother automatic microphone switching. For technical details, see [ARCHITECTURE.md](ARCHITECTURE.md) and the Chinese technical section above.
