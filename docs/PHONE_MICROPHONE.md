# 手机麦克风 → 电脑

AudioGo 可以把 Android 手机的内置麦克风，或已连接的蓝牙眼镜/耳机麦克风，通过局域网送到 Windows，并写入 VB-CABLE 虚拟声卡，作为普通麦克风给微信、腾讯会议、Discord、OBS、游戏等软件使用。

## Windows 前置条件

从 VB-Audio 官网安装 **VB-Audio Virtual Cable**：

https://vb-audio.com/Cable/

安装后确认虚拟声卡端点：

- 播放端点：**CABLE Input (VB-Audio Virtual Cable)**
- 默认格式：**48,000 Hz，2 声道**
- 给其他软件使用的录音端点：**CABLE Output (VB-Audio Virtual Cable)**

在微信、会议软件、OBS 等程序里，把麦克风选为 **CABLE Output**。AudioGo 负责把手机收到的声音写入 **CABLE Input**。电脑系统默认输出设备不需要改。

AudioGo 不安装、也不打包第三方虚拟声卡驱动，驱动本身由 VB-Audio 独立安装和授权。

## 开启与停止

1. 先启动 Windows 端 AudioGo；反向麦克风监听会在程序启动后常驻（即使当前没有在播放电脑声音）。
2. Android 端至少成功连接过一次电脑，用来记住电脑地址；之后即使电脑到手机的播放已暂停，首页的「手机麦克风 → 电脑」卡片仍会保留。
3. 在 Android 首页展开「麦克风处理」，按需设置后点「开启麦克风」，并允许 Android 的麦克风权限。
4. 在 Windows 软件里把麦克风选为 **CABLE Output (VB-Audio Virtual Cable)**。
5. 用完点「停止麦克风」。麦克风方向和电脑→手机播放方向相互独立：暂停播放不会停止麦克风；只有手动「停止麦克风」、断开连接或结束服务才会释放。

电脑端监听 TCP **17878** 端口。首次连接时如果 Windows 防火墙询问是否允许专用网络访问，只对可信的专用网络放行；不要把 17878 映射到公网。

## 蓝牙眼镜 / 耳机麦克风

- 默认开启「优先使用蓝牙眼镜/耳机麦克风」。连接支持通话输入的蓝牙眼镜或耳机后，AudioGo 会自动改用它的麦克风，并在界面上显示当前实际输入设备。
- Android 12 及以上通过 `availableCommunicationDevices` 查找蓝牙眼镜/耳机，使用 `setCommunicationDevice()` 选择通信设备，并短暂进入 `MODE_IN_COMMUNICATION` 等待系统确认路由；Android 11 及以下使用传统 Bluetooth SCO。
- 蓝牙输入自动采用 `VOICE_COMMUNICATION` 采集源，`setPreferredDevice()` 作为补充偏好；开始录音后用 `AudioRecord.routedDevice` 和应用内的活动录音配置核对实际输入设备。
- 蓝牙设备连接或断开时通过 `AudioDeviceCallback` 热切换：连上自动切到蓝牙麦克风，断开自动回到内置麦克风，不需要重新开关功能。
- 停止麦克风时会恢复开启前的音频模式、通信设备、扬声器状态和 SCO 状态；如果期间有真实电话或本机 VoIP 接管通信路由，则不会覆盖对方的路由。
- 注意：标准蓝牙方案要求眼镜/耳机向 Android 暴露 HFP/SCO 或 LE Audio 输入。部分厂商眼镜只允许自家 SDK 采集麦克风，系统枚举不到 `TYPE_BLUETOOTH_SCO` 或 `TYPE_BLE_HEADSET` 输入时，AudioGo 只能使用手机内置麦克风，并会在界面上如实显示当前输入设备。

## 手机本地应用优先（自动让出 / 自动恢复）

- **主动让出**：AudioGo 不是等系统把自己静音后才被动停止，而是同时检查三类信号：
  1. `Telephony` 通话相关模式：`MODE_IN_CALL`、`MODE_RINGTONE`（来电响铃/通话），以及未被 AudioGo 自身蓝牙路由占用的 `MODE_IN_COMMUNICATION`（微信语音、网络通话等）。
  2. 自己的录音是否被系统静音：`AudioRecordingConfiguration.isClientSilenced()`。
  3. 是否存在其他正在录音的本机应用：读取 `AudioManager.getActiveRecordingConfigurations()`，按音频会话 ID 排除自己。即使系统没有静音 AudioGo、反而把输入法语音输入等应用静音，AudioGo 也会主动释放麦克风，让手机本地应用拿到输入。
- **释放资源**：检测到冲突后立即停止读取、释放 `AudioRecord`、关闭到电脑的 TCP 连接。内置麦克风和蓝牙路由都会让给本机应用（蓝牙路由保留给电话/微信继续使用）。
- **自动恢复**：开启「本地应用用完后自动恢复」时，AudioGo 约每 350 毫秒检查一次冲突是否解除，解除后重新创建 `AudioRecord` 并重连电脑；关闭该选项时界面显示「已让给手机上的应用」和「立即恢复」按钮。
- **采集属性**：Android 11 及以上通过 `AudioRecord.Builder.setPrivacySensitive(false)` 声明非隐私敏感采集，避免 AudioGo 用独占方式挡住本机应用；本机应用仍然始终优先。
- 让出期间电脑上的 **CABLE Input 输出流保持打开并输出静音**，重新连上后直接续传，Windows 软件里的虚拟麦克风不会消失，也不需要重新选择设备。
- 不同厂商对来电响铃、输入法语音输入和录音回调的实现速度不同，实际恢复通常在 0.5–2 秒内；如果系统枚举不到其他录音会话，仍会依靠自身静音回调与通话模式兜底。

## 音频格式与处理

- 采集：48 kHz、单声道、PCM16。
- 帧长：20 毫秒（960 采样）。
- 传输：TCP + `TCP_NODELAY`，固定 1,920 字节帧。
- Windows 输出：48 kHz 立体声写入 CABLE Input；没有手机音频时持续写 0（静音）。
- 输入增益：-12 至 +20 dB，在发送前应用。
- 限幅：可选的逐帧峰值限幅器，带平滑释放。
- Android 系统效果：可选的 NoiseSuppressor、AutomaticGainControl、AcousticEchoCanceler，设备不支持时自动跳过。
- 输入源：标准麦克风、语音通话、语音识别、录像、未处理；使用蓝牙眼镜/耳机时自动采用「语音通话」路由。
- 界面显示当前实际输入设备、平均电平、峰值以及接近爆音提示。

Windows 输出队列限制在约 60 毫秒；虚拟声卡消费不及时时丢弃最新帧，不让延迟无限累积。

## 安全与已知限制

反向麦克风监听当前绑定所有网卡的 TCP 17878，尚未支持身份验证或传输加密。仅在可信的专用局域网使用，不要做端口转发或暴露到公网。

降噪、自动增益和回声消除是 Android 系统效果，不是通用软件 DSP；系统报告可用不代表每种机型、每种蓝牙路由上都有明显效果，尤其回声消除依赖设备的参考信号和路由。

Windows 端要求存在 48 kHz 立体声的 CABLE Input 播放端点；缺失或格式不符时，电脑端会记录警告，手机端继续重试重连。AudioGo 不会修改 Windows 默认输出设备。