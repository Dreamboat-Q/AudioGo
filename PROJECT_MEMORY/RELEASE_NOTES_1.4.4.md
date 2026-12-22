# AudioGo 1.4.4

发布日期：2026-12-22

本版根据 154 秒眼镜麦克风实录，取消蓝牙固定增益补偿，改由软件语音自动增益统一调节输入电平，并把旧版手动 -5 dB 重置为 0 dB，解决语音峰值贴到 0 dBFS 产生削波的问题，提升电脑端语音输入/识别准确度。Windows 与 Android 协议保持兼容。

## 麦克风调整

- 蓝牙眼镜/耳机固定补偿：`+12 dB` → `0 dB`，不再叠加固定提升。
- 新增软件语音自动增益（替换 Android 系统 AGC 效果）：20 ms 帧包络跟踪，门限 `-40 dBFS`，目标约 `-18 dBFS RMS`，最大提升 `+12 dB`、最大衰减 `-12 dB`；停顿保持增益、不放大底噪，新一句话自动按当前电平设定。
- 软件限幅上限：`0.98` → `0.89`（约 `-1 dBFS`）。
- 手机端持久化设置中的旧手动 `-5 dB` 在升级后首次加载时自动重置为 `0 dB`（只执行一次，之后可自由调节）。
- 实测数据（154 秒实录，眼镜 HFP/SCO 麦克风，旧版净增益约 +7 dB）：
  - 调整前：语音段 RMS `-15.55 dBFS`，峰值 `-0.04 dBFS`，390 个削波样本（0.0057%）。
  - 新算法离线回放：活跃语音 RMS 约 `-20.3 dBFS`，峰值 `-1.01 dBFS`，削波 0 个；限幅仅在约 0.2% 的帧上轻微介入。
- 同步更新手机端麦克风设置说明、README 与 CHANGELOG。

## 安装包

- Windows：`AudioGo-1.4.4-Setup.exe` 覆盖安装，或 `AudioGo-1.4.4-portable.exe` 绿色版。
- Android：`AudioGo-1.4.4-android-arm64.apk` 覆盖安装（同一发布签名）。

## 校验

- `AudioGo-1.4.4-Setup.exe`：4,800,039 B，SHA256 `1B51758BD8EC8DB762236C4313B017C389449410DDD1DA05BA73DD18CB4C410F`
- `AudioGo-1.4.4-portable.exe`：11,915,264 B，SHA256 `B10BD85A36194A5D978D96A18076EC174DB447D8E46E20414C0BC03E2A575F44`
- `AudioGo-1.4.4-android-arm64.apk`：19,793,512 B，SHA256 `6E9FF70305E48FB3CB09B9482711D7EB3C30F6D51ACFD0CF22C5A1EF92B03CD1`（versionName 1.4.4 / versionCode 1004004，发布签名验证通过）