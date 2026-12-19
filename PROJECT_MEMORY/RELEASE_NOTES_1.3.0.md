# AudioGo 1.3.0

v1.2.0 发布后的集中修复与体验版：把「叠字」根因、发包积压、响度、锁屏恢复、设备发现和日志一次性收干净。完整改动见 [CHANGELOG.md](CHANGELOG.md)，这里只列用户能感知到的部分。

## 延迟与稳定性（重点）

- **修复叠字（比 1.0 还重）的根因**：Windows 默认 15.6 ms 定时粒度，让 10 ms 发包节拍每帧迟到 7–15 ms，发送循环只有约 82 帧/秒，超过发送期限的帧被丢弃 → 手机抖动缓冲饥饿 → PLC 重复上一帧，听感就是叠字。PC 端启动即切到 1 ms 定时粒度（`timeBeginPeriod(1)`），实测 PC `expired_frames=0`、手机 `pitch_conceals=0`、`loss=0`。
- **发包 pacer 追回积压**：收到迟到 ≥5 ms 的帧时把发送 deadline 拉回当前时刻立即补发，不再让几毫秒的迟到滚成 25–40 ms 的队列积压；日志保留 `max_queue_depth` / `backlog_expedites` / `max_recv_age_us` 可直接核对。
- **自动响度补偿（始终开启）**：采集端（WASAPI loopback）在编码前按实测功率把节目电平向 −15 dBFS RMS 抬升：只升不降、上限 +24 dB、静音不放大、逐帧峰值守卫 ≤0.98；1 s/3 s 功率包络 + ±1.5 dB 死区 + 3 dB/s 升 / 8 dB/s 降，首个 200 ms 一步收敛，不再出现音量"呼吸"或启动后 25 秒才变响。手机端增益滑杆保持 0 dB 即可，想再叠加手动增益也照常生效。

## 自动档

- **修掉自动档在 10 ms ↔ 20 ms 间来回跳**：已在 1 帧时，抖动 ≤4 ms 且丢包 <0.5% 保持在 1 帧（hold band），超出保持带才按原路径回升；不会再每次 `Config changed` 都重预缓冲、丢 10–20 ms 音频。
- **修掉 UI 显示 20 ms 却被后端改回 30 ms**：`is_auto_sentinel` 改为只精确匹配自动档默认配置形状。

## 连接恢复与唤醒

- **锁屏 / 切回前台不再掉成"仅搜索到"**：WebView 被系统重建后先问后端有没有活会话，有就直接接管（Playing/Connected、设备卡、链路对），没有才走重连。
- **暂停→恢复不再掉出 Oboe fast path**：恢复后若每回调 burst 明显变大（>2× 健康基线），自动重建输出流并换新缓冲，保持 4 ms burst 低延迟路径；重建失败也有兜底。
- 修复暂停后 `[JitterMgr] Under-delivery` 误报（重置统计窗口时没清时间戳）。

## 设备发现与桌面端

- **修 mDNS 守护线程崩溃导致手机搜不到 PC**：PC 设备标识 67 字节超过 DNS 单标签 63 字节上限，`mdns-sd` 建包时 panic；现在 mDNS 实例名用短标签、完整 ID 放 TXT，并对守护线程做看门狗，线程挂了自动重建（广播与浏览两侧都管）。
- **广播被 Wi-Fi 桥接/子网静默丢弃时的单播兜底**：无播放器在连时每约 5 秒对所在 /24 网段做一次单播 presence 扫描，手机照样能发现电脑。
- **修托盘图标损坏导致整个程序退出的问题**：改用内嵌 128×128 原始 RGBA 托盘图标（不再解码 PNG），图标异常时退化为纯色方块，绝不拖垮音频引擎。
- 安装器：安装前先 `taskkill` 旧进程，避免静默覆盖安装时旧 exe 锁文件导致"装完还是旧版"；安装后刷新 Windows 图标缓存，桌面快捷方式不再显示旧图标。
- 手机端新增滚动日志文件 `Android/data/com.apir.gemacast/files/logs/audiogo.log`（8 MiB 轮转）；PC 端日志落到 `%APPDATA%\gemacast\audiogo.log`（超过 5 MiB 清空重写），release 版保留 info 级诊断。

## 安装

- Windows：下载 `AudioGo-1.3.0-Setup.exe`，覆盖安装即可（安装目录与自启项沿用旧名，不丢配置、不产生双份自启）；不想安装就用绿色版 `Audio-Go-1.3.0-portable.exe`。
- Android：下载 `AudioGo-1.3.0-android-arm64.apk`，覆盖安装即可（同一发布签名 `CN=AudioGo`，版本号 1.3.0 / 1003000）。

## 已知限制

- 手机端延迟数字是**估算值**（采集缓冲 + 编码 lookahead + 网络 + 抖动缓冲 + 输出缓冲），不是声学往返实测。
- 小米 MIUI 按包名禁用第三方 ULL/MMAP 独占输出（`Remove AUDIO_OUTPUT_FLAG_RAW and AUDIO_OUTPUT_FLAG_MMAP_NOIRQ for app[com.apir.gemacast]`），无 root 无法绕过；当前走 Shared + LowLatency fast path（burst 192 帧 / 4 ms）。
- 麦克风（手机→电脑）不在本版范围。
- 5 ms 帧长（可把缓冲粒度从 10 ms 降到 5 ms、编码延迟再 −5 ms）是下一版方案，见 `PROJECT_MEMORY/PLAN_1.4_5MS_FRAMES.md`，本版未启用。