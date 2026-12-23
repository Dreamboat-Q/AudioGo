# AudioGo 1.9

发布时间：2026-12-23

## 用户要求

1. 开始提示音改用原结束音（880 Hz），结束提示音改用更低、不刺耳的音（587.33 Hz）。
2. 前后提示音音量都调小，能听到提示即可。
3. 继续降低刚开始的延迟（从按下到提示音 / 可说话），后面延迟无所谓。
4. 用完麦克风后媒体音量不能被卡到 0。

## 改动

### 提示音
- 开始音：03 水滴音色，880 Hz / 300 ms；结束音：03 音色，587.33 Hz / 240 ms。
- 蓝牙提示音继续走 `STREAM_VOICE_CALL`（跟随 SCO 到眼镜），总音量系数比 1.7 降低约 6 dB（`masterScale=0.5`，开始 0.052 / 结束 0.040）。

### 起始延迟
- 去掉握手热路径上的两个 MIUI 阻塞读取：`audioManager.communicationDevice`（200–450 ms）与每 25 ms 轮询 `isBluetoothScoOn`（约 470 ms）；Android 12+ 改用 SCO / 蓝牙耳机状态广播。
- SCO 广播到达后的路由稳定等待从 100 ms 缩短到 40 ms。
- 蓝牙 `AudioRecord` 在 SCO 握手期间预建；去掉对蓝牙设备无效的 `setPreferredDevice()`（原来会强制一次额外输入路由更新，使 `startRecording()` 多卡 300–600 ms）。
- 蓝牙路径不再在建立路由时同步读写 `STREAM_MUSIC`（MIUI 正在重写音量桶时会阻塞 300–600 ms）。

### 媒体音量
- 蓝牙采集路径完全不再改写 `STREAM_MUSIC`：SCO 期间 MIUI 的 `getStreamVolume` 会读到 SCO 桶（经常是 0），随后恢复逻辑可能把真正的 A2DP 桶写成 0。
- 保持用户原音量不动，采集结束后也不会出现音量变 0；内置麦回退路径仍保留原有静音保护。

## 验证（真机 b53cde2a，已连接 Xiaomi AI Glasses 84D0）

- 构建成功，APK 18.89 MB，`versionName=1.9` / `versionCode=1009000`。
- 自动麦 3 轮（开 2.5 s、关 2.2 s）全部走眼镜：
  - 手机收到 PC 需求 → 提示音轨起播：**1172 / 1092 / 1148 ms**（1.7 基线为 1550–1690 ms，单次 2390 ms）。
  - SCO 路由就绪：765 / 769 / 739 ms。
  - 3/3 轮 `recorderPrebuilt=true`，自适应麦路由均为 `蓝牙眼镜/耳机（Xiaomi AI Glasses 84D0）`，没有回退内置麦。
  - 3/3 轮开始、结束提示音均 `ok=true`（开始 870 ms 轨、结束 810 ms 轨，含尾静音）。
- 音量：3 轮前、后 `volume_music_bt_a2dp=30`，全程没有 `setStreamVolume` 改写；解决“用完麦克风音量变 0”。
- 方向锁：定位为此前测试用 `cmd window user-rotation lock 0` 锁了屏幕方向且没还原；已执行 `cmd window user-rotation free`，`accelerometer_rotation=1`。后续测试不得再改方向锁。
- 已知限制：SCO 硬件握手约 0.65–0.77 s + `startRecording` 输入路由切换约 0.3–0.4 s，1.1 s 已接近 MIUI + 眼镜 SCO 的物理下限；再快只能常驻 SCO（会影响续航和 A2DP 音质，不做）。