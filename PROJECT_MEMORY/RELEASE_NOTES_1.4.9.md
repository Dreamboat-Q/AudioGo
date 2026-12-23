# AudioGo 1.4.9

发布时间：2026-12-22

本版把麦克风开始提示音换成安卓系统自带「嘟」声，并收紧快速开关麦时的清理竞态；版本号改回纯数字递增。

## 主要变化

### 1. 开始提示音改为系统原生「嘟」

- 蓝牙眼镜路由就绪后，用系统 `ToneGenerator` 在通话流（已绑定眼镜 SCO）播放 `TONE_PROP_BEEP`，不再为开始提示音新建 `AudioTrack`，也不会新开 SCO 输出线程。
- `ToneGenerator` 音量参数 50 对应满幅约 0.056（日志实测 `volume=0.056234`），与此前约 0.05 的轻声提示接近；系统音色本身约 85 ms，就是 FM 调台式短促「嘟」。
- `startTone()` 放到独立后台线程，不阻塞 `captureFrames()` 开始读麦克风；`ToneGenerator` 复用，只有创建失败才回退旧水滴音。

### 2. 快速开关麦的竞态保护

- 新增当前 capture 标记：旧 capture 的清理线程若发现已有新 capture 启动，跳过结束音、SCO 路由释放、媒体音量恢复和 A2DP 回调，避免把新一次收音的路由/音量弄乱。
- 结束提示音等待循环每 20 ms 检查是否已被新 capture 取代，被取代立即中断，不再拖住后续开始音。
- 媒体静音状态改为进程内共享（owner + generation）；新 capture 接管静音所有权，旧的重试 Handler 不会把新一次的静音改回原音量。

### 3. 版本号改回纯数字

- 版本 `1.4.9`，`versionCode=1004009`。此前的 `1.4.8a`–`1.4.8o` 只是内部迭代标签，APK 本身的 `versionName` 一直是 `1.4.8`；后续对外版本只用纯数字递增（1.4.9、1.4.10……）。
- 结束提示音仍为 SCO 上的 880 Hz 短音（720 ms 音轨含静音尾巴），本次只增加被新 capture 取代时的中断保护。

## 验证

- 构建：Android arm64 release APK 构建通过，覆盖安装到小米 13 Ultra（`versionName=1.4.9` / `versionCode=1004009`，18.89 MB，签名 `CN=AudioGo`）。
- 自动麦冷启动实测：PC 麦克风需求 23:17:38.446 → 蓝牙路由就绪 38.952（503 ms，SCO 已热）→ 系统提示音请求 38.997 → `ToneGenerator constructor ... volume=0.056234` 38.999 → `AudioTrack::setVolume L:0.056234` 39.006 → `Native ready beep started ... volume 50` 39.050（按下到响约 0.60 s）。
- 冷 SCO 轮次：路由就绪 1171 ms，开始提示音请求约按下后 1.25 s；1.4.8o 自定义音轨约 1.6 s 起播，因此原生提示音没有增加延迟，反而提前约 0.3 s。
- 停止流程与媒体音量恢复正常；测试前后方向锁 `accelerometer_rotation=0` / `user_rotation=0`。