# AudioGo 1.7

发布时间：2026-12-23

## 根因（来自 1.6 用户六次开关麦日志）

1. **两次蓝牙握手卡在读秒边界，被超时判失败并偷偷回退成手机内置麦。**
   - `BLUETOOTH_CONNECT_TIMEOUT_MS` 只有 1500 ms；两次都是 SCO 刚变为 active（约 1.53 秒）后 25 ms 内到达 deadline，循环直接退出并回退。
   - 回退后的内置麦提示音走 `USAGE_NOTIFICATION_EVENT`，被系统丢到 `BLUETOOTH_A2DP, SUPPRESSED`，所以开始音和结束音都听不到。
   - 这两次实际用的是手机远场麦，也解释了识别率下降。
2. **蓝牙成功的轮次里，开始音只有 150 ms，SCO 输出补丁约在 play 后 25 ms 才建好，音频到眼镜还有延迟，开头会被吞掉大半。**
3. 结束音在蓝牙成功轮次一直能听到，问题只在回退轮次被 A2DP 静音路由吞掉。

## 改动

- `BLUETOOTH_CONNECT_TIMEOUT_MS` 从 1500 ms 提高到 2200 ms；并且只要在超时前看到 SCO active，就自动把等待窗口延到 `now + 400 ms`，保证 100 ms 路由稳定期不会被 deadline 打断。
- 蓝牙短提示音加长衰减：开始 1568 Hz 由 150 ms 改为 320 ms，结束 880 Hz 由 150 ms 改为 240 ms；仍是 03 水滴音色，音量不变。
- 非蓝牙（手机内置麦/回退）提示音增加 `setPreferredDevice(BUILTIN_SPEAKER)`，不再被系统丢到被抑制的 A2DP 路由。
- 版本 1.7（versionCode 1007000）。

## 验证

- 构建成功，APK 18.89 MB，签名 CN=AudioGo；安装后 `versionName=1.7` / `versionCode=1007000`。
- 手机内置麦路径实跑 4 轮（2.5 秒开、2.5 秒关）：4/4 次 `Mic cue phone speaker preferred: accepted=true`，开始/结束音轨都完整播放，实际输出 `AUDIO_DEVICE_OUT_SPEAKER`，无 A2DP 静音路由。
- 测试时眼镜 HFP 于 00:14 断开、A2DP 于 00:17:05 断开，无法复测蓝牙实听；但 2 次超时回退的日志时间点已精确对上，等待窗口与提示音时长的修复均针对该证据。
- 方向锁测试前后 `accelerometer_rotation=0` / `user_rotation=0`。