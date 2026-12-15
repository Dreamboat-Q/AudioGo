# Audio-Go

<div align="center">

<img src="assets/logo_transparent.svg" width="360" alt="Audio-Go GO logo" />

**Low-latency PC-to-Android audio over Wi-Fi / LAN.**

[English](#english) · [简体中文](#简体中文)

[Windows + Android](#supported-platforms) · [Current scope](#what-is-in-scope) · [Builds](#development-builds) · [Architecture](ARCHITECTURE.md) · [Contributing](CONTRIBUTING.md)

</div>

## English

Audio-Go streams Windows desktop audio to an Android phone over a shared Wi-Fi or local network. The PC app captures desktop or per-application audio; the Android app receives, buffers, decodes and plays it.

### Project status

**Audio-Go 1.0.0 is now publicly released.** The official [GitHub Release](https://github.com/Dreamboat-Q/AudioGo/releases/tag/v1.0.0) provides a Windows x64 MSI installer and portable ZIP, plus Android Universal and ARM64 APKs. The release is built from the protected `main` source tagged `v1.0.0` and includes Android APK signatures, detached OpenPGP signatures, public signing key, checksums and updater metadata.

The release pipeline passed Windows MSI install/launch/uninstall checks and Android APK metadata/signature/permission checks plus API 31 emulator install/launch/uninstall. **Physical Windows + Android handset acceptance is still pending (0/15 checks); automated builds and emulator tests do not prove real audio playback, Wi-Fi recovery, OEM background behavior or calibrated ear-to-ear latency.**

### Supported platforms

| Side | Supported target |
| --- | --- |
| Sender | Windows 10 or newer, x64 desktop |
| Player | Android 8.0 or newer (API 26+); Universal / ARM64 test APK |

macOS, Linux, iOS and other platforms are not delivery targets.

### What is in scope

- Capture the Windows desktop mix or an individual application.
- Stream to one or more Android phones over Wi-Fi / LAN. Each phone has independent playback, source, bitrate and buffer settings.
- Use Opus or uncompressed PCM, with a 48 kHz stereo audio pipeline and a 10 ms production frame contract.
- Adaptive jitter buffering, packet-loss concealment, reconnect recovery, volume matching and independent phone gain controls.
- Six-digit initial pairing and authenticated TLS control traffic.
- Automatic mDNS + UDP LAN discovery and silent reconnection to previously paired PCs; among multiple reachable paired PCs, the client chooses the lowest measured control-probe RTT and falls back if a server disappears.
- Manual IP entry is only an alternate way to discover a peer on the same Wi-Fi / LAN; it is not required for normal startup or DHCP changes.

#### Connection requirements

Connect the PC and phone to the same reachable Wi-Fi/LAN. A phone hotspot is supported when both devices join that same wireless network. The audio stream itself is UDP over Wi-Fi/LAN.

**Wired and ADB connection paths are not supported:** no USB data cable, ADB-over-USB, USB tethering/RNDIS, Ethernet tethering, or cable-dependent fallback. No recurring cable insertion or daily pairing setup is part of the product.

LAN discovery may be blocked by guest networks, client isolation, VPN routing or firewall rules. Manual IP entry can help locate the same wireless peer; it does not create a different transport.

### What is deliberately out of scope

- macOS, Linux, iOS or any other non-Windows/non-Android delivery platform.
- USB, ADB, USB tether/RNDIS, wired Ethernet tethering and other cable-dependent phone-to-PC transports.
- Adding another transport unless it can be configured once, reconnect unattended, and is explicitly approved.
- Microphone streaming in the current development phase.

### Later iteration: microphone

Phone-microphone-to-Windows support (including virtual-microphone output) is deferred to a later phase. It will be reconsidered only after the Windows-to-Android playback features, automated checks and coordinated physical-device acceptance are complete. Existing partial microphone code is not a current acceptance claim or a reason to delay playback work.

### Audio and latency

All production audio is normalized to 48 kHz stereo. The current production path uses 10 ms frames. The Opus 2.5/5/10/20 ms benchmark is a codec-only comparison; it does not measure capture buffering, sender pacing, jitter residence, decoding or acoustic end-to-end latency. Production remains on the 10 ms contract until the full path can be changed and validated together.

The displayed latency is a partial path estimate, not calibrated capture-to-speaker latency. RTT/2 assumes approximate path symmetry; PC capture/encoding and final DAC/Bluetooth output delay are not fully measured.

UDP audio packets are not encrypted or authenticated. The control channel uses TLS and device authentication. Use a trusted Wi-Fi/LAN.

### Development builds

Open [Test Builds](https://github.com/Dreamboat-Q/Audio-Go/actions/workflows/test-builds.yml) and select the latest successful run to access the Windows x64 portable test folder and Android Universal and ARM64 debug APKs. GitHub may require sign-in to download workflow artifacts. These are test builds, not public release installers.

### Documentation

| Document | Purpose |
| --- | --- |
| [Architecture](ARCHITECTURE.md) | Capture, transport, playback, packet format and component boundaries |
| [Contributing](CONTRIBUTING.md) | Toolchains, build commands and validation |
| [Development constraints](CLAUDE.md) | Product boundaries and engineering rules |
| [Project roadmap](docs/PROJECT_ROADMAP.md) | The 26 tracked work items and their acceptance criteria |
| [Project memory](PROJECT_MEMORY/START_HERE.md) | Recovery entry point and current engineering handoff |
| [Third-party notices](THIRD_PARTY_NOTICES.md) | Dependency licenses and attribution |

### License

[GPL-3.0-or-later](LICENSE). Third-party dependencies and notices are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

---

## 简体中文

Audio-Go 通过同一个 Wi-Fi 或局域网，将 Windows 电脑的桌面音频传输到 Android 手机。电脑端负责采集整个桌面混音或指定应用的音频；Android 端负责接收、缓冲、解码和播放。

### 项目状态

**Audio-Go 1.0.0 已正式公开发布。** 官方 [GitHub Release](https://github.com/Dreamboat-Q/AudioGo/releases/tag/v1.0.0) 提供 Windows x64 MSI 安装程序和便携 ZIP，以及 Android Universal 和 ARM64 APK。该版本包含 Android APK 签名、OpenPGP 文件签名、公钥、校验和及更新器元数据。

发布流程已通过 Windows MSI 安装/启动/卸载检查、Android APK 元数据/签名/权限检查，以及 Android API 31 模拟器安装/启动/卸载检查。**Windows 电脑与真实 Android 手机的实体设备验收仍待完成（15 项均未测试）；自动化构建和模拟器测试不能证明真实音频播放、Wi-Fi 恢复、厂商后台行为或经过校准的端到端延迟。**

### 支持的平台

| 角色 | 支持目标 |
| --- | --- |
| 发送端 | Windows 10 或更新版本，x64 桌面电脑 |
| 播放端 | Android 8.0 或更新版本（API 26+）；当前提供 Universal / ARM64 测试 APK |

macOS、Linux、iOS 和其他平台均不属于本项目交付范围。

### 当前功能范围

- 采集 Windows 桌面混音，或单独采集某个应用程序的音频。
- 通过 Wi-Fi / 局域网向一台或多台 Android 手机传输。每台手机都有独立的播放、音源、码率和缓冲设置。
- 使用 Opus 或未压缩 PCM；音频处理链路为 48 kHz 立体声，正式生产帧长为 10 ms。
- 自适应抖动缓冲、丢包隐藏、断线恢复、音量匹配，以及手机独立增益控制。
- 首次配对使用六位数验证码，控制通道使用经过身份验证的 TLS 连接。
- 通过 mDNS 和 UDP 自动发现局域网服务端，并安静地重连已经配对的电脑；多台电脑同时可用时，优先选择控制探测往返时间最低的服务端，连接失败则尝试下一台。
- 手动输入 IP 只是发现同一 Wi-Fi / 局域网设备的备用方式，正常启动和 DHCP 地址变化不需要手动输入。

#### 网络连接要求

电脑和手机需要连接到彼此可访问的同一个 Wi-Fi / 局域网。如果电脑和手机都连接到同一个手机热点，也可以使用。音频数据本身通过 Wi-Fi / 局域网 UDP 传输。

**不支持 USB、ADB 或其他有线连接路径：** 包括 USB 数据线、USB 上的 ADB、USB 网络共享/RNDIS、以太网有线共享，以及依赖线缆的备用连接方式。产品不要求每天插线，也不需要每天重复配对。

访客网络、无线终端隔离、VPN 路由或防火墙规则可能阻止设备自动发现。手动输入 IP 可以帮助找到同一个无线网络中的设备，但不会创建另一种传输方式。

### 明确不在当前范围内

- macOS、Linux、iOS，以及任何非 Windows / Android 的交付平台。
- USB、ADB、USB 网络共享/RNDIS、有线以太网共享，以及其他依赖线缆的手机到电脑传输方式。
- 未经明确批准、无法做到一次配置后自动重连的其他传输方式。
- 当前开发阶段的麦克风音频传输。

### 后续阶段：麦克风

手机麦克风传输到 Windows（包括虚拟麦克风输出）暂缓到后续阶段。只有在 Windows 到 Android 的播放功能、自动化检查，以及联合实体设备验收全部完成后，才会重新考虑。已有的部分麦克风代码不代表当前功能已验收，也不能因此中断播放功能的开发。

### 音频与延迟

正式音频处理链路统一为 48 kHz 立体声，当前生产路径使用 10 ms 音频帧。Opus 的 2.5/5/10/20 ms 对比测试仅测量编码器本身，不包含采集缓冲、发送端节奏控制、抖动缓冲驻留、解码或声学端到端延迟。在整条链路能够一起修改和验证之前，生产环境仍保持 10 ms 帧长。

界面显示的延迟是部分链路估算，不是经过校准的“电脑采集到扬声器出声”总延迟。RTT/2 假设网络往返路径大致对称；电脑采集/编码以及最终 DAC/蓝牙输出延迟尚未完整测量。

UDP 音频数据包目前没有加密或身份验证。控制通道使用 TLS 和设备身份验证，请在可信的 Wi-Fi / 局域网中使用。

### 开发测试版本

打开 [Test Builds 测试构建](https://github.com/Dreamboat-Q/Audio-Go/actions/workflows/test-builds.yml)，选择最近一次成功的工作流，即可获取 Windows x64 便携测试文件夹和 Android Universal 和 ARM64 调试 APK。下载 GitHub 工作流产物可能需要登录。它们属于测试版本，不是公开发布的正式安装包。

### 项目文档

| 文档 | 内容 |
| --- | --- |
| [架构说明](ARCHITECTURE.md) | 音频采集、传输、播放、数据包格式和组件边界 |
| [贡献指南](CONTRIBUTING.md) | 工具链、构建命令和验证方式 |
| [开发约束](CLAUDE.md) | 产品边界和工程规则 |
| [项目路线图](docs/PROJECT_ROADMAP.md) | 26 项工作内容及验收标准 |
| [项目记忆入口](PROJECT_MEMORY/START_HERE.md) | 项目恢复入口和最新工程交接记录 |
| [第三方许可说明](THIRD_PARTY_NOTICES.md) | 依赖许可证和版权归属 |

### 许可证

本项目采用 [GPL-3.0-or-later](LICENSE)。第三方依赖及其许可证信息见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
