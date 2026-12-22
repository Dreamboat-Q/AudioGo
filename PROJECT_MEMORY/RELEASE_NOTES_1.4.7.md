# AudioGo 1.4.7 发布说明（2026-12-22）

## 一句话总结

恢复**蓝牙眼镜麦克风优先**（摘掉眼镜自动回退手机内置麦）；手机麦克风改成**全自动固定方案**，不再有增益/降噪/输入源/蓝牙麦等设置项；**开麦期间手机媒体固定静音，停麦自动恢复音量并重建播放流**，中途眼镜断开也会自动切回内置麦并通知播放侧重连。

## 全自动麦克风（手机界面精简）

- 删除「麦克风处理」折叠区里的输入增益、峰值限幅、降噪、AGC、回声消除、输入源、优先蓝牙眼镜麦、本机应用自动让出/恢复、自动开启等所有开关和滑块。
- 固定调音方案（不再读取旧版 `localStorage` / `SharedPreferences` 里的用户值，旧值永久忽略）：
  - 输入增益 0 dB、峰值限幅开、系统降噪开、系统 AGC 开、回声消除关、输入源 `MIC`；
  - 本机应用自动让出 + 自动恢复固定开启；
  - `preferBluetoothMic=true`：有蓝牙眼镜/耳机麦克风就用它，摘掉或断开自动回退手机内置麦。
- 手机界面只保留：自动状态说明、当前输入设备、平均/峰值电平、手动「立即开启/停止麦克风」按钮。

## 开麦静音、停麦恢复与路由修复

- **1.4.6 的问题**：1.4.6 默认内置麦但原生 `preferBluetoothMic` 可能仍残留旧值 `true`，UI 复选框又不读取原生值，出现“没勾选也静音/全损音质”；停麦时音量恢复写在错误的 SCO 音量桶里，A2DP 被写成 0，导致必须开关一次麦克风才恢复。
- **1.4.7 修复**：
  - 采集开始前在仍处于 A2DP/扬声器时保存 `STREAM_MUSIC` 音量并静音；进入 SCO 后再强制把 SCO 桶置 0（避免 MIUI 的 `bt_sco_hs` 桶遗留值把窄带声音放出来）。
  - 停止时先释放通信路由并恢复音频模式，再把保存的音量写回当前实际输出设备，并在 150 ms / 400 ms 复查两次（防止系统异步切路由时写回旧桶）；如果期间重新开麦，复查自动取消。
  - 眼镜麦路径停止或**采集途中眼镜断开**时，回调 `onBluetoothRouteReleased` 通知 Rust 重建 AAudio 播放流，不再把流绑死在已失效的 SCO 端点。
  - 自动停止超时 1500 ms → **450 ms**；PC 停止信标连续重复 3 次防丢包。

## 延迟与预热

- **预热录错了麦克风**：1.4.5/1.4.6 的蓝牙握手预热使用 `VOICE_RECOGNITION` + `setPreferredDevice(第一个 TYPE_BUILTIN_MIC)`，实测比正常内置麦路线低约 30 dB（RMS -64 vs -30 dBFS），前 1–2 秒几乎等于没声音。1.4.7 改为 `AudioSource.MIC` + 系统默认语音麦克风，不再固定到第一个内置麦。
- 蓝牙 HFP/SCO 握手本身约 1.3–1.5 秒是硬件/协议限制（AudioRelay、audio-share 一致），软件无法消除；现在的策略是：握手期间用修正后的手机内置麦顶上，握手完成立即切眼镜麦。手机离人较远时，前 1 秒仍可能识别较弱，这是物理限制。

## 自动档位与冲突排查结论

- **麦克风和扬声器能不能同时用**：蓝牙眼镜的 HFP/SCO 麦克风与 A2DP 高清播放不能并行，这是蓝牙链路容量限制；不同设备播放（如电脑收麦、手机放音）只要耳机/手机仍在 HFP 通话路由上，也会被系统降到窄带。成熟方案（AudioRelay/audio-share）都选择“开麦时静音媒体，停麦恢复”，1.4.7 与此一致。
- **自动缓冲档位**：复查历史手机日志，5 GHz 下 `effective_target=3` 帧（30 ms）、`gap_floor≈2.7`、`starts/target=0`、无丢包；PC 侧 `AudioSend` 1 秒窗口 `expired_frames=0`、`max_frame_age_us≈10 ms`、`max_queue_depth=1`、`send_errors=0`。自动档位维持现状，不再下调最小缓冲，避免增加断流。
- **PC 端 1.4.7 实测**：`in_use=true` → 反向麦连上约 **125 ms**；`in_use=false` → 断开约 **8 ms**（测试时手机仍为 1.4.6，手机端 1.4.7 真机待装）。

## 验证范围与限制

- 前端：`bun test` 354 pass / 0 fail；`bun run typecheck` 通过。
- 电脑端：`cargo test -p gemacast-pc --release` 87 pass / 0 fail；Windows 1.4.7 已构建并静默覆盖安装（FileVersion 1.4.7），启动并成功连回手机、发送音频。
- Android：Kotlin 编译通过（仅 deprecation/dead-code 警告）；APK 已构建、签名 CN=AudioGo、versionName 1.4.7 / versionCode 1004007，内含 1.4.7 前端与 dex 新代码。
- **未验证**：手机 USB ADB 在本轮构建时断开，1.4.7 APK 尚未安装到手机，眼镜麦默认分支、停麦恢复与预热电平尚未真机实测；需插上 USB 后覆盖安装并实测（重点看 `logcat -s GemaCastMic` 的 `Media muted`、`Media volume restore[...]`、`Pre-roll built-in mic ready`、`Bluetooth communication device selected`）。

## 安装包（SHA256）

- `AudioGo-1.4.7-Setup.exe`：4,799,914 字节，`D108F9D1A5E6FA09FADB4E31EF76A55DF87C28F55B705A605FFA89CA8D07D2A5`
- `AudioGo-1.4.7-portable.exe`：11,915,264 字节，`731B0C8199133E3C03EBC005CC6CE32387B46EB10EA996FFD2BFC505AA7074E9`
- `AudioGo-1.4.7-android-arm64.apk`：19,787,640 字节，`3ED95E43C7F0DA410C46DCFCEC0727CE9F307EAF3D192A8234F8D916EDA9E1F4`