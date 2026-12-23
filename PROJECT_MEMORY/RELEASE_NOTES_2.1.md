# AudioGo 2.1

发布时间：2026-12-23

## 用户要求

1. 把之前反复提出的问题一次性收口，不漏自启动、无声/断续、提示音、延迟、自动开麦、方向锁和 Windows 播放设备。
2. 最终只服务两个目标：降低开始延迟、提高响应速度；任何改动不能以牺牲开始延迟为代价。
3. 所有改动先真机测试再交付；版本号只用两位数字（2.1）。

## 改动

### 自动麦克风
- `GemaCastService` 进入 `PLAYING` 时直接按持久化配置自动 arm 麦克风监听，不再只依赖 WebView 的 `ARM_AUTO_MIC`；开机后台恢复后即使 WebView 还没执行 JS，电脑语音输入也能触发手机麦克风。
- `PhoneMicrophone.tsx` 状态轮询从 500 ms 缩短到 200 ms，按钮/提示更快跟着自动开麦变化。

### 开始/结束提示音
- 开始音改为在 `AudioRecord.startRecording()` 期间延迟 140 ms 起播，让提示音落在录音即将就绪时，减少“听到提示音还要再等”的空档。
- 03 水滴音（开始 880 Hz、结束 587.33 Hz）由立即指数衰减改为平台包络（18 ms 起音 + 保持 + 100~110 ms 收尾），SCO 起播若丢掉开头 100~200 ms 仍能听到主体；峰值从 0.052/0.040 降到 0.036/0.030（配合 masterScale 0.5），保持“小声提示”。
- 结束音改为在 `AudioRecord` 仍存活、SCO 路由未释放前播放；播完才停止录音器并释放路由，避免之前被 MIUI 中途切断只听到半声。

### 停麦后播放恢复
- `onBluetoothRouteReleased` 不再立即重建播放流：延迟 900 ms 并强制通知一次，让 A2DP 先重连；如果此时新一轮蓝牙麦克风已开始，则跳过重建，等下一轮释放后再重建，避免新播放流绑到失效 SCO 端点导致无声或拖慢下一轮开麦。
- 普通输出设备变化检查延迟由 350 ms 调到 550 ms，等路由稳定。

### 方向锁与后台干扰（非 AudioGo 代码）
- 排查确认笔记本后台仍在运行小米“跨屏协作” `MiScreenShare.exe`，它连接手机时会把系统自动旋转锁回竖屏，同时持续镜像占用 Wi-Fi，造成日志里周期性 100 ms 级抖动（`JitterMgr Starvation`）。
- 已关闭该后台进程；手机恢复 `cmd window user-rotation free` / `accelerometer_rotation=1` 并保持稳定；关闭后抖动恢复 `effective_target=3`、无持续 starvation。
- 今后测试不再执行 `cmd window user-rotation lock`。

## 验证

- 真机 `b53cde2a`（Xiaomi 13 Ultra / HyperOS 4）：`versionName=2.1` / `versionCode=2001000`。
- 自动开麦（python sounddevice 占用 `CABLE Output` 模拟 PC 语音输入）：
  - 13:33:12.580 收到需求 → 13:33:13.325 蓝牙路由就绪（741 ms）→ 13:33:13.811 开始提示音轨起播（约 1.23 s 从需求到提示音轨）。
  - 13:33:15.150 需求结束 → 13:33:15.174 结束提示音起播 → 13:33:16.051 释放蓝牙路由。
  - 停麦后 `Restart session` 在释放后约 1.2 s 执行；新一轮开麦进行中不重建。
- 方向锁：关闭跨屏协作后连续复查 `accelerometer_rotation=1` / `free`，未再被锁回。
- Windows 播放端点：当前存在的播放端点只有 `CABLE Input (VB-Audio Virtual Cable)` 与 `1 - Mi TV (2- AMD High Definition Audio Device)`；`CABLE In 16 Ch` 为 `CM_PROB_PHANTOM` 幽灵端点、不存在于当前设备列表。`CABLE Input` 用于手机麦克风写入虚拟麦克风；`1 - Mi TV` 用于电视音响输出与 AudioGo 的回环采集，两者都必须保留。
- 限制：真实重启后的 `BOOT_COMPLETED` 无法由 ADB 触发，仍沿用 2.0 的显式广播模拟验证路径；本次未改动开机接收器。

## 产物

- `Downloads\doubao\AudioGo\2.1\AudioGo-2.1-android-arm64.apk`