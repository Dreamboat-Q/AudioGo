# AudioGo 4.11 发布说明

发布日期：2027-01-01

> **修复**：低音量下主播背景音/游戏音听不到——只给低电平段补最多 +16 dB，整体人声增益保持 4.10 不变。

## 问题现象与现场测量

- 用户反馈 4.10 仍像“降噪 / 没增益”：主播把背景音混得比较小，电脑音响能明显听到，但眼镜听不到；并明确要求不要调整体增益，只调低电平/低频段。
- 按用户要求现场捕捉当前主播音频（20 秒 WASAPI 回环，电脑静音、系统滑块 26.7%）：
  - 100 ms RMS 分位：p5 −68.2 dBFS、p10 −67.9、p25 −66.4、p50 −64.1、p90 −39.9、p95 −37.6、p100 −35.2 dBFS；最低单帧 −71.1 dBFS。
  - 主播说话段约 −35…−42 dBFS RMS；不说话时的游戏/背景段低到 −64…−71 dBFS（中位约 −68 dBFS），比人声低 25–30 dB。
  - 频段能量：安静背景以 160–300 Hz（−82 dBFS）和 20–160 Hz（−83…−84 dBFS）最高，300–4800 Hz 约 −85…−90 dBFS，属于偏低频但宽带的低电平床；而人声能量同样集中在 80–300 Hz（−52…−54 dBFS），单纯抬低频会把人声一起抬高、变闷，所以正确做法是按电平给安静段补差。
- 4.10 的 `AutoMakeupGain`（目标 −15 dBFS、上限 +24 dB）把人声拉到约 −15 dBFS 后，安静背景只剩约 −40…−47 dBFS，眼镜常用音量下低于可闻/被底噪掩盖；整体再 +6 dB 会让人声明显变响，不可取。

## 修复内容

- **保持整体人声增益完全不变**：`TARGET_RMS=0.18`、`MAX_GAIN=16`（+24 dB）与 4.10 相同，不提高语音/整体响度。
- **新增低电平段增益（quiet-background lift）**（`gemacast-core/src/stream/streamer/makeup_gain.rs`）：
  - 在原有慢速 `AutoMakeupGain` 和峰值保护之后增加短时功率包络（10 ms 帧；起音 α=0.50 立即响应，释放 α=0.06，τ≈160 ms）。
  - 以**经 makeup 后的帧电平**判定：RMS ≤ −38 dBFS 时补满 **+16 dB**；−38…−24 dBFS 线性衰减，≥ −24 dBFS 时为 0 dB。现场安静背景约 −43 dBFS → 约 −27 dBFS；说话帧约 −14…−17 dBFS → 额外增益 0 dB。
  - 低电平增益同样受 `PEAK_CEILING=0.98` 约束：逐帧按剩余峰值余量封顶，安静段里的突发瞬态不会越界，手机端不进入 `soft_limit` 非线性区。
- **诊断日志**（`capture_instance.rs`）：新增 `[Capture] Low-level lift X.X dB`（变化 ≥3 dB 且至少间隔 10 s 打印）。
- **版本**：内部 `4.11.0`、对外 `4.11`（`version.txt`、Cargo workspace/lock、`.release-please-manifest.json`、`package.json`、`tauri.conf.json`、NSIS `DisplayVersion=4.11`、CHANGELOG）；Android `versionCode=4011000` / `versionName=4.11`；协议与 4.10 兼容。

## 验证

- **单测**：新增 `low_level_lift_restores_quiet_background_without_touching_speech`（安静背景 0.0006 幅度经 16× makeup 后达到 −43.4 dBFS，120 帧后 lift 满 16 dB、输出 RMS 约 6.3×，说话首帧 lift 立即降到 1.0×）、`low_level_lift_never_crosses_peak_ceiling`（接近满幅的安静帧尖峰被余量封顶，峰值 ≤0.98）；更新总增益上限测试覆盖 makeup × lift 的总上限。Rust `makeup_gain` 模块 14/14 通过。
- **全量回归**：`run-full-regression.ps1 -StrictClean` **PASS**（HEAD `78f37c0`，clean）：Prettier；ESLint 0 error / 1 既有 warning；tsc；bun 364 pass / 808 expects；Vite build；rustfmt；clippy `-D warnings`；cargo test **710 passed / 0 failed / 3 ignored**（507+111+92）；Android aarch64 cargo check；Gradle JVM **78 tests / 0 failed**。
- **Windows 4.11 现场**：`AudioGo-4.11-Setup.exe /S` 退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.11.0`，SHA256 `C4267964…4396B` 与便携版一致；启动 PID 21268 `PriorityClass=AboveNormal`。日志 `[Capture] Auto makeup gain 24.1 dB`，`Low-level lift` 在安静段 15.5–16.0 dB、说话段 0.0–0.4 dB 间正常切换（过渡时见 3.0–14.4 dB 渐入）；`[AudioSend] Window` 200 packets/s、34,000 B/s、`expired_recv_frames=0`。
- **Android 4.11 真机（Xiaomi 13 Ultra `b53cde2a`）**：`adb install -r` Success，`versionCode=4011000` / `versionName=4.11`，PID 22010 自动连接；`AudioReceive` 200–202 datagrams/s、约 34 KB/s、missing=0、loss 0.0%、queue_drops=0、最大交付间隔约 12–13.5 ms；`JitterMgr` 安静段 `avg_rms` 0.036–0.074（`max_rms` 0.076–0.245），说话段 `avg_rms` 0.146（`max_rms` 0.339），`conceal_run=0`、`floor_frames=0`，无丢帧/补零。

## 发布资产

| 文件 | 大小 | SHA256 |
| ---- | ---- | ------ |
| `AudioGo-4.11-Setup.exe` | 3,577,083 B | `83C0E9068859C7E078A2BAF5D820D7AA529B12F4EDFC98EAF2390118A9D2B268` |
| `AudioGo-4.11-portable.exe` | 8,935,424 B | `C42679641CD0116FEA15C680C3B43B73BD71374297D747A7C92F3B0ECA64396B` |
| `AudioGo-4.11-android-arm64.apk` | 19,671,088 B | `5CA46FBE803E103708E998AB154BE4A59BD0FD563B9E51D87A6A5FEF864E47AD` |

归档路径：`C:\Users\Administrator\Downloads\doubao\AudioGo\4.11\`。

GitHub：PR #76 squash 合并 main `85ed3a7ab9c782187362fd366efb17ba41714ce5`；annotated tag `v4.11`（tag object `31bae00fd50ce2f260eb304360bdcd0d37b23de8`）；公开 Release id `506512486` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.11`（draft=false，prerelease=false，三资产 API digest 与本地 SHA256 一致）。
