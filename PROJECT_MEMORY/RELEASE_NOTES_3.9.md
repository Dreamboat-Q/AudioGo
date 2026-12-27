# AudioGo 3.9 发布说明

发布日期：2026-12-27

> 修复停麦清理/输出路由重启时“播放器显示在放、PCM 也有数据，但蓝牙眼镜实际没声音，把 App 拉到前台重启一下才恢复”的问题。

## 问题定性

不是错觉，是真故障。2026-12-27 凌晨现场日志（`_tools\diag_silent_0127.log`）显示：

- `01:31:22.792` `[AudioService] Restart session` 开始替换旧播放会话。
- `01:31:22.802–.804` 旧 AAudio stream `s#79` / AudioTrack `2993` 关闭；`.805–.818` 新 stream `s#80` / AudioTrack `3008` 立刻打开；`.819` 新轨已经 `startOutput output 13`。
- 旧轨 `2993` 的 `stopOutput output 13` 直到 `01:31:23.120` 才落地，晚了约 **328 ms**。因为新轨抢在旧轨停止前启动，输出 `13` 从未进入 inactive，AudioPolicy 没有执行 `setOutputDevices` / `createAudioPatch`，A2DP 音频补丁仍是旧的。
- 新轨持续写入非零 PCM（`avg_rms` 0.0003–0.0035、`max_rms` 最高 0.0099），但眼镜端 15 秒内实际无声。
- `01:31:37.557` 把 App 拉到前台后，`01:31:38.078/38.191` 连续两次 `kill_playback` 把旧轨彻底关闭并重新开轨：`38.413–.415` `stopOutput portId 3008`，`38.456–.468` 新 stream `s#81` / AudioTrack `3009` 打开并 `startOutput`，`38.469` `setOutputDevices caller startSource ... changing device to A2DP`，`38.506–.509` `createAudioPatch returned 0 patchHandle 10388`，随后声音恢复。前台恢复的真实原因是旧输出彻底释放后重建了 A2DP 补丁。

## 修复

- 位置：`gemacast-mobile/src-tauri/src/adapters/session_manager.rs`。
- 新增 `REPLACED_OUTPUT_RELEASE_GRACE = 450 ms` 与 `wait_for_replaced_output_release(replaced_existing_session)`。
- `TokioSessionManager::start_session()` 在 `stop_session()` 关闭旧会话后，只有原来确实存在旧会话时才等待 450 ms 让 AudioFlinger 的异步 `stopOutput` 落地，再 `SessionPlayer::spawn` 打开新轨。
- 首次连接、旧会话已被 kill 后的自动恢复（没有旧会话在播）不增加等待，保持原有响应速度。
- `450 ms` 覆盖本机实测 `stopOutput` 延迟 316–328 ms 并留出余量；旧会话关闭到新轨启动的实测间隔为 466 ms。

## 验证

- 单元测试 `adapters::session_manager::tests::replacing_a_session_waits_for_android_output_release` 通过：替换旧会话等待满 450 ms，首次连接 0 延迟。
- **修复前复现（3.8 真机，合成 `OUTPUT_ROUTE_CHANGED`）**：`01:52:55.126 Restart session` → `.148` 旧轨 close → `.151` 新轨已 open → `.247` 旧轨才 `stopOutput`，新轨抢跑 96 ms，复现同一竞态。
- **修复后真机（3.9，Xiaomi 13 Ultra `b53cde2a`，合成 `OUTPUT_ROUTE_CHANGED`）**：
  - `02:01:13.259 Restart session`
  - `02:01:13.273 AAudioStream_close` 返回
  - `02:01:13.589 stopOutput() output 13, portId 3102`（旧轨关闭后 316 ms）
  - `02:01:13.725–.737` 新 AudioTrack / AAudio `s#4` 才开始创建并打开
  - `02:01:13.738 startOutput() output 13, portId 3103`
  - `02:01:13.739 setOutputDevices caller startSource ... changing device to {AUDIO_DEVICE_OUT_BLUETOOTH_A2DP}`
  - `02:01:13.774 setOutputDevices() AF::createAudioPatch returned 0 patchHandle 10788`
  - `02:01:13.790 onAudioDeviceUpdate ... deviceType:AUDIO_DEVICE_OUT_BLUETOOTH_A2DP`
  - 之后进程保持运行，`JitterMgr` / `AudioReceive` 持续接收（后台正常）。
- 安装的 APK 校验：`versionName=3.9`、`versionCode=3009000`，签名 `CN=AudioGo, OU=Release`；包含 `assets/index.html`、`lib/arm64-v8a/libgemacast_mobile_lib.so`、`lib/arm64-v8a/libc++_shared.so`。
- Windows 端构建成功，`AudioGo-3.9-portable.exe` 文件版本 `3.9.0`，NSIS `DisplayVersion=3.9`。
- 全量回归 `_tools\run-full-regression.ps1 -StrictClean`：**11/11 PASS**（Prettier、ESLint 0 error/1 warning、tsc、bun 355 tests/777 expects、Vite 生产构建、cargo fmt、clippy `-D warnings`、cargo test 705 passed/3 ignored、Android aarch64 check、Gradle JVM 单测 33 passed/0 failed）；日志 `_tools\full-regression-39-strict.log`。

## 发布资产

| 文件 | 大小 | SHA256 |
| --- | --- | --- |
| `AudioGo-3.9-Setup.exe` | 4,800,463 B | `E793C24EBC2EEB2E7D995D54B7C547B3C2A8992696E8EDFA8C84F7FEE8089102` |
| `AudioGo-3.9-portable.exe` | 11,917,312 B | `9A0FAAAA483F35009D6AAA28BEA4689B257D3B3AE9A742E150ED31F967104ABC` |
| `AudioGo-3.9-android-arm64.apk` | 19,840,652 B | `614012C7B7D4848FA76BD2E5991B0BB58B15685916CC048CB2ED2A768E6D527B` |

GitHub Release：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v3.9`