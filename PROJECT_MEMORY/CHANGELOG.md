# Project memory changelog

## 2026-12-23（第三十八轮）— 2.4：提示音等幅加长、AGC 减缓、眼镜麦识别链路排查

- 排查：连眼镜实测 3 轮自动麦全走眼镜，无重连；PC 虚拟麦探针在提示音期间最大 -68 dB，无提示音泄漏；原始说话段 -25~-32 dBFS RMS；`STREAM_VOICE_CALL` 索引恒 3、6 条 cue 均绑 1154，不是系统音量乱跳。
- 提示音：SCO 启动吞前 100–200 ms，原 320/260 ms 平坦段导致实际听到长短不一致；2.4 改为 460/400 ms，尾静音 560→420 ms（总长 880/820 ms 不变），开始/结束统一 `peakDb=-34.9`。
- 识别处理：AGC 范围 ±12→±6 dB，起音 .40→.15、释放 .06→.025；蓝牙跳过额外 NoiseSuppressor（日志 `ns=false`）；presence 3.8→4.5 dB、shelf 约 2.5 dB。离线 154 s 实录回放：限幅介入 0.45%→0.36%，无削波。
- 验证：JVM 单测 18/18；构建成功 versionName 2.4 / versionCode 2004000；真机提示音时长/设备/峰值逐条核对通过；测试后播放、前台服务、妙想桌面均保持。探针未包含用户实际说话，识别最终效果待用户实测；已说明 HFP 窄带与眼镜门限为硬限制。
- 产物：`Downloads\doubao\AudioGo\2.4\AudioGo-2.4-android-arm64.apk`，19,804,604 bytes，SHA256 `5953D3B3490A2DC6A38FE1CE6D2C096C6BB1C54DA3753BB245E1091DF118F4DA`；旧 2.3 删除。

## 2026-12-23（第三十七轮）— 2.3：全量测试查漏补缺，修复自动待命 FGS 超时与 semver

- **2.2 隐藏回归**：`ARM_AUTO_MIC` 用 `startForegroundService`，但 `showMicrophoneOnlyNotification()` 未采集时直接返回；无播放会话时 5 秒内不 `startForeground` 会触发 FGS 超时崩溃。2.3 自动待命先用 `MEDIA_PLAYBACK` 类型进入前台（显示“自动待命：电脑开始语音时会自动开启”），采集时用 `MEDIA_PLAYBACK | MICROPHONE`；其他空闲路径 `stopMicrophoneForegroundIfIdle()`；`START_MICROPHONE` 非法 host/port 补 `stopSelf()`。
- **版本号**：`tauri.conf.json` 改 `2.3.0`（修复 `tauri-build` 的 semver 校验失败，`cargo test --workspace` 恢复通过），`package.json` 保持两位 `2.3`；`build-android.ps1` 生成 `versionName=2.3`、`versionCode=2003000`。
- **测试**：前端 354 pass/0 fail；typecheck 通过；lint 0 error/1 warning；Rust workspace 700 passed/3 ignored；clippy 无 error 仅历史 warning；Android JVM 单测最终源码 18 tests/0 failures；历史 Prettier/rustfmt 格式差异未扩大改动。
- **真机**：前台与微信在前台的后台自动麦均为单次启动/提示音/结束/恢复音量 80，无循环嘟嘟；FGS 2→130→2；停麦后播放持续 34 KB/窗、无丢帧；冷启动 ARM_AUTO_MIC 无 FGS 超时/FATAL。眼镜断连，未重测眼镜麦；保留妙想桌面未关闭，方向锁保持 lock 0。
- **产物**：`Downloads\doubao\AudioGo\2.3\AudioGo-2.3-android-arm64.apk`，19,804,600 bytes，SHA256 `F40C1F37FA6A5B70FB6B70924C16076974092E30DC4B6BCB0890D17B4C94425D`。

## 2026-12-22（第三十六轮）— 1.5：开始提示音补偿 18dB、纯两位版本号、设置里的麦克风自动开关

- **开始提示音听不到根因（实锤）**：`ToneGenerator(STREAM_VOICE_CALL, 50)` 构造音量 0.056，但 MIUI 把 `TONE_PROP_BEEP` 按 `USAGE_VOICE_COMMUNICATION_SIGNALLING` 路由成 `AUDIO_STREAM_DTMF`，SCO 下 DTMF 音量源 `volumeSource 8 index 7 volumeDb = -18.0`，有效幅度只有 0.056×0.126≈0.007（比旧自绘 0.05 小约 17 dB），所以三次全听不到。代码改用 `ToneGenerator(STREAM_VOICE_CALL, 84)` → 构造音量 0.398107，乘系统 -18 dB 后约 **0.050**，与旧提示音等响。自动测试本轮因眼镜已断开只走到内置麦路径；等待眼镜重连后复测原生 beep。
- **版本号规则**：用户明确只用两位 `x.x`（1.5、1.6…）。`tauri.conf.json`/`package.json` 改为 `1.5`，`build-android.ps1` 支持两段版本（第三段缺省 0），versionCode=1005000；后续只在次版本递增，不再加第三段或字母。
- **去掉通知「退出」**：按用户澄清撤销 1.4.10 加的麦克风通知「退出」动作，通知栏不额外加功能。
- **设置页「手机麦克风自动开启」开关**：`AppSettings.microphoneAutoStart`（默认 true，持久化到 `gemacast_settings`）；`SettingsDrawer` 新增 `MicrophoneAutoToggle` 与说明；`PhoneMicrophone` 下发 `enabled: microphoneAutoStart`；`MicrophoneAutoStore` 持久化 `enabled`；`MainActivity.configureAutoMicrophone` 在关闭时发 `DISARM_AUTO_MIC` → 不再后台待命；首页保留「立即开启」按钮，手动开麦不受开关影响。
- **构建/验证**：1.5 APK 构建成功（18.89 MB，CN=AudioGo，versionName=1.5/versionCode=1005000），已覆盖安装；UI bundle 确认包含「手机麦克风自动开启」；冷启动磁贴重放连接正常，停止提示音/媒体音量正常；方向锁前后 0/0。

## 2026-12-22（第三十五轮）— 1.4.10：磁贴冷启动重放 TILE_START、麦克风通知加「退出」

- **电脑搜不到的直接原因**：测试后 23:17 把 PC 端 `Audio-Go.exe` 杀了没拉起来；23:26 已重新启动（PID 10624），手机自动连回 192.168.0.31，媒体播放通知恢复。以后测完不再把 PC 端留着关闭。
- **磁贴冷启动 bug**：`MainActivity` 收到 `ACTION_TILE_START` 只打日志，从未把命令交给前端；冷启动后若前端没自动连，就会“闪一下无播放器”。`MainActivity` 新增 `replayTileStartViaIpc()`：冷启动后每 500 ms 向 `.ipc_port` 重放 `TILE_START`（最多 20 次/10 s，已连接或 Activity 销毁即停）；`AudioGoTileService.sendIpcCommand()` 热路径也改为最多重试 6 次×350 ms，覆盖 JS 监听器未就绪窗口。
- **麦克风通知退出**：`buildMicrophoneOnlyNotification()` 增加「退出」动作（action `EXIT_APP`）；`GemaCastService` 收到后 `disarmAutoMicrophone()`、必要时 `stopStreaming()`、移除通知、`stopSelf()` 并在 300 ms 后结束进程，真正关闭 APP 而不是继续自动待命。
- **版本**：`1.4.10` / `versionCode 1004010`，构建通过（18.89 MB，CN=AudioGo）。
- **测试**：`am force-stop` 冷启动后 `am start ... ACTION_TILE_START`：03.271 `onCreate tileStart=true` → 03.272 `replayed TILE_START over IPC port=... attempt=0`（重放至 attempt=7）→ 06.939 Rust `connect_to_streamer` → 07.193 `SYNC_PLAYING` → 通知标题 `AudioGo`、文案 `正在接收电脑音频…`；方向锁前后 0/0。`cmd statusbar click-tile` 在锁屏状态不会拉起 Activity（系统限制），亮屏单次点击按同一 `startActivityAndCollapse` 路径执行；热态点击 running=true 会正确 `USER_DISCONNECT` 并退出进程。`EXIT_APP` 因服务未导出无法用 adb 直接触发，代码路径编译通过，需用户点通知按钮实测。

## 2026-12-22（第三十四轮）— 1.4.9：原生系统「嘟」开始音、快速切换竞态保护、纯数字版本号

- **开始提示音系统原生**：`MicrophoneCapture.kt` 新增 `startNativeReadyBeep()`，用 `ToneGenerator(STREAM_VOICE_CALL, 50)` 播 `TONE_PROP_BEEP`（复用实例，`startTone` 放独立线程不阻塞采集）；实测 `volume=0.056234`（参数 50，符合系统对数音量曲线），约 85 ms，走已有 primary SCO 输出，不新建 AudioTrack/SCO 线程。创建失败才回退旧 1568 Hz 水滴。
- **快速开关保护**：companion 增加 `currentActiveCapture`，旧 capture 清理检测到已被新 capture 取代时跳过结束音/路由释放/媒体恢复；结束音等待每 20 ms 可中断；媒体静音状态跨实例共享 owner+generation，旧恢复 Handler 不覆盖新 capture。停止提示音仍为 SCO 880 Hz 720 ms 音轨，仅加中断保护。
- **纯数字版本号**：`1.4.8a–o` 确认为内部标签（APK versionName 一直 1.4.8），本版正式为 `1.4.9` / `versionCode 1004009`，后续只用纯数字递增。
- **实测**：23:17 自动麦 PC demand 38.446 → route ready 38.952（503 ms）→ native beep queued 38.997 → ToneGenerator volume=0.056234 38.999 → setVolume 0.056234 39.006 → started 39.050（按下到响 0.60 s）；冷轮次 route ready 1171 ms、beep 约 1.25 s（旧自定义轨约 1.6 s）。方向锁前后 0/0，APK 18.89 MB / CN=AudioGo，已覆盖安装。
- **未解决**：结束提示音音量随 SCO/JA 路径仍有轻微波动，沿用旧 880 Hz 轻声；方向锁外部触发源仍未抓到，实测前后保持 0/0。

## 2026-12-22（第三十三轮）— 提示音真就绪/全损半音/尾静音防截断，1.4.8o 真机

- **戳破假预热**：1.4.8m 逐帧日志显示内置 `AudioRecord` 在 `startBluetoothSco/setCommunicationDevice` 期间 `read()` 阻塞约 1.3 s；1.4.8k/l 所谓“预热 0.6 s 可说话”只是 PC socket 连上，实际听到开始音后仍有约 1 秒空窗。删除预热线与 A2DP 提前开始音。
- **1.4.8o 最终流程**：按下立即静音并立刻握手 → 眼镜路由就绪/录音已启动后，后台在 SCO 播 03 后半截 ping（start 1568 Hz 150 ms / stop 880 Hz 150 ms），PCM 带 560 ms 尾静音、整轨保活 720 ms 且等待循环忽略中断，解决半截/时有时无；握手途中停止则回 A2DP 等 750 ms 补播。
- **音量防归零**：静态 `lastKnownMediaVolume` + `ensureMediaAudibleForCue()`，上一次恢复未完成导致媒体音量为 0 时先恢复再保存/静音，避免提示音被静音/恢复成 0。
- **实测 1.4.8o 两次（眼镜已连）**：press 22:50:07.576 → mute 07.625 → SCO active 09.026 → route ready 09.077 (1.50 s) → recorder 09.147 → start ping started 09.175 (1.60 s, device 2959) → stopped 09.979；stop demand 16.723 → ping started 16.782 → stopped 17.584 → release 17.786 → volume 0→30。第二次 press 58.291 → route ready 59.748 (1.457 s) → ping started 59.896 (1.605 s)；stop ping started 07.530 720 ms。方向锁 0/0；APK 18.87 MB，PID 13182 冷启动。
## 2026-12-22（第三十二轮）— 眼镜麦默认/全自动麦克风/停麦自动恢复，发布 1.4.7

- **默认眼镜麦 + 固定方案**：`MicrophoneConfig.preferBluetoothMic` 默认回 `true`；`MicrophoneAutoStore` 只持久化 pcId/host/port，`FIXED_CONFIG` 固定 0 dB/limiter/NS/AGC/无 AEC/`MIC`/autoYield/autoResume/`preferBluetoothMic=true`，忽略旧版偏好；`PhoneMicrophone.tsx` 删除全部设置项，只留自动状态/电平/立即开启按钮。
- **开麦静音 + 可靠恢复**：`MicrophoneCapture` 采集前保存 A2DP 音量并静音（`muteMediaForCapture`），停麦清理路由后 `restoreMediaVolumeAfterCapture` 立即及 +150/+400 ms 复查写回；`prepareInputRoute` 眼镜断开回退时触发 `onBluetoothRouteReleased` 重建播放流；`startMicrophoneCapture` 忽略旧 intent extras 固定用 `FIXED_CONFIG`。
- **响应与预热**：`AUTO_MIC_DEMAND_TIMEOUT_MS` 1500→450 ms；`mic_demand_beacon.rs` 停止状态重复发 3 次；`createPreRollRecorder` 改用 `AudioSource.MIC` + 默认内置麦（旧版 VOICE_RECOGNITION + 固定首个内置麦实测低约 30 dB）。
- **实测**：PC 1.4.7 已覆盖安装运行；测试 `in_use=true` 11:53:45.604 → 反连 45.729（约 125 ms，对端手机仍 1.4.6），`in_use=false` 54.621 → 断开 54.629（约 8 ms）；`AudioSend` expired_frames=0/max_frame_age≈10 ms，自动档位维持 30 ms。前端 354 pass、typecheck 通过；PC cargo test 87 pass。Android 构建通过但手机 USB ADB 断开，1.4.7 APK 尚未安装真机实测。
- **发布物**：归档 `Downloads\doubao\AudioGo\1.4.7\`——Setup 4,799,914 B `D108F9D1…7D2A5`；portable 11,915,264 B `731B0C81…4E9`；APK 19,787,640 B `3ED95E43…E1F4`（versionName 1.4.7 / versionCode 1004007）。

## 2026-12-22（第三十一轮）— 自动麦克风默认内置麦/开麦不再降质/停麦重建播放流，发布 1.4.6

- **默认内置麦**：`MicrophoneConfig.preferBluetoothMic`、`START_MICROPHONE`、`MainActivity.configureAutoMicrophone`、`PhoneMicrophone.INITIAL_STATE/DEFAULT_MIC_SETTINGS` 默认改 `false`；`MicrophoneAutoStore`/`PhoneMicrophone` 加 `prefer_builtin_146`/`preferBuiltin146` 一次性迁移旧用户的 `true` 到 `false`，设置里仍可手动切回眼镜麦。
- **开麦静音媒体 + 停麦重建播放流**：`MicrophoneCapture.muteMediaVolumeOnSco()` 进入 SCO 时保存并把 `STREAM_MUSIC` 置 0，退出恢复原 SCO 桶值；`captureLoop` finally 在释放通信路由后回调 `onBluetoothRouteReleased`，`GemaCastService` 发 `OUTPUT_ROUTE_CHANGED` 通知 Rust `run_output_route_restart_loop` 重建会话/AAudio 流（修复停麦后旧流仍绑死 SCO 导致无声）。
- **PC 轮询**：`mic_demand_beacon.rs` `POLL_INTERVAL` 100→50 ms，`IDLE_BEACON_EVERY_TICKS` 50→100。
- **实测（1.4.6）**：PC `in_use=true` 10:10:14.729 → 手机自动采集 18:10:15.677（手机钟快约 0.95 s）→ PC `Android microphone connected` 10:10:14.810，约 80 ms；`preroll_test3.wav` 0–1 s RMS -30.0 dBFS/峰值 -8.4 dBFS，2–4 s 持续有语音电平，前 1 秒不再空白。收音中 `dumpsys audio`：`Active communication device: bt_a2dp`、`STREAM_MUSIC Muted:false/streamVolume:30/Devices:bt_a2dp`；日志 `Mic level route=手机内置麦克风`；无新增 SCO 路由。停止后 18:10:24.805 `demand ended -> auto capture stopped`，PC 10:10:23.769 断开。
- **验证范围**：自动内置麦真机实测通过；眼镜麦手动模式（静音媒体、停麦重建播放）编译通过未真机切换实测。前端 `bun test` 354 pass / 0 fail。
- **发布物**：三资产归档 `Downloads\doubao\AudioGo\1.4.6\`——Setup 4,800,009 B `7C93F557…F25053`；portable 11,915,776 B `EA02706F…C4AC4F`；APK 19,793,568 B `7A7F205D…B7847B`（versionName 1.4.6 / versionCode 1004006，CN=AudioGo，16 KB 对齐）。PC 已静默覆盖安装运行 1.4.6，手机已 `adb install -r 1.4.6`。

## 2026-12-22（第三十轮）— 自动麦克风吞字/开麦无声/识别增强修复，发布 1.4.5

- **100 ms 需求检测 + 立即 stop 信标**：`mic_demand_beacon.rs` POLL 500→100 ms；修复 `last_in_use` 提前赋值导致停止后等空闲 tick 的问题；手机 `AUTO_MIC_DEMAND_TIMEOUT_MS` 3500→1500 ms；`GemaCastService.startMicrophoneCapture` 先启动采集线程再刷新通知，省约 100–200 ms。
- **内置麦预热防吞字**：`MicrophoneCapture.createPreRollRecorder()` 在 `activateBluetoothRoute()` 等 communicationDevice（约 0.6–1.3 s）期间先用 `TYPE_BUILTIN_MIC` 录音并通过同一 TCP socket 发送；眼镜 SCO 就绪后停预热、切 `AudioRecord` 蓝牙输入继续同一连接；`ownSessionIds` 忽略自身会话，停止后不残留 SCO。
- **开麦时无声**：实测开麦后 MIUI 将 `STREAM_MUSIC` 的 `bt_sco_hs` 桶置 0 使 AAudio 播放静音。`activateBluetoothRoute` 进入前保存 A2DP 媒体音量，SCO 设备选定后将 `STREAM_MUSIC` SCO 桶提升至相同等级（至少 1）；停止时清除 communicationDevice 前恢复切换前 SCO 桶值。实测开麦有声音、停止 1 s 内 `Active communication device` 回 `bt_a2dp`、`Muted:false`。
- **语音清晰度增强**：`MicrophoneDsp.kt` 新增 `applyVoiceClarity`（90 Hz HP Q0.707 + 2.4 kHz peaking +3.5 dB Q0.9 + 4 kHz high-shelf +2 dB slope 0.7，biquad TDF-II，接原有软 AGC/限幅）；基于 154 s 眼镜实录评估 2–4 kHz 3.2%→6.5%、1–2 kHz 7.7%→9.9%。
- **开发期 DSP 缩放 bug**：新增 EQ 后归一化输入转为 Double，输出时曾漏乘 32767 导致 PCM 近乎全 0；已修为 `filtered * 32767 * totalGain * limiterGain`，真机 PC 录音 `preroll_test3.wav` 验证：0–1 s 内置麦 rms -64.3/peak -38.6 dBFS，2–3 s 眼镜麦 rms -72.5/peak -42.2 dBFS；蓝牙 `inPeakDb` 可到 -78（安静时眼镜麦有语音门限输出全 0，属正常）。
- **真机时序**：PC `in_use=true` → 手机 `auto capture started` 约 40–100 ms；预热开始 `41.882` → 蓝牙通信设备选定 `42.507` → 预热结束切蓝牙 `42.652`；停止 `50.973` → SCO 媒体音量恢复 `50.989`。
- **延迟现象复盘**：后台 Android Rust 构建占满 CPU 时 PC `Frame expired at send deadline age_us=109078`，手机接收断流 123 ms 并 starve 199 ms，抖动缓冲 `effective_target` 由 6 帧（60 ms）升到 16 帧（160 ms）；构建结束负载消失后自动回落到 3 帧（30 ms）。日志能看到 PC 采集→发送→手机接收→jitter buffer 部分，A2DP 耳机自身硬件缓存不在日志里。
- **发布物**：三资产归档 `Downloads\doubao\AudioGo\1.4.5\`——Setup 4,800,281 B `CBC230A2…F558D4`；portable 11,915,776 B `D16971D2…3501B9F`；APK 19,793,636 B `48AA098E…05AC28A`（versionName 1.4.5 / versionCode 1004005，签名 CN=AudioGo，16 KB 对齐）。PC 已静默覆盖安装并运行 1.4.5；手机已 `adb install -r` 1.4.5 最终包。
- **方向锁**：测试前误关闭后被用户发现，已用 `wm user-rotation lock 0` 恢复 `accelerometer_rotation=0`、`user_rotation=0`；测试结束后再次核对仍为 0。以后动手机前后必须核对，不再碰方向锁。

## 2026-12-20（第十四轮）— v1.3.0 发布：版本号定 1.3.0，三资产上线 GitHub Release，PC 已覆盖安装

- **版本号 1.2.0 → 1.3.0**：`Cargo.toml`（workspace）/ `Cargo.lock`、`version.txt`、`.release-please-manifest.json`、`gemacast-mobile/package.json`、`tauri.conf.json`、`tauri.properties`（`versionName=1.3.0`、`versionCode=1003000`）、`wix/nsis/AudioGo.nsi`（DisplayVersion 1.3.0）。APK `aapt2 dump badging` 实测 `versionCode=1003000 versionName=1.3.0`。
- **文档**：根 `CHANGELOG.md` 新增 1.3.0 段（旧 1.2.0 草稿标题改为 `1.2.0 (2026-12-19)`）；新增 `PROJECT_MEMORY/RELEASE_NOTES_1.3.0.md`；`PLAN_1.3.md` 改名 `PLAN_1.4_5MS_FRAMES.md`（1.3.0 号被本轮占用，5 ms 帧方案顺延 1.4）。
- **发布提交** `bf44688b47031be49ae07a3b3ee19b084fe8d9e9`（113 files；首次入库 `makeup_gain.rs`、mobile `logging.rs`、adaptive icon 资源、release keystore、`tray-128.rgba`、根 CHANGELOG/RELEASE_NOTES），分支 `release/1.3.0` 已推；annotated tag `v1.3.0` 已推（`release.yml` 的 `push.tags` 已在 388cbac 删除，不会触发 cargo-dist）。
- **Release** `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v1.3.0`，id `489247540`，draft=false、3 资产 state=uploaded、GitHub digest 与本地 SHA256 一致：
  - `AudioGo-1.3.0-Setup.exe` 4,743,248 B `A7F35327318D790BB4CA43429C90D738DE5F4DFB4D5BE5C16CC2F3085B6E1603`
  - `Audio-Go-1.3.0-portable.exe` 11,727,872 B `2C4F9146A65EC8ACA945474FC6EF3D7754C832E964AB21363996CFC1B3C3074D`
  - `AudioGo-1.3.0-android-arm64.apk` 19,618,448 B `51D0DB93DF162869C176D7CFF70596AA62652073355EB1A336238E8D88BCFCFA`（release 签名 CN=AudioGo；build-android.ps1 已验证 assets/index.html + hashed bundle + release .so 字节一致）
- **回归（最终树）**：core `cargo test --lib` 502 pass / 0 fail / 2 ignored；mobile host check exit 0；Android-target check exit 0；`bun test` 368 pass / 0 fail；`tsc --noEmit` exit 0。
- **本机装机**：PC `Setup /S` exit 0 → `C:\Program Files\Audio-Go\Audio-Go.exe` SHA256 = `2C4F9146…C3074D`（== portable），卸载注册表项 `AudioGo 1.3.0`，进程已拉起（pid 22812，00:29:33 起，`%APPDATA%\gemacast\audiogo.log` 已写入）。手机发布时 ADB 未连接；10:57 连上后 `adb install -r` 1.3.0 成功（1003000），自动连回 PC 192.168.0.29 并锁屏后台播放，采样 3611 包 0 丢失、max_delivery_gap 12–14ms、PC expired_frames=0/queue=0/backlog_expedites=0（源静音 fmt=sil）。
- **产物归档** `C:\Users\Administrator\Downloads\doubao\AudioGo\1.3.0\`；`_build` 已清；`_tools\release-1.3.0.ps1` 为本次 REST 上传脚本（token 走 Git Credential Manager，不落盘）。


# Project memory changelog

## 2026-12-19（第十三轮）— 真机日志复查：发包队列积压 / 自动补偿震荡与启动慢 / Under-delivery 误报 / exclusive 被拒定案 / 闪窗监测

- **发包 pacer 队列积压（隐藏的 +25–40 ms 延迟）**：`[AudioSend] Window` 15:06 后 `max_queue_depth` 长期 2–4、`max_frame_age_us` 27–41 ms（健康时 qd=0、age 2.6–3.3 ms）。根因：`PacketPacer::sent()` 迟到后把 deadline 重锚到 `now+period/2`，丢掉的几毫秒永不追回；生产 100 帧/s、消费 <100 帧/s 时队列随机游走后滞留，且 UI 的“路径估算”不含这段积压。修复：`packet_pacer.rs` 新增 `expedite(now)`（`if self.deadline > now { self.deadline = now }`）+ 单测 `a_late_frame_should_pull_the_deadline_forward_to_now`；`udp_audio_sender.rs` 新增 `BACKLOG_EVIDENCE=5ms`，接收分支 `recv_age>=5ms` 就 `backlog_expedites+=1; pacer.expedite(received_at)`，report 多打 `backlog_expedites=`。实测（新 PC 版）：`max_queue_depth=0、backlog_expedites=0、max_recv_age_us 10–217µs、expired_frames=0`。
- **自动响度补偿 AutoMakeupGain 重写（`makeup_gain.rs`）**：旧版慢升 τ1.5s/快降 τ0.12s + 无死区 + 逐帧触发 → 17.5–24 dB 持续震荡（15:06 后 345 条 `Auto makeup gain`，Σ|Δ|=350.8 dB，每分钟 14–58 条），听感音量“呼吸”。新版：功率包络 attack τ1s / release τ4s、死区 1.5 dB、slew 3 dB/s 升 / 8 dB/s 降、逐帧峰值守卫 ≤0.98 不变、日志节流（|Δ|≥1.5 dB 且 ≥10 s，`capture_instance.rs` 加 `last_gain_log`）；**首个 200 ms（INIT_FRAMES=20）用平均功率一步算出初值直接跳变**（原实测 25 s 才爬到 11.2 dB，稳态应 17–24 dB），之后再交给死区+slew。测试 9 条（含新增 `gain_does_not_breathe_on_bursty_speech_like_input`、`the_two_ceiling_constants_agree`、`the_first_estimate_lands_within_a_few_frames`）。
- **`[JitterMgr] Under-delivery` 空闲后误报**：15:07/15:11/15:12/15:14 四次（如 `122 arrivals vs 434 expected over 4342ms`）全是暂停（callbacks 停）→ `trigger_reset()` 未重置 `LogWindow.started_at` 致窗口跨过静音期。修复 `jitter/manager.rs::trigger_reset()`：`mem::take(&mut self.log_window)`，把 tally 的 stale_rejects/skipped_frames/flush_discards/shed 折入 `diagnostics::add_dropped_frames`、`inserted_frames.round()` 折入 `add_replayed_frames`，再 `stats.take_arrival_count()` 清零；新测试 `stream_reset_restarts_the_depth_log_window`。
- **exclusive 被小米系统拒（定案：不是参数问题）**：手机 logcat 每次建流都打印 `D/AudioStreamBuilder: UseAAudioApp mClientName :com.apir.gemacast()` → `final mmap policy is 1`（NEVER）→ `D/MiAudioPolicyManager(2350): Remove AUDIO_OUTPUT_FLAG_RAW and AUDIO_OUTPUT_FLAG_MMAP_NOIRQ for app[com.apir.gemacast] forbidding ull track route`。设备本身支持（`aaudio.mmap_policy=2`、`aaudio.mmap_exclusive_policy=2`、`/vendor/etc/audio_policy_configuration.xml` 有 `mmap_no_irq_out` i16/stereo/48000，dumpsys 路由存在），我们请求的 i16/stereo/48k/LowLatency 与 profile 完全一致。`stream.rs` 的 `supports_exclusive_mode()` 加 `AAUDIO_USAGE_GAME` 第二探针，实测仍 `granted=false, sharing=Shared, format=I16, rate=48000Hz`。结论：MIUI 按包名删第三方 ULL/MMAP 路由，无 root 无法绕过；Shared + LowLatency 仍走 fast path（`burst=192 frames (4ms)、granted=384 frames (~8ms)`）。
- **闪窗复查 + 新记录器**：审计了计划任务（只有 NetWatch_P2_KeepAlive 的 wscript 与 AMD cncmd）、Run 键、启动目录、WMI 永久订阅（只有 SCM 事件转存）；用 25 ms 轮询 `EnumWindows` 实测 NetWatch `wscript → powershell -WindowStyle Hidden` 全程 6 s 无可见 `ConsoleWindowClass` 窗口；未找到现成周期源。新增 `Downloads\doubao\flashwatch\`：`flashwatch.ps1`（v2：50 ms 轮询新进程，发现 cmd/powershell/pwsh/wscript/cscript/conhost/mshta/WindowsTerminal/OpenConsole/node/bun 记录 pid、父进程、hwnd、title、命令行到 `flashwatch.log`；本机 `Register-WmiEvent Win32_ProcessStartTrace` 注册成功但 0 事件，改轮询）、`flashwatch_launch.vbs`（wscript Run 0 隐藏拉起）、登录计划任务 `FlashWatch_Recorder`（action=wscript.exe //nologo //B）；已自测记录到测试 cmd/powershell。下次再闪直接看该日志定位。
- **验证汇总**：gemacast-core `cargo test --lib` **502 pass / 0 fail / 2 ignored**；Android-target `cargo check -p gemacast-core --lib --target aarch64-linux-android` exit 0；mobile host check 本轮未重跑，但 APK 已成功产出（编译通过）。
- **装机**：PC Setup（23:47 重打并 `/S` 安装，installed exe SHA256 `77DDA318…59F539` == target\release\Audio-Go.exe）已重启运行；APK（19,618,444 B，SHA256 `5D79B421…F2A843BF`）23:43 `adb install -r` 并启动、15:43:13 自动连上 192.168.0.29。产物归档 `1.2.0-fix10\`：`AudioGo-1.2.0-fix10-Setup.exe` 4,743,796 B SHA256 `1C618C2A…26D3298`；`AudioGo-1.2.0-fix10-android-arm64.apk`。
- **未验/待办**：23:47 后手机拔线（`adb devices` 为空），makeup gain 首 200 ms 一步收敛只过单测未再真机实测；手机端 starvation/conceal 在修 pacer 后的统计未取到新样本（上一版 15:43 只跑了 25 s 语音）；1.2.0 等用户说“1.2 可以了”才 commit/push/release。

## 2026-12-19（第十二轮）— 锁屏恢复/不增益音小/暂停恢复重建/自动档防抖/手机端日志文件/安装器覆盖旧 exe

- **锁屏切回掉成“仅搜索到”**：WebView 被系统重建/回前台时 Rust 会话还活着，前端 `reconnectOnAppOpen` 只认自身状态 → 被 `discovery.start` 压回 Listening。
  Rust：`AudioService::active_session_info()`（`gemacast-mobile/src-tauri/src/services/audio/service.rs`）+ `get_active_session` 命令（`commands.rs`，Tauri async 命令带 `State<'_>` 必须返回 `Result<Option<ActiveSessionSnapshot>, String>`）+ `lib.rs` 注册；
  TS：`tauri-bridge.getActiveSession()`、`connection-controller.reconnectOnAppOpen()` 先问后端，活会话直接 `adoptActiveSession()`（还原 Playing/Connected、设备卡、链路对、link refresh），否则走原重连；`discovery-controller.start()` 不再把活跃状态压回 Listening。connection/discovery 控制器单测已加。
- **暂停→恢复掉 Oboe fast path（burst 192→960）**：`stream.rs` 新增 `frames_per_burst()`；`playback_worker.rs` 记录 healthy burst 基线，恢复后 `burst > 2×基线` → `[Oboe] Restart left the fast path (burst grew); rebuilding output stream` → 用 `StreamRebuilder` 重开流并换 `PacketProducerSlot`（`packet_receiver.rs`）→ `[Oboe] Rebuilt stream burst after resume`；`listener.rs` 提供 Android 专用 rebuild 闭包（新 ring 只在开流成功后发布）。
  真机复验（22:36:55 源空闲挂起后恢复）：`[Playback] Starting output stream` → `[Oboe] Output buffer: burst=192 frames (4ms), requested=384, set_ok=true, applied=384, granted=384 frames (~8ms)`，恢复后仍在 4ms fast path；重建分支留作兜底。
- **不增益时声音巨小**：新增 `gemacast-core/src/stream/streamer/makeup_gain.rs`（`AutoMakeupGain`：目标 RMS 0.18≈−15 dBFS，只升不降，上限 +24 dB，静音不动，慢升 τ1.5s / 快降 τ0.12s，逐帧峰值守卫 ≤0.98，6 条单测）。`capture_instance.rs` 每帧处理后送入编码器，稳态增益变化 ≥1 dB 打 `[Capture] Auto makeup gain X dB`。
  真机实测：PC 主音量 2.6% 且 muted 时手机 `avg_rms` 0.0237–0.0671 / `max_rms` 0.06–0.14（修复前同条件 0.005–0.009 / 0.04–0.058），约 +12–17 dB；`pitch_conceals=0`。
- **`is_auto_sentinel` 精确匹配 auto 默认配置**（`domain/types.rs`）：以前 `peak_decay_halflife_ms==0 && static.is_none()` 就把 JS 自动档算出来的 `20ms/400ms/None` 也当 sentinel 覆盖回 30ms（UI 却显示 20ms/2帧）。现在只认 presets 默认形状（25/1000/0/0.25/None），加测试。真机：`update_jitter_config: min_depth=20ms, cap=400ms, static=None` 被原样接受。
- **自动档 10ms↔20ms 来回跳**：手机日志抓到 `update_jitter_config` 在 `20ms/2帧(auto)` 与 `10ms/1帧(static)` 间 15–100s 来回切（22:36:33 / 22:37:08 / 22:38:48 / 22:39:03 / 22:40:13），每次 `Config changed` 都会重预缓冲 + `Flush` 丢 1–2 帧（10–20ms 音频）。根因：`ultraEligible` 门限 jitter≤2ms 无迟滞，而 jitter 是整毫秒 EMA，2–3ms 抖一下就把 1 帧打回 2 帧、干净 60s 后再降回来。修复：`auto-preset.ts` 新增 `ultraHoldEligible` + `AUTO_ULTRA_HOLD_JITTER_MS = 4`——已在 1 帧时 jitter≤4ms 且丢包<0.5% 保持 1 帧；超出保持带才按原路径（1 帧差需 2 次连续样本）升回 2 帧；入门限不变（≤2ms×3 次+60s 冷却）。加 1 条测试（bun 368 pass）。
- **手机端滚动日志文件（用户建议）**：`gemacast-mobile/src-tauri/src/logging.rs`（`RollingFileWriter`），Android 端 tracing 双写：logcat + `/storage/emulated/0/Android/data/com.apir.gemacast/files/logs/audiogo.log`，8 MiB 轮转 → `audiogo.1.log`；`adb shell` / `adb pull` 直接读，不怕 logcat 被 MIUI audit 刷爆或误 `logcat -c`。内容同 logcat 的 Rust 日志（1Hz `[JitterMgr] Depth`、`[AudioReceive]/[AudioSend] Window`、状态切换、`[Capture] Auto makeup gain` 等）。**启动顺序坑**：Rust 直接 `create_dir_all` 建 `/storage/emulated/0/Android/data/com.apir.gemacast` 失败（app 不能 mkdir 自己的 top-level `Android/data/<pkg>` 目录，只能由 framework 的 `getExternalFilesDir()` 建），22:53 那版 APK 装后日志文件没生成；改法：① `MainActivity.kt` `onCreate` 在 `super.onCreate` 前 `getExternalFilesDir(null)?.let { File(it, "logs").mkdirs() }`；② `RollingFileWriter` 改为惰性打开（首次写时 `Option<Sink>::open`，失败不缓存错误、下次写再试），`lib.rs` 固定挂上 file layer。重打 APK 后已验证 `files/logs/audiogo.log` 生成且写入。
- **NSIS 静默安装覆盖旧 exe 失败**：`wix/nsis/AudioGo.nsi` Install 段复制前 `ExecWait "$WINDIR\Sysnative\taskkill.exe" /IM Audio-Go.exe /T /F`，并写诊断日志 `Stopped running instance (taskkill exit code: $0)`。此前旧进程锁 exe → NSIS `File` 静默跳过，安装器 exit 0 但 exe 没变（hash 对比发现）。重打 Setup 4.52 MB SHA256 `6B6BCD54D45BC9A188C816C321DD9E240BD8BB5F606227E0B983205430DA191B`，/S 安装后 hash 与产物一致。
- **验证汇总**：core 497 tests pass（含 makeup 6 条）；mobile host `cargo check -p gemacast-mobile --lib` exit 0；Android-target `cargo check -p gemacast-core --lib --target aarch64-linux-android` exit 0；bun test 368 pass；tsc exit 0；真机（小米 13U，新 APK）自动重连、`arrivals=100 played=100 unplayed=0 skips=0 pitch_conceals=0 conceal_run=0`、`max_delivery_gap_us≈13ms`；PC `expired_frames=0`、`max_recv_age_us≈20–30µs`、`max_queue_depth=0–1`。**fix9 重打 APK**（含日志修复，SHA256 `26AB6CCD66B10EEF733B78831D5428A98DEE16F2D57A52F313D8A2296F8487CB`，19,615,468 bytes）已 `adb install -r` 并启动：`/storage/emulated/0/Android/data/com.apir.gemacast/files/logs/audiogo.log` 生成成功（23:06，adb shell 可直接 head/tail/grep）；自动重连后 `update_jitter_config: min_depth=20ms, cap=400ms, static=None` 仅 1 次，随后 >90s 无 `Config changed`；期间一次 starvation（`max_gap=16.8` 帧≈168ms，PC `expired_frames=0`、`max_queue_depth=3`），自适应深度 2→22→…→4 自动回升/回落，档位未切。手机当时锁屏（MIUI 拒绝 adb input 注入，无法解锁），WebView 侧自动档决策是否在线未实证（hold band 由单测覆盖）。
- **待办/未验**：图标外观用户未确认；锁屏 WebView 重建→adopt 仅单测（adb 无法锁屏/无法强制 WebView 重建）；自动档 hold band 真机解锁态待用户用起来后看日志确认；fix9 已归档 `1.2.0-fix9\`（APK+Setup）；git 未 commit/push（等用户说“1.2 可以了”）。

## 2026-12-19（第十一轮）— 叠字根因：Windows 15.6ms 定时粒度，PC 启动 timeBeginPeriod(1) 修复

- **现象**：1.2.0 叠字（pitch conceal 重复上一帧）比 1.0 还重。
- **仪器证据（修复前）**：PC `[AudioSend]` 每秒 `expired_frames=16-20`、`max_queue_depth=4-5`、
  `max_recv_age_us=38-41ms`、`Frame expired at send deadline deadline_lag_us=7.7-14.9ms`；
  采集侧 `[CaptureLoop] wakes=100 frames=100 max_backdate_us=0 max_wake_gap_us=10.1ms`（正常）。
  手机 `[AudioReceive] observed_sequence_loss_percent=12.8-14.2`、`[JitterMgr] arrivals=77-88,
  played=60-70, skips=15-19, pitch_conceals=24-30, conceal=20-44% of 50 callbacks`。
- **根因**：发包任务的 10ms 节拍由 `tokio::time::sleep_until(pacer.deadline)` 驱动。Windows 默认
  进程定时粒度 15.6ms：实测 `10×Thread.Sleep(5)` 默认 146ms，`timeBeginPeriod(1)` 后 51ms，
  `timeEndPeriod(1)` 又回 157ms。每次 sleep 超时 7-15ms → 发包循环只有 ~82 帧/秒而采集 100 帧/秒
  → 排队超过 `MAX_SEND_AGE=40ms` 的帧每秒被扔 16-20 帧 → 手机每秒只有 ~82 个唯一序号却按 100 帧/秒
  消费 → 抖动缓冲饥饿 → pitch conceal 重复上一帧 → 听成叠字。
- **修复**：`gemacast-pc/src/main.rs` 的 `main()` 开头（`#[cfg(target_os = "windows")]`）调
  `winmm::timeBeginPeriod(1)` 并持有整个进程生命周期（不调 timeEndPeriod）。
- **验证（修复后，同机同 wav：`_tools\test_speech.wav` + `_tools\play_loop.ps1`）**：
  PC `expired_frames=0`、`max_queue_depth=0`、`max_recv_age_us=10-25ms`、`max_frame_age_us=3.2-4.2ms`；
  手机 `arrivals=100/101, played=100, skips=0, skipped_frames=0, pitch_conceals=0, conceal_run=0`、
  `observed_sequence_loss_percent=0.0`、`effective_target=3`（UI 自动档显示 `20ms/2帧`，不再拉满 120ms/12帧）。
- **只改 PC，不用重装手机 APK**（fix7 APK 继续用）。构建：`_tools\build-nsis.ps1` 产物
  `audiogo-git\AudioGo-Setup.exe` SHA256 `9C532C12AA6762D5508F21B1561E28FFA6501AD33AFF746E85C0012DD883E306`。
- 临时诊断已清：`capture_instance.rs` 的 `[CaptureLoop]` 每秒日志已删回原样；`udp_audio_sender.rs` 保留
  `max_recv_age_us/expired_recv_frames/max_queue_depth` 三个有用计数和最多 5 条的 `Frame expired` warn。

## 2026-12-19（第十轮）— v1.2.0 真正发布：本地构建三资产 + REST 上传，tag 触发已隔离

- **发布链路**（本地机器，非 CI）：
  1. PC：`cargo build -p gemacast-pc --release`（`_tools\build-pc-release.bat` 用 cmd 跑会报
     `'pc' is not recognized`，疑似 .bat 编码问题；改 PowerShell 设 PATH 直接跑 cargo）。
  2. Android `.so`：必须在**纯 ASCII 路径**编译（NDK lld 不接受 `doubao` 的 GBK 字节，
     8.3 短路径和 junction 都会被解析回中文真实路径）。做法是 `robocopy` 仓库到
     `C:\Users\Administrator\Downloads\ag`（排除 target），在那边
     `cargo build -p gemacast-mobile --lib --release --target aarch64-linux-android`。
     还需要把 VS BuildTools 的 `CMake\bin` 与 `CMake\Ninja` 加进 PATH，否则 `audiopus_sys` 报
     `is 'cmake' not installed?`。
  3. 前端 bundle：`bun run build` → 四个文件拷进 `gen/android/app/src/main/assets/`。
     **v1.2.0 早前的 APK 里根本没有前端**（`assets/` 为空，APK 只有 .so），根因就是这一步从没被脚本化。
  4. APK：把 release `.so` 放进 `jniLibs\arm64-v8a\`，在 ASCII 副本里跑
     `gradle assembleArm64Debug -x rustBuildArm64Debug --no-daemon`（跳过 rust 任务，避免它用 debug
     profile 覆盖 release `.so`）。
  5. NSIS：`makensis /NOCD /INPUTCHARSET UTF8 wix\nsis\AudioGo.nsi`，cwd 必须是仓库根。
- **产物**：`AudioGo-1.2.0-Setup.exe` 5.08 MB / `Audio-Go-1.2.0-portable.exe` 12.61 MB /
  `AudioGo-1.2.0-android-arm64.apk` 21.40 MB（versionName 1.2.0、versionCode 1002000、
  label `AudioGo`、native-code arm64-v8a、含 assets 四个文件）。
- **Release**：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v1.2.0`，id `488785538`，
  三个资产 state=uploaded；GitHub 自己算的 `digest` 与本地 SHA256 一致（可作为下载完整性证据）。
- **tag 触发的第二套发布已隔离**：push `v1.2.0` 同时唤醒了 cargo-dist `release.yml`，它看到 Release
  还不存在（race）就另起一条流水线，`host` 阶段会把**已公开的 Release 翻回 Draft** 并重传不同资产。
  本次手动 cancel（run `50445341559`），Release 未被改动（复查 draft=false、3 资产）。随后把
  `release.yml` 的 `push.tags` 触发删除，只留 `workflow_dispatch`（`388cbac`）。
- **`main` 没有快进**：分支保护要求 PR + 2 个必需检查，直推被拒（`Changes must be made through a
  pull request`）。第九轮里"main 快进"的写法是错的，已改。`main` 仍停在 `1961c24`（v1.1.0）。

## 2026-12-19（第九轮）— 自动档改成算连续深度；查漏补缺；发 1.2.0

- `ccb549f`：`auto` 不再"选档位"，改为按实测算连续 ms（`requiredDepthMs`），再换算成帧
  （`framesForMs` = ceil/10）；界面显示真实生效值「20ms/2帧」，reason 写「需要 ≥16ms → 20ms（2 帧）」。
  1 帧走 `staticTargetMs: 10`（`TargetController::reset_for_config` 的 `.max(2)` 让自适应路径坐不到 1 帧）。
  2 帧以上保持自适应 sentinel（`peakDecayHalflifeMs: 0`、无 `staticTargetMs`），`comfortCap = max(400, ms*8)`。
- `e1773bb`：一帧以内的加深不单独触发重配（每改一次 config 会 `is_prebuffering = true` 并可能冲刷到
  1.5×target，换 10 ms 地板不划算）；≥2 帧立即加深，差 1 帧需连续 2 次（15 s 采样）。
- 全仓复核补：`OPUS_FRAME_SIZE = 480`（10 ms）是深度量化粒度，13/17 ms 经 `ms_to_frames_ceil` 都会落到
  2 帧；要让它们真实存在只能把帧长改 5 ms，方案写在 `PLAN_1.3.md`（1.3.0 号已被 2026-12-20 修复版占用，已改名 `PLAN_1.4_5MS_FRAMES.md`），不进 1.2.0。
- 基线：core 485（2 ignored）/ mobile 94 / pc 82 / 前端 363 / typecheck 0 / clippy 0 warning（`--all-targets` 三 crate）。
- 发布：tag `v1.2.0`，Release 上传 Setup / portable / apk 三个资产（实际执行见第十轮；`main` 受分支
  保护没有快进，停在 v1.1.0 的 `1961c24`）。

## 2026-12-19（第八轮）— 延迟回归定案：恢复 10 ms 档 + 自动档可降到 10 ms + 保活改 dither

- 根因：v1.1.0 的 `wired` 是固定 10 ms，1.2.0 在 `9bea44a` 改成固定 20 ms，净多 10 ms；
  采集/发送/pacer/码率默认值均与 v1.1.0 同构，`auto` 在 v1.1.0 下限是 25 ms（更高）。
- `8f579a8`：新增 `ultra`「极低延迟」= 固定 10 ms（`minDepth/cap/staticTarget 10`），排在
  `wired` 之前；`session_keepalive.rs` 的 f32/i16 输出由纯数字零改为 ±1 LSB 伪随机 dither
  （−144 dBFS / ±1 LSB），其余格式不变，新增 2 条测试。
- `af88610`：`auto` 的候选链加 `ultra`，新增 `ultraEligible()`（5GHz + 实测抖动 1–2 ms +
  丢包 <0.5%）与专属 60 s 冷却，需连续 3 次达标；任一次不达标立即回 `wired`，抖动回升立即升档。
  前端 353 → 356 passed。
- 迁移坑：路径搬迁后 `cargo test -p gemacast-mobile` 必失败（`target\debug\build\tauri*` 里
  烧着旧 clone 绝对路径），删掉该目录与对应 `.fingerprint\tauri-*` 后恢复。
- 基线：core 485（2 ignored）/ mobile 94 / pc 82 / 前端 356 / typecheck 0 / clippy 0 warning。
- 未发布：等用户说"可以了"再打 1.2.0。

## 2026-12-18 — 1.2.0 工作分支（未发布）

- 分支 `release/1.2.0`。本地 git 仓库 `C:\Users\Administrator\Downloads\doubao\AudioGo\audiogo-git`，提交序列：
  `34f15fd`(改名/NSIS UTF-8/1.2.0) → `e07505e`(去静音联动、保留叠加调音量) → `9e28969`(删三个开关) →
  `bf3ecb7`(Android 去自动更新) → `4d33df9`(档位自适应重做) → `778ce0f`(增益 -5..+24) →
  `1367e66`(增益测试) → `b0b87df`(自动档定时重测+首页显示) → `46c9a5c`(媒体会话常驻/磁贴/后端兜底/PC 音量轮询/PC 去更新/托盘) →
  `e1cff20`(安装包改名 AudioGo-Setup.exe、清最后一批 Audio-Go 字符串)。
- 2026-12-18 本地验证：`cargo check -p gemacast-pc --all-targets` 通过（唯一 warning 是 core 里 `fetch_update` deprecated）；
  `cargo test -p gemacast-core -p gemacast-pc` = 479 passed / 78 passed / 0 failed；前端 `bun test` = 341 pass / 0 fail，`tsc --noEmit` 零错误。
- 工具链自举：git 2.56.1、Rust 1.100.1 MSVC（MSI 安装版）、cargo（rsproxy 稀疏镜像）、VS BuildTools MSVC + 其自带 cmake 3.31.6、bun 1.4.5。
  JDK / Android SDK / NDK 仍未安装，Kotlin 侧只做了静态审查。
- 新增/改写源码：`core/auto-tier.ts`(+test)、`services/audio/service.rs::refresh_network_link_pair`、
  `services/audio/commands.rs::refresh_network_link_pair`、`services/ipc/server.rs`（整文件重写，含 `CommandRoute` + 4 个路由测试）、
  `AudioGoTileService.kt`、`GemaCastService.kt`（dormant 会话 / 30 分钟保活 / ongoing 通知）、
  `tasks/volume_watcher.rs`（轮询 250ms→100ms）、`tasks/updater.rs`（只剩残留文件清理）、`tray.rs`（版本说明行 + 手机子菜单）。
- 未做/待办：吞字叠字根因（#9）、音质/延迟双约束（#6）、Android 真机与打包验证、1.2.0 Release 发布（用户拍板后才发）。

## 2026-12-04 — Initial persistent project-memory system

- Commit: `227d64e51f48b6f1ca7b8e5d3567bdf5b3c61114` on `work/audio-go-integration` (PR #2 head).
- Added `PROJECT_MEMORY/` entry point, current status, requirements, task tracker, decisions, blockers, test evidence, and session log.
- Captured the known 26-item roadmap and deferred microphone work to the final phase.
- Recorded verified GitHub branch/PR snapshot and separated implementation from CI/build/device acceptance.
- Documentation-only change; no application source change, PR merge, or new feature completion is claimed.

## Previous verified project changes (snapshot only)
- Integration branch `ac8cc84d1fbd4d3d6e58ac27ee2beea4b8256919` contains the project work described in PR #2 snapshot.
- PR #2 description was updated on 2026-12-04 to reflect current priorities and outstanding physical-device acceptance.
- No application code commit was made in the session immediately before this memory-system setup.

## 2026-12-04 — Adaptive playback quality port

- Commit: `2a9bb5187084121677cda45bf03ae9bb5b45e50b` on `work/audio-go-integration`.
- Ported the shared three-tier adaptive Opus policy and Windows process CPU sampler from `work/audio-go-adaptive` into the integration branch.
- Wired pressure-driven bitrate/complexity changes into both Wi-Fi UDP and USB/ADB TCP encoder paths; added MIT attribution and updated roadmap/competitor audit.
- Deliberately excluded microphone-only commits and unrelated platform/style changes.
- CI run `47307422939` and Test Builds run `47307412742` were in progress at handoff; no pass or device acceptance is claimed.

## 2026-12-04 — Windows/Android scope cleanup

- Commit: `a524aea015784d9b4b36b26ed83918589e098eff` on `work/audio-go-integration`.
- Removed unused macOS/Linux Wi-Fi channel-probe implementations and parser tests from `gemacast-core/src/network/link.rs`; retained Windows `netsh` detection and Android's `WifiUnknown` behavior.
- Updated roadmap accuracy: adaptive Opus encoder-load control is implemented, but measured-jitter-driven Android buffer adaptation remains open.
- The repository already had Windows-only cargo-dist release targets and Windows/Android CI/build jobs; this removes remaining app-authored macOS/Linux network detection code found in the audit.
- Test Builds run `47309048714` was in progress at handoff.

## 2026-12-04 — Platform cleanup formatting and validation

- Formatting correction committed as `4e467733a950d2ea898caf148996f81735681fb4` after the first Windows rustfmt check identified only a formatting mismatch in the new `cfg` expression and trailing blank line.
- Latest CI Validation run `47309776745` passed all jobs, including Windows Clippy/Cargo tests/volume-reader tests and Android Clippy/JVM tests.
- Latest Test Builds run `47309769080` passed both Windows x64 and Android arm64 artifacts.

## 2026-12-04 — Android active-network identity for reconnect

- Commit `dadb12b8638ba58db348240e0c8c6eaa62a9b918`: Android `getTransportType()` now appends `Network.getNetworkHandle()`; the Rust network identifier includes it so a new active network is detected even when the IP and interface/MAC are reused.
- Commit `5d33960c1b406a07575162ed670ea48ed7c6b220`: added Rust and frontend regression coverage for active-network changes with a reused local IP; fixed rustfmt output identified by CI.
- CI Validation run `47311470794`: all required jobs passed (frontend, dependency audit, Android Clippy/JVM tests, Windows Clippy/Cargo tests/volume-reader tests); aggregate post-job cleanup was still running at handoff.
- Test Builds run `47311461366`: Windows x64 and Android arm64 builds passed; artifact IDs `15827604682` and `15827639924`.
- Physical Android network-switch acceptance remains outstanding.

## 2026-12-04 — Corrected adaptive jitter-control status

- Code review confirmed the integration branch already contains a complete adaptive jitter-buffer path: `JitterStats::observe` ingests packet arrivals and computes jitter/relative-delay/burst/gap statistics; `TargetController` derives and smooths buffer depth using hysteresis, ramping, and downward probing.
- The adaptive encoder watchdog added in `2a9bb518...` complements that existing buffer controller by adapting Opus bitrate/complexity under CPU/queue/drop pressure.
- Corrected roadmap/task status: #19 is implemented in source and CI/build validated; real congested-LAN and physical-device acceptance remain outstanding.

## 2026-12-04 — Packet-loss path audit

- Audited `ReceiveDiagnostics`, `JitterBuffer`, `JitterBufferManager`, and `FrameDecoder`.
- Confirmed source implementation for sequence-gap/loss diagnostics, duplicate and reorder detection, stale rejection, link-specific reorder tolerance, Opus PLC, and audible concealment; unit tests cover the principal paths.
- Updated task #23 to implemented in source; real congested-Wi-Fi and physical-device acceptance remain open.

## 2026-12-04 — Route-change and background-playback audit

- Confirmed Windows CPAL loopback polls the default output endpoint and restarts capture on endpoint changes/removal; Android playback routes CPAL `DeviceNotAvailable` through the link-loss recovery path. No proactive Android Bluetooth route callback was found.
- Confirmed `GemaCastService` owns playback independently of the Activity task, holds wake/Wi-Fi locks and a media session, and deliberately keeps playback running after recents swipe. `START_NOT_STICKY` does not guarantee automatic recovery after process death.
- Updated #24/#26 as implementation-present but physical-device acceptance pending.

## 2026-12-04 — Volume synchronization and silent keepalive audit

- Audited Windows endpoint dB + Audio-Go process-session gain capture, 250ms volume watcher/resync, Android `VolumeMix` application, mute/zero-volume distinction, and Match Volume With PC capability gating.
- Confirmed keepalive emits digital silence only (F32/I16 zeros; U16 midpoint), not the legacy 20Hz pilot tone. Updated stale roadmap text that incorrectly described a tone.
- Updated #1–#5 implementation status; Windows/Android physical acceptance remains outstanding, especially CPAL fallback gain behavior and actual Mixer session persistence.

## 2026-12-04 — Latency UI and diagnostic audit

- Confirmed the primary path estimate combines phone-buffer residence + RTT/2 + granted Android output queue and maintains a rolling 60-sample sparkline.
- Confirmed the expandable breakdown separates phone buffer, estimated one-way network, RTT, jitter, and Android output queue, and explicitly disclaims calibrated ear-to-ear latency.
- PC capture/encode, decoder, DAC, and Bluetooth latency are not measured. Marked #6/#7 implemented in source with field calibration/measurement gaps documented.

## 2026-12-04 — Disconnect recovery audit

- Confirmed Android `AudioService` probes the last streamer every 2 seconds with a 2-second timeout for up to 60 seconds, emits recovered/give-up events, and the frontend reconnects the retained target.
- Tests cover device ID propagation, successful recovery, budget expiry, and cancellation. Marked #20 implemented in source; physical transient-loss acceptance remains pending.

## 2026-12-04 — Confirmed WASAPI loopback volume semantics

- Microsoft documents the default WASAPI loopback tap as pre-volume/pre-mute; post-volume loopback requires an explicit opt-in path and is not requested by this project. This supports applying the endpoint master gain once to captured PCM rather than assuming CPAL fallback has already applied it.
- Reclassified task #1 as implemented in source with physical Windows acceptance pending; retain a driver-specific verification on the target PC.

## 2026-12-04 — Wireless-only connection policy

- User explicitly rejected daily cable insertion, USB/ADB, recurring pairing/authorization, and all wired phone-to-PC connection modes.
- Wi-Fi/LAN wireless (including hotspot) is the only approved transport. Additional wireless transport requires one-time setup, automatic persistent reconnection, and explicit approval.
- Started a full end-to-end removal gate for USB/ADB, USB tether/RNDIS and wired Ethernet paths, including UI, settings, backend, helper binaries, assets, docs and tests.


## 2026-12-05 — Wireless-only source cleanup and validation

- Removed mobile/frontend/Tauri connection-mode selection and persisted mode state. Network state now exposes Wi-Fi/LAN availability as a boolean.
- Kept the shared connect wire field fixed to `Wifi` for compatibility with existing Windows desktop builds; no alternate connection can be selected.
- Removed the stale network module export and unused connection-mode parameter from PC network-link detection.
- Removed the phone UI's ADB-specific localhost icon/label and its associated component tests.
- Recognized Android Wi-Fi tether P2P interfaces only when they own the local gateway address; added coverage to avoid classifying ordinary P2P clients as hotspots.
- Removed orphaned ScreenCaptureKit capture helper/tests and SCK-only counters; pruned 17 unreachable PipeWire/ScreenCaptureKit dependency packages from Cargo.lock and removed their direct third-party notice rows.
- Updated root README and generated Windows package instructions to describe Wi-Fi/LAN without obsolete transport references.
- Validation on application SHA `04d00b4504fd732995b87979d82e388c24225494`: CI run `47379316452` passed Frontend Checks, Rust Dependency Audit, Android backend and Windows backend; Test Builds run `47379301269` passed Windows x64 and Android arm64.
- Artifacts: Windows `Audio-Go-Windows-x64-test` ID `15863787758` (5,464,196 bytes); Android `Audio-Go-Android-arm64-debug-test` ID `15863996577` (72,034,566 bytes).
- No physical-device acceptance was performed. Microphone work was not started.

Historical note: earlier entries describing alternate wired/TCP encoder paths refer to superseded code; those paths are not part of the current supported application.


## 2026-12-05 — Android output-device inventory change recovery (#24)

- Added a Kotlin AudioDeviceCallback in GemaCastService for output sink additions/removals, with a 350 ms debounce and a sorted device snapshot tracker.
- During active playback, the service sends the internal OUTPUT_ROUTE_CHANGED command; the frontend silently restarts the playback session using the existing exclusive-mode setting. While paused, it defers the rebuild until playback resumes. Stop/destroy paths clear pending work and unregister the callback.
- Added four JVM unit tests for initial snapshot, ordering stability, add/remove and device identity changes.
- No microphone code, user-visible playback state, mute indicator, tray prompt, toast or app-authored notification was added.
- Code commit: c111242e86885597d9f32491323f0c7f11a5d90f; formatting-only follow-up: 3ff1e250feae25050f1931b184e953c287223a4b.
- Final CI on SHA 3ff1e250feae25050f1931b184e953c287223a4b: run 47471358204 success. Final Test Builds on the same SHA: run 47471352440 success.
- Artifacts: Windows 15912068352, Android 15912056602, Opus benchmark 15912485515.
- Scope limitation: Android API-26–36 device inventory callbacks do not guarantee detection of a routed-device switch when the available output set remains unchanged. API-37 AAudio routing callback requires a future SDK/NDK + Oboe/Rust bridge update. Physical route acceptance remains open.

## 2026-12-05 — Audio-Go product scope, website and branding cleanup

- Rewrote the root README and clarified the architecture, contribution guide, development instructions and Cargo workspace metadata for Windows + Android and Wi-Fi/LAN-only phone-to-PC audio.
- Explicitly documented excluded product scope: macOS/Linux/iOS delivery, USB/ADB/USB tether/RNDIS/wired Ethernet paths, and microphone-to-Windows features in the current phase. Microphone support remains a later iteration after playback acceptance.
- Refreshed the website features, connection flow, downloads, FAQ, footer, page metadata and favicon. The page now links to this repository's CI test-build workflow and states that no public stable release is published from this repo.
- Replaced website SVG brand marks with a GO/play/wireless mark; updated Android adaptive launcher artwork and Windows MSI/Tauri ICO artwork. Display name is Audio-Go while the Android application ID, legacy Windows install folder and internal crate names remain unchanged for upgrade compatibility.
- Removed the unused website DemoShot component, retired ADB runtime staging and MSI test/verification steps, and removed unused iOS/Windows Store icon resources. Historic CHANGELOG and PROJECT_MEMORY session logs remain for provenance and recovery.
- Added a Vue/Vite website build job to CI and changed same-ref CI concurrency to avoid cancelling an already-running validation. The newly-added website build check still needs a confirmed successful run before it is recorded as passed.
- GitHub repository About metadata and branch protection could not be edited through the available repository file actions; the exact manual settings are noted in the session handoff.


## 2026-12-05 — GO icon binary repair and local Android route recovery

- Verified the user's saved `Protect main` ruleset is Active and correctly protects only `refs/heads/main`; no configuration changes were needed.
- Replaced the malformed ICO upload by rebuilding a PNG-compressed multi-size ICO from the branch's transparent PNG frames. Applied the same valid blob to Tauri, website favicon and WiX installer icons. Updated Android launcher assets.
- Windows x64 and Android arm64 Test Builds passed on `3304b6b696530ba3cdd92535f7a9a2c6750e5b51` (run `47484055887`). This confirms package generation accepts the current formats, not that the user has inspected icon appearance on real devices.
- Android Oboe `DeviceNotAvailable` now triggers a local session rebuild through `OUTPUT_ROUTE_CHANGED` instead of emitting network link-loss. Added a coordinator that merges concurrent route events and applies a 750 ms cooldown.
- Corrected Prettier formatting in `69d3dc1`; frontend checks, Android backend, dependency audit and website checks passed on that SHA, Windows backend was still running at checkpoint. Windows and Android package builds passed on `69d3dc1` (Test Builds `47492169240`).
- Found and fixed a further route-restart lifecycle issue in `80eb760`: the session manager's `start_session()` aborts the previous WebSocket, so the AudioService now recreates the control WebSocket after audio restart. Added a Rust test requiring the new WS task to be started.
- `80eb760` CI run `47492456531` and Test Builds run `47492452352` were pending/in progress at checkpoint. No validation is claimed until results are inspected.
- #24 remains partial: API-26–36 active-route same-device-set switching, event delivery without the WebView listener, API-37 native route callback, and physical speaker/wired/Bluetooth tests remain open.


## 2026-12-05 — validation checkpoint 26c8323

- CI Validation `47505051800` and Test Builds `47505045658` both passed on exact application SHA `26c83239108c5ef8e407b29551ab7d8d32453b35`.
- Windows/Android backend checks, frontend and website suites, dependency audit, Windows x64 and Android arm64 packages all passed.
- Validated the three #25 WASAPI/resampler hardening fixes and #22 discovery mDNS lifecycle ownership.
- Reconciled #20's 2 s / 2 s / 60 s link-loss recovery with the separate 5 s HTTPS fallback used when WebSocket control heartbeats stop.
- Physical Windows/Android playback and device-transition acceptance remains outstanding.

## 2026-12-05 — jitter audit and adaptive PR scope

- First static pass of #19 adaptive jitter and #23 packet-loss/reorder/PLC found no evidence-backed source edit to make; review coverage and remaining physical tests are recorded in CURRENT_STATUS and SESSION_LOG.
- Corrected the task tracker validation checkpoint to CI `47505051800` / Test Builds `47505045658` on app SHA `26c8323`.
- Recorded PR #4's USB/ADB TCP scope conflict; selective Wi-Fi UDP reuse only, not wholesale merge.

## 2026-12-06 — enforced microphone deferral and Android Wi-Fi lock policy

- `99e38adc` made the microphone deferral real in app entry points: UI unmounted, Tauri commands stubbed, Windows listener disabled, Android recording/microphone FGS permissions removed.
- `62296432` fixed two Rustfmt differences identified by CI.
- `ad5b2e6` corrected Windows test-package README to say PC-to-Android playback only.
- `cd8da28` adds HIGH_PERF alongside LOW_LATENCY on API 29–33; API 34+ avoids the deprecated alias and keeps LOW_LATENCY only.
- Exact-SHA CI/build for `cd8da28` were still pending/in progress at this handoff; no new package or validation pass claimed.


