# 1.4 方案：5 ms 帧长参数化（原 PLAN_1.3.md；1.3.0 已被 2026-12-20 的修复版占用，本方案顺延到 1.4）（让 13 ms / 17 ms 这种深度真实存在）

## 问题：为什么缓冲深度只能是 10 的倍数

`gemacast-core/src/audio/mod.rs`：

```rust
pub const OPUS_FRAME_SIZE: usize = 480;   // 48000 Hz 下 = 10 ms
pub const OPUS_SAMPLE_RATE: u32 = 48_000;
```

jitter 侧所有深度都以**帧**计：

```rust
// jitter/consts.rs
pub(super) const MILLIS_PER_FRAME: u32 = (OPUS_FRAME_SIZE as u32 * 1000) / OPUS_SAMPLE_RATE; // = 10
pub(super) fn ms_to_frames_ceil(ms: u32) -> u32 { ms.div_ceil(MILLIS_PER_FRAME) }

// jitter/target.rs
self.effective_target = ms_to_frames_ceil(config.min_depth_ms).max(2);
```

两个直接后果：

1. **13 ms 与 17 ms 完全等价**：`div_ceil` 都得到 2 帧 = 20 ms。给它们各做一个档位，跑起来一模一样，UI 上写 13 是假精度。
2. **自适应路径最少 2 帧（20 ms）**：`.max(2)` 是硬的。1 帧（10 ms）只能通过 `static_target_ms` 走固定目标路径 —— 这就是「极低延迟」档必须带 `staticTargetMs: 10` 的原因，也是 Auto 降到 1 帧时必须换成 static 配置的原因（已按此实现）。

所以 1.2.0 里 Auto 的做法是：**算连续值，报换算后的真实帧数**。估算 16 ms → 2 帧 20 ms；估算 22 ms → 3 帧 30 ms。首页直接显示 `20ms/2帧`，reason 写「需要 ≥16ms → 20ms（2 帧）」。

## 要让 13 / 15 / 17 真实存在：把帧长改成 5 ms

Opus 的 CELT 层支持 2.5 / 5 / 10 / 20 ms 帧。改成 5 ms 帧后：

- 量化粒度 10 ms → **5 ms**，可得深度 5(1 帧)/10/15/20/25…，13→15、17→20，至少不再只有 10 的倍数。
- **编码延迟直接 -5 ms**：编码器必须攒满一帧才能出包，10 ms 帧就是 10 ms 的硬延迟，5 ms 帧是 5 ms。这是整条链路里唯一还能再砍一刀的地方 —— 比"减少 jitter buffer"收益更确定，因为深度已经压到 1 帧了。
- 理论最低链路延迟：采集缓冲（WASAPI 10 ms 周期）+ 编码 5 + 网络 + 深度 5 + 解码 + Oboe burst。

代价：

- 包率 100 → 200 pps。128 kbps 下每包 80 B 载荷 + 28 B 头，头部开销从 17% 升到 35%，实际带宽约 172 kbps。局域网可接受。
- `ACCEL_WINDOW_FRAMES = 2`（现在是 2 帧 = 20 ms）必须改成 4 帧，否则 WSOLA 的加速窗口缩到 10 ms，低频（67–375 Hz）再也无法通过加速消除，只能靠丢帧 —— 会退化成"吞字"。
- Oboe 输出回调从 480 帧变 240 帧（5 ms）。Oboe 要求至少 2 个 burst，5 ms 回调在某些机型上会 underrun，需要实测。
- `OPUS_FRAME_SIZE`/`OPUS_FRAME_SAMPLES` 在 16 个文件里被引用 217 次，其中部分是 const 数组尺寸、测试断言（480/960）、以及"一帧 = 一包 = 一个序列号"的假设。全部要过一遍。

## 落地顺序（1.2.0 验收通过后）

1. 先把 `OPUS_FRAME_SIZE` 之外的所有"按帧数写死"的常量改成按 `MILLIS_PER_FRAME` 推导：`ACCEL_WINDOW_FRAMES`、`OLA_LEN` 的注释前提、`MAX_MISSING_*`、`REORDER_TOLERANCE`、`EMERGENCY_MIN_MARGIN`、`LOG_INTERVAL_CALLBACKS`、`DOWN_DWELL_MS`。
2. `OPUS_FRAME_SIZE` 改 240，跑 `cargo test -p gemacast-core`，按编译错误逐个修（预计集中在 `jitter/manager_tests.rs` 与 `audio/mod.rs` 的断言）。
3. 编 PC 端 + Android，真机对比：同一位置、同一片源，10 ms 帧 ultra vs 5 ms 帧 ultra，看「播放不连续」计数与主观体感。
4. 通过则把 5 ms 帧做成可选（不建议全局默认，因为 Oboe burst 与包率开销都是机型相关）。

## 判据

- 5 ms 帧 + 1 帧深度（5 ms）不吞字，且主观延迟低于 10 ms 帧 + 1 帧（10 ms）。
- 丢包 0.1% 时不再出现"每 2.5 秒吞一次"（那是 PCM 4 包/帧的老问题，与帧长无关，别混在一起判）。
- 包率翻倍后 CPU 上升 < 3%（单核）。
