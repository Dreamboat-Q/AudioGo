# AudioGo 4.9 发布说明

发布日期：2027-01-01

> **修复**：① 大音量/大动态下爆音、发噪——手机端不再把电脑归一化后的热电平按 PC 滑块二次放大，并把发送端逐帧峰值保护改成平滑释放；② 暂停后系统播放器卡片丢失——其他 App 停止播放后自动恢复 AudioGo 的 MediaStyle 暂停卡片与播放键。

## 问题根因

- **大音量爆音/发噪（用户反馈“声音大了爆音”，随后 B 站视频 `BV1284y1M7np` 听起来噪声很大）**：
  - 原视频音轨正常：RMS 约 −16 dBFS、峰值约 −3.5 dBFS、无削波，安静段最低约 −63 dBFS。
  - 播放现场：电脑保持静音、系统音量滑块约 29.5%（后来 12.7%），WASAPI 回环被滑块衰减到 RMS −35.5 dBFS / 峰值 −19.7 dBFS；发送端 `AutoMakeupGain` 报 `18.8~22.6 dB`（最高 24.1 dB）把节目重新归一化到约 −15 dBFS RMS。
  - 手机端 `VolumeMix` 仍按 `PC滑块 / REFERENCE_PC_LEVEL(0.13215)` 再乘系数，旧上限 3.0；PC 滑块 25%–30% 时额外放大 1.9–2.2 倍（约 +6~7 dB），峰值超过满幅后被播放端 `soft_limit` 压进非线性区，就是“声音一大就爆/像噪声”。同一信号按 1.0 倍输出时 RMS 0.18、无 hard-limit 样本。
  - 发送端 `AutoMakeupGain` 的逐帧峰值保护原本是每 10 ms 帧独立计算 `min(gain, PEAK_CEILING/peak)`，下一帧立刻弹回；大动态音乐连续触发时帧边界增益来回跳变，产生抽吸/毛刺（与 4.8 之后安静节目不再被门限丢弃叠加，安静段底噪也被如实传出）。
- **暂停播放器卡片丢失**：`yieldedToOtherMedia=true` 后仅在播放/重连/休眠等路径重置；其他 App 播放结束触发 `scheduleMediaButtonReclaim` 时只起静音回收轨抢媒体键，不清除 yield 也不重建通知，导致 AudioGo 暂停后一直停在普通通知“已暂停电脑音频 · 麦克风已开启”，没有带播放键的 MediaStyle 播放器卡片。

## 修复内容

- **手机端 PC 音量匹配不再二次放大**（`gemacast-mobile/src-tauri/src/services/audio/volume.rs`）：`MAX_PC_MATCH_MULTIPLIER` 3.0 → 1.0。PC 滑块低于参考值（约 13%）仍按比例减小，高于参考值（PC 滑块 30% 等）不再二次放大；需要更响用手机/眼镜音量键。同步修改 7 项相关单测并新增断言“超过参考值不增大”。
- **峰值保护平滑释放**（`gemacast-core/src/stream/streamer/makeup_gain.rs`）：新增 `peak_scale` 瞬时系数，`PEAK_RELEASE_ALPHA=0.18`（10 ms 帧，tau ≈ 50 ms）；瞬态当帧立即压到 `PEAK_CEILING=0.98`，之后逐帧指数恢复，不再一帧硬压一帧弹回；慢速增益状态不变，单次瞬态不压垮增益。新增单测 `peak_guard_releases_smoothly_and_never_exceeds_the_ceiling`。
- **暂停播放器卡片恢复**（`NotificationUpdatePolicy.kt`、`GemaCastService.kt`）：新增 `shouldRestorePausedMediaStyle(isPlaying, yieldedToOtherMedia, otherMediaPlaying)`；在 `scheduleMediaButtonReclaim` 检测到其他媒体已停止后清除 `yieldedToOtherMedia`/`pausedYieldCandidateAt`，调用 `buildAndShowNotification()` 重建带 MediaStyle 的暂停通知，不重新发布暂停的 MediaSession，避免把暂停会话重新顶到其他已暂停音乐 App 上面。新增策略单测。
- 内部版本 `4.9.0`、对外 `4.9`（`version.txt`、Cargo workspace/lock、`.release-please-manifest.json`、`package.json`、`tauri.conf.json`、NSIS `DisplayVersion=4.9`、CHANGELOG）；Android `versionCode=4009000` / `versionName=4.9`；协议与 4.8 兼容。

## 验证

- **全量回归**：`run-full-regression.ps1 -StrictClean` **PASS**（代码提交 `b207b08`，working tree clean）：Prettier；ESLint 0 error / 1 既有 warning；tsc；bun **364 pass / 808 expects**；Vite build；rustfmt；clippy `-D warnings`；cargo test **708 passed / 0 failed / 3 ignored**（505+111+92，较 4.8 新增 1 项）；Android aarch64 cargo check；Gradle JVM **70 tests / 0 failed**（较 4.8 新增 1 项）。
- **现场声学分析**：B 站视频 `BV1284y1M7np` 源音轨 RMS −16 dBFS / 峰值 −3.5 dBFS；实时 WASAPI 回环 6 秒 RMS −35.5 dBFS / 峰值 −19.7 dBFS；结合日志 `Auto makeup gain 18.8~22.6 dB` 与旧 `MAX_PC_MATCH_MULTIPLIER=3.0` 复算，确认旧版在手机端额外 +7 dB 进入 `soft_limit` 非线性限幅区；4.9 改为 1.0 倍后峰值不再超限。
- **Windows 4.9**：`AudioGo-4.9-Setup.exe /S` 退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.9.0`，SHA256 与便携版一致；启动后 PID 24940 `PriorityClass=AboveNormal`，自动重连 `[AudioSend]` 200 packets/s、`bytes≈34,000/s`、`expired_recv_frames=0`。
- **Android 4.9 真机**：USB 设备 `b53cde2a`（Xiaomi 13 Ultra）`adb install -r` Success，`versionCode=4009000` / `versionName=4.9`（签名 `CN=AudioGo`，含 `assets/index.html`、`libgemacast_mobile_lib.so` 与 release `.so` 逐字节一致、`libc++_shared.so`）；启动后 PID 9297 自动重连，`[AudioReceive]` 200 datagrams/s、≈34,000 B/s、observed_sequence_missing=0、loss 0.0%、window_queue_drops=0、max_delivery_gap≈12.6 ms。**暂停卡片**：桌面下 `cmd media_session dispatch pause` → `GemaCastSession/457 PAUSED(2)`，`dumpsys notification --noredact` 保持 `pkg=com.apir.gemacast id=1 actions=2`、`android.template=Notification$MediaStyle`、`android.text=已暂停（点播放或双击眼镜继续）`；展开通知栏截图/uiautomator 见系统播放器卡片 `mi_media_controls`（“来自电脑的实时音频 / AudioGo 实时音频”）与 `action2` 播放键（`content-desc=播放`，bounds `[610,1398][830,1581]`）。**点播放键**：`input tap 720 1489` → 日志 `AudioGoMediaKey: callback onPlay -> RESUME` → `backend RESUME FORWARDED (seq=7)` → `SYNC_PLAYING`，`GemaCastSession/457` 回 `PLAYING(3)`，`topResumedActivity=Launcher`、焦点仍在 `NotificationShade`，未打开 MainActivity。**让卡与恢复**：BiliPai 播放 `BV1284y1M7np` 时 AudioGo 暂停 → 日志 `yield panel to other media reason=playback_changed paused=true usages=[1]`，AudioGo 通知去掉 `android.template=MediaStyle`（普通暂停通知）；暂停 BiliPai 后 4 秒内 `paused card restored reason=other_media_stopped` + `reclaim ok reason=other_media_stopped`，通知重新带上 `Notification$MediaStyle`，系统播放器卡片为 AudioGo 暂停卡；再点其播放键 → `callback onPlay -> RESUME` → `RESUME FORWARDED (seq=11)` → `SYNC_PLAYING`，`PLAYING(3)` 且前台仍为 BiliPai（未打开 AudioGo 主界面）。测试期该机 `input tap` 偶发注入指针残留，测试脚本每次点击前发 `input motionevent CANCEL 500 500` 规避，非 App 问题。

## 发布资产

| 文件 | 大小 | SHA256 |
| ---- | ---- | ------ |
| `AudioGo-4.9-Setup.exe` | 3,576,583 B | `ACB3C4617966E22696CE8BF4C49D43F945DD513CEDD4780242C0A6029B419041` |
| `AudioGo-4.9-portable.exe` | 8,933,376 B | `044CAF85BD6AF9D2C14E43DC8CF9A990FC88E7B7C7DCC87E56AA7BD3C85838A2` |
| `AudioGo-4.9-android-arm64.apk` | 19,670,972 B | `82E451D355FA5B506878C1B0871E29301B9547EA322010F91F83268F26851743` |

归档路径：`C:\Users\Administrator\Downloads\doubao\AudioGo\4.9\`。

GitHub：PR #71 squash 合并 main `0fdc05f1a1b2d27b19c603a0316e6da2b1bd2f4d`；annotated tag `v4.9`（tag object `3a471d57c91949a727baa12f88572ef26da64aec`）。
