# AudioGo 4.2 发布说明

发布日期：2026-12-28

> 修复 4.1 实测“刚语音完就没声了”：自动麦克风停止后旧 `in_use=true` 信标重复/迟到，手机在蓝牙清理窗口里反复幻影开麦，取消 A2DP 重连并跳过路由重建；同时补上清理期延迟开麦、媒体音量抗语音退出重置、设备看门狗误踢会话。手机与电脑可兼容混连。

## 根因（2026-12-28 21:20:56 / 21:32:04 真机日志）

1. **PC 每个 `micDemand` 同时发单播 + 广播副本**，手机 UDP 监听收到多份相同信标；广播副本在 Wi-Fi 省电/扫描窗口会迟到数秒。PC 已于 13:32:04.606 发出 `in_use=false`，手机仍在 21:32:05、07、08 收到旧的 `in_use=true` 并三次自动重启采集。
2. Android 每次幻影采集启动都会 `cancelPendingA2dpBounceForNewCapture`：取消正在进行的 A2DP profile 重连/路由 bounce，提前打开输出硬闸，随后又因 `Mic busy before start`（蓝牙清理尚未退出通信模式）在 1 ms 内 `demand ended`，旧清理又因 `newer capture started` 跳过路由释放/音量恢复，最终手机留在 A2DP 但眼镜无声。
3. 开麦切换蓝牙 SCO 期间 2.4 GHz Wi-Fi 心跳/Probe 短暂中断超过 15 秒，PC `device_watchdog` 把手机误踢下线并吊销会话，手机重连连续 `401 Unauthorized`，直到重新 probe/connect 才恢复。
4. HyperOS 在语音提示音结束触发 `Voice activity change (inactive)`，把 `STREAM_MUSIC` 重置为 idx 30（20%），可能落在 AudioGo 媒体音量恢复之后，旧恢复逻辑误判为用户手动改音量。

## 修复

- **PC `micDemand` 信标去重**（`gemacast-pc/src/tasks/mic_demand_beacon.rs`）：packet 新增 `epoch`（PC 启动标识，UNIX ms）与 `seq`（每次发送自增，停止的 3 连发也递增）；已知手机时只向已记录的 IP 发单播，不再同时广播；仅在没有已知目标时才广播兜底。新增序列化单测 `beacon_serializes_epoch_and_sequence`。
- **手机信标过滤**（`AutoMicBeaconFilter.kt`）：同 epoch 内 `seq <= last` 的重复/乱序/迟到包直接丢弃；epoch 变化或旧 PC 缺省 `0/0` 兼容放行。新增 5 个 JVM 单测。
- **清理期延迟新采集**（`GemaCastService.kt`）：记录上次释放麦克风时间；距释放不足 900 ms 且 `audioMode()!=MODE_NORMAL` 时，不启动新采集、不取消 A2DP 恢复，每 120 ms 重试，清理退出通信模式后再启动；仅在首次延后时打一行日志；demand=false/stop/disarm/arm 失败/onDestroy 均清理重试。重试显式携带 host+port，不依赖默认端口。
- **媒体音量恢复抗语音退出重置**（`MediaVolumeRestorePolicy.kt`、`MicrophoneCapture.kt`）：恢复开始后 4 秒内，若当前音量被系统重置为 30 或 `maxVolume/5`（20% 档）且低于用户原音量，不再视为用户手动改音量退出，而是继续恢复到原音量并打日志。新增 5 个 JVM 单测。
- **设备看门狗超时 15 s→30 s**（`device_watchdog.rs`）：骑过蓝牙 SCO 采集 + A2DP 恢复期间的心跳中断，不再误踢手机、吊销令牌产生 401 循环。
- **版本**：内部 `4.2.0`（`version.txt`、`.release-please-manifest.json`、`Cargo.toml`、`Cargo.lock`、`gemacast-mobile/package.json`、`src-tauri/tauri.conf.json`），对外两位 `4.2`（NSIS `DisplayVersion`、Android `versionName`、README、CHANGELOG、Release tag `v4.2` 与资产名）。

## 验证

- **全量回归** `_tools\run-full-regression.ps1`：**11/11 PASS** —— Prettier 通过；ESLint 0 error / 1 个既有 `use-pull-to-refresh.ts:181` warning；TypeScript `tsc --noEmit` 通过；bun **355 tests / 777 expects** 通过；Vite 生产构建通过；cargo fmt 通过；clippy `-D warnings` 通过；cargo test **700 passed / 0 failed / 3 ignored**；Android aarch64 cargo check 通过；Gradle JVM **46 passed / 0 failed**（原 36 + 新 10）。
- **Windows 端**：`AudioGo-4.2-Setup.exe /S` 静默覆盖安装退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.2.0`，8,899,584 B，SHA256 与便携版一致；卸载注册表项 `DisplayVersion=4.2`；重启后 PID 29192（22:04:52 启动），手机 4.1/4.2 均自动重连，`AudioSend` 持续 **200 packets/s**、`send_errors=0`、`expired_recv_frames=0`。
- **开始屏幕固定**：升级前后开始菜单快捷方式 `%APPDATA%\Microsoft\Windows\Start Menu\Programs\AudioGo\AudioGo.lnk` 保留，目标/图标正确；Shell verb 仍含“从‘开始’屏幕取消固定(&P)”。
- **Android 端（Xiaomi 13 Ultra `b53cde2a`）**：`adb install -r` 成功，`versionName=4.2` / `versionCode=4002000`；PID 3001；`GemaCastService` 前台服务 `types=0x82`；方向锁保持 `accelerometer_rotation=0 / user_rotation=0 / lock 0`；无 FATAL/ANR。
- **真机停麦恢复（4.2 双端）**：
  - 模拟 CABLE Output 占用 10 秒（22:14:50.805–22:15:01.614）：PC 14:14:51.628 `in_use=true` → 14:15:01.656 `in_use=false`；手机 22:15:01.492 开始清理，01.569 `demand ended`，无幻影重启、无 `Mic busy before start`、无 `newer microphone capture started`；A2DP profile 01.848 重连请求 → 02.455 连上 → 03.885 路由就绪 → **04.198 输出门 OPEN** → 05.499 hold 释放；新 AudioTrack 04.521 启动，`AudioReceive` 0 丢包/0 队列丢弃。
  - 期间用户真实语音两次自动开麦（22:15:08–20、22:15:25–54）：第二次 22:15:54.269 `demand ended` → 55.069 A2DP 连上 → 56.574 路由就绪 → **56.961 输出门 OPEN** → 58.262 hold 释放；`AudioTrack` session 18625 持续 fine，`AudioReceive` 0 timeouts / 0 loss / 0 queue drops；PC 无 `Evicting stale device`、手机无 `401 Unauthorized`；结束后无任何后续幻影采集。

## 已知边界

- Android 接收统计仍看到约 50% 重复 datagram（`window_sequence_duplicates≈100/s`），但累计 `observed_sequence_span==unique`、`observed_sequence_missing=0`、`observed_sequence_loss_percent=0.0`，`AudioTrack` 与抖动缓冲正常，属重复包不造成缺包/无声；本轮未改 UDP 接收统计口径。
- 媒体音量抗语音退出重置在真机上仅用当前音量 30 的场景验证不触发（原本就是 30）；30/20% 档恢复逻辑由 `MediaVolumeRestorePolicyTest` 5 个 JVM 单测覆盖，未人为改高用户音量做实机测。
- 手机连续开麦提示音仍每次会话出现 1 次 `Virtual microphone queue full ... dropped_frames=1`（4.1 已记录，与握手无关，未在 4.2 改动）。
- 信标去重依赖新 PC；新 PC + 旧手机时旧手机仍收到单播且不认识 seq（会忽略字段，仍可能受旧逻辑延迟包影响）；新手机 + 旧 PC 时缺省 seq 放行，清理期延迟与音量策略仍生效。推荐双端同升 4.2。

## 发布资产

| 文件                            | 大小         | SHA256                                                             |
| ------------------------------- | ------------ | ------------------------------------------------------------------ |
| `AudioGo-4.2-Setup.exe`         | 3,560,902 B  | `A508B4B4696630749AE3AEFE162926178383EC704E27FA6824CACDD7655D5D17` |
| `AudioGo-4.2-portable.exe`      | 8,899,584 B  | `F9BC3799CF91BB5F59A5066E8A617D94AA22DCA9143F3DA64A979B75E33B6207` |
| `AudioGo-4.2-android-arm64.apk` | 19,657,280 B | `020271BA341B75FA4D642417D7DFB657826360CE0343D0F0E6AC17698A915012` |

`AudioGo-4.2-portable.exe` 与已安装的 `C:\Program Files\Audio-Go\Audio-Go.exe` SHA256 完全一致。

GitHub PR：#51（head `7d9cd1e6c281d545ef2a2264a5ff79ff75eb7b0d`，CI Validation + Test Builds 共 11 项检查全部 success，含 Windows desktop test build、Android arm64 test APK、Android API 31/36 x86_64 emulator install/launch/uninstall），squash 合入 main `d65a81ad8fab343aeffea178dba81d0841f3b868`；annotated tag `v4.2` 指向该 commit。

GitHub Release：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.2`（id `501006150`，latest，draft=false，prerelease=false，三资产 API digest 与本地 SHA256 一致）
