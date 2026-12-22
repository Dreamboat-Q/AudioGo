# AudioGo 1.4.6 发布说明（2026-12-22）

## 解决自动麦克风开麦时“收音机音质”和停麦后没声音

- **蓝牙眼镜麦克风（HFP/SCO）与高清播放不能同时走**：蓝牙同一时刻只有一条高质量链路，眼镜麦克风会占用通话通道，播放只能降到 8/16 kHz 窄带（AudioRelay、audio-share + WO Mic 同样如此）。
- 1.4.6 起，自动模式**默认使用手机内置麦克风**（旧版用户升级后一次性迁移，设置里仍可手动切回眼镜麦）：内置麦不占用蓝牙通话通道，电脑→手机继续走 44.1/48 kHz A2DP 高清播放，不用等约 1.4 秒的蓝牙 SCO 握手，一边收音一边听声音不降质。
- 手动切换“优先使用蓝牙眼镜/耳机麦克风”时，进入通话通道后主动静音媒体（不再强行把 SCO 媒体音量拉起来变成收音机音质），停止麦克风后恢复原音量并显式通知电脑端重建播放流，解决“停麦后彻底没声音、必须开关一次麦克风才恢复”的问题。

## 降低自动麦克风启动延迟

- PC 端 `CABLE Output` 占用检测轮询由 100 ms 缩短为 50 ms；手机端自动待命常驻，收到需求立即启动内置麦采集，无需蓝牙握手。
- 实测（1.4.6）：PC `in_use=true` → 手机开始采集 → PC 收到反向麦连接约 **80 ms**；测试录音 `t=0–1 s` 已有有效语音电平（RMS -30.0 dBFS / 峰值 -8.4 dBFS），不再出现前 1–2 秒空白吞字。

## 实测确认（1.4.6，小米 13 Ultra + Windows）

- 自动模式收音时手机日志 `Mic level route=手机内置麦克风`；`dumpsys audio`：`Active communication device: bt_a2dp`（保持 A2DP，没有切到 `bt_sco_hs`），`STREAM_MUSIC Muted:false / Devices: bt_a2dp`，确认内置麦与高清播放同时可用。
- 手机端 `versionName=1.4.6 / versionCode=1004006`；电脑端 `FileVersion=1.4.6`。
- 眼镜麦手动模式（开麦静音媒体、停麦释放路由并重建播放流）已编译通过，但未在真机切换该开关实测。

## 其他

- 版本号同步 1.4.6（Windows 安装包/便携版、Android versionName 1.4.6 / versionCode 1004006）。
- 保留 1.4.5 的语音清晰度固定 EQ 与软件 AGC，自动内置麦同样生效。

## 安装包（SHA256）

- `AudioGo-1.4.6-Setup.exe`：4,800,009 字节，`7C93F557FEFE9E4588A2D2B89A92FFEDF8D2255DF7ED1EA95B4D5DBCB7F25053`
- `AudioGo-1.4.6-portable.exe`：11,915,776 字节，`EA02706F201612937125CA6106D41D29832A187C811392340618CD5CDDC4AC4F`
- `AudioGo-1.4.6-android-arm64.apk`：19,793,568 字节，`7A7F205DFAC64AA3061127FC28CF444C0DEA129B2FC8F2500D85696AF2B7847B`