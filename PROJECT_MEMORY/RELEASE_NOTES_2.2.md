# AudioGo 2.2

发布时间：2026-12-23

## 用户要求

1. 修掉“刚用完麦克风后没声音”“唤起麦克风后一直嘟嘟嘟、说话不捕捉”。
2. 彻底处理方向锁反复被锁回竖屏的问题。
3. 保持原有约束：不抬高开始延迟、只用两位版本号、所有改动真机验证后再交付。

## 改动

### 麦克风反复重启 / 一直“嘟嘟嘟”
- `MicrophoneCapture.kt` 新增 `sameBluetoothDevice()`：比较蓝牙输入时依次用设备 id、地址（捕获 `SecurityException`）和名称（忽略大小写），只有双方都是蓝牙输入才按同一设备处理。
- 重写 `handleAudioDevicesChanged()` 的路由比较：蓝牙输入不再因为“通信设备 ID”和 `AudioRecord` 实际输入端口 ID 不同而被判为设备变化；避免每次创建 SCO/AudioTrack 触发 `AudioDeviceCallback` 后重启采集、重播开始音。
- 保留“蓝牙输出出现但没找到对应输入时重探”和普通非蓝牙设备按 id 比较的逻辑。

### 后台前台服务与通知
- `GemaCastService.foregroundServiceTypes()` 不再因为 `microphoneAutoArmed`（仅自动待命、未采集）添加 `MICROPHONE` 类型；只有确实在采集时才添加。
- `showMicrophoneOnlyNotification()` 在未采集时直接返回，自动待命只保留媒体播放前台服务。
- `startForegroundWithTypes()` 捕获 `SecurityException`；若带 `MICROPHONE` 的启动被系统拒绝，退回去掉麦克风类型的其它前台类型并记录警告，避免异常被吞掉、通知丢失。

### 方向锁（非 AudioGo 代码）
- 再次锁定根因：手机端 `com.xiaomi.mirror`（`MainService` / `SynergyService`）与虚拟显示 `screen-mirror-ScreenRecorder` 仍存活；只杀 Windows `MiScreenShare.exe` 会被 `XiaomiPcManager.exe` 重新拉起。
- 已执行 `adb shell am force-stop com.xiaomi.mirror`，结束 Windows `MiScreenShare.exe`，再执行 `cmd window user-rotation free`。
- 复核：`accelerometer_rotation=1`、`user-rotation=free`、`screen-mirror-ScreenRecorder` 计数 0、无 `MiScreenShare` 进程，等待后仍保持。

## 验证

- 真机 `b53cde2a`（Xiaomi 13 Ultra / HyperOS 4）：`versionName=2.2` / `versionCode=2002000`，APK 18.89 MB。
- 自动开麦循环修复：单次电脑麦克风需求只启动一次自动采集、只播一次开始音、PC 只建一次反连；停止后只播一次结束音，不再出现 200~500 ms 一次的重复“嘟嘟嘟”。
- 开始延迟：电脑触发 `17:35:23.667` → 蓝牙 SCO 路由就绪 `17:35:24.545`（886 ms）→ 开始提示音轨起播 `17:35:25.091`（触发后约 1.42 s；其中 SCO 握手约 0.89 s，提示音轨创建/写入约 0.55 s）。循环重启消失后不再出现无限重试卡死；未新增延迟步骤。
- 后台采集：微信/其它应用在前台时电脑触发自动开麦，手机日志 `Mic level inPeakDb=-47.6 inRmsDb=-58.0`，有效电平正常；PC `CABLE Output` 回路同时收到信号。前台对照 `inPeakDb=-58.9 inRmsDb=-66.4`。
- 停麦后播放链路：电脑播 440 Hz 测试音，PC `AudioSend bytes=34000`，手机 `AudioReceive bytes=34020`、`JitterMgr max_rms=0.0931`；停麦释放蓝牙后约 1 s AAudio 重新在 A2DP 眼镜端点（dev 584）打开并 start。媒体会话 `state=PLAYING`，通知栏播放器通知存在。
- 方向锁连续复查保持 `accelerometer_rotation=1 / free`，虚拟镜像显示 0。

## 产物

- `Downloads\doubao\AudioGo\2.2\AudioGo-2.2-android-arm64.apk`
- SHA256：`D738C7705A0B65CF04E3C965078BBE185D4312998720930CB55C212B021C1BB3`