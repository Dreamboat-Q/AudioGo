import type { JitterConfig, PresetId } from './types';

export type PresetDefinition = {
  id: PresetId;
  name: string;
  description: string;
  config: JitterConfig | null;
};

/**
 * Presets are all *adaptive with a bounded window*: the jitter manager walks the
 * target depth between `minDepthMs` (floor) and `comfortCapMs` (ceiling).
 *
 * A fixed `staticTargetMs: 10` used to drive the "低延迟" preset, but 10 ms is a
 * single 10 ms Opus frame — less than one packet of headroom. On any real Wi-Fi
 * link that guarantees intermittent starvation, and starvation is exactly what
 * the user hears as a swallowed syllable (PLC drop) followed by overlapping
 * audio while WSOLA catches up. The floor now sits at 20 ms (two frames) so the
 * probe can still get very close to the wire latency without ever sitting at a
 * depth that cannot survive one late packet.
 */
export const JITTER_PRESETS: PresetDefinition[] = [
  {
    id: 'auto',
    name: '自动',
    description: '按电脑端实测的链路类型自动选档，并在区间内自己找最低稳定值。',
    config: {
      minDepthMs: 25,
      comfortCapMs: 1000,
      peakDecayHalflifeMs: 0,
      resumeThresholdPct: 0.25,
    },
  },
  {
    id: 'ultra',
    name: '极低延迟',
    // The original Gemacast low-latency tier (v1.0/v1.1) was a static 10 ms
    // target, and that is the setting the user remembers as the least delayed
    // build. It is a single Opus frame of headroom, so one late packet is an
    // audible PLC drop (吞字) — but on a clean 5 GHz link nothing is late, the
    // time-scaler stays idle, and the pipeline runs at its wire latency. Keep it
    // as an explicit opt-in rather than the default: it is the ceiling of what
    // this transport can do, not a value that survives a busy channel.
    description: '固定 10 ms（1 帧）：最贴近线路的延迟，网络稍差就会吞字。',
    config: {
      minDepthMs: 10,
      comfortCapMs: 10,
      peakDecayHalflifeMs: 800,
      resumeThresholdPct: 0.5,
      staticTargetMs: 10,
    },
  },
  {
    id: 'wired',
    name: '低延迟',
    // 20 ms = two Opus frames. Everything below that is a guaranteed PLC drop on
    // any real link (that is the "吞字" the user hears), and any *moving* target
    // makes WSOLA stretch/compress back and forth (that is the "叠字"). Pinning
    // the window to a single value keeps the pipeline at 20 ms and leaves the
    // time-scaler idle: lowest latency that still survives one late packet.
    description: '固定 20 ms（2 帧）：不探测、不伸缩，能保证的最低延迟档。',
    config: {
      minDepthMs: 20,
      comfortCapMs: 20,
      peakDecayHalflifeMs: 800,
      resumeThresholdPct: 0.5,
    },
  },
  {
    id: 'fast',
    name: '快速',
    description: '自适应 20–40 ms：5 GHz Wi-Fi 的均衡选择。',
    config: {
      minDepthMs: 20,
      comfortCapMs: 40,
      peakDecayHalflifeMs: 800,
      resumeThresholdPct: 0.5,
    },
  },
  {
    id: 'balanced',
    name: '均衡',
    description: '自适应 25–70 ms：大多数家用 Wi-Fi 的默认档。',
    config: {
      minDepthMs: 25,
      comfortCapMs: 70,
      peakDecayHalflifeMs: 1000,
      resumeThresholdPct: 0.5,
    },
  },
  {
    id: 'stable',
    name: '稳定',
    description: '自适应 40–120 ms：拥堵或 2.4 GHz 环境。',
    config: {
      minDepthMs: 40,
      comfortCapMs: 120,
      peakDecayHalflifeMs: 1000,
      resumeThresholdPct: 0.5,
    },
  },
  {
    id: 'resilient',
    name: '强韧',
    description: '自适应 60–220 ms：弱网、息屏或跨房间，优先保证不断音。',
    config: {
      minDepthMs: 60,
      comfortCapMs: 220,
      peakDecayHalflifeMs: 1000,
      resumeThresholdPct: 0.5,
    },
  },
  {
    id: 'custom',
    name: '自定义',
    description: '手动设置缓冲参数。',
    config: null,
  },
  {
    id: 'nobuffer',
    name: '无缓冲',
    description: '音频到达后立即播放。无缓冲，也没有保护余量。',
    config: {
      minDepthMs: 0,
      comfortCapMs: 0,
      peakDecayHalflifeMs: 1000,
      resumeThresholdPct: 0,
      staticTargetMs: 0,
    },
  },
];

export function getPresetConfig(id: string, customConfig: JitterConfig): JitterConfig {
  if (id === 'custom' || id.startsWith('saved-')) return customConfig;
  const def = JITTER_PRESETS.find((p) => p.id === id);
  return def?.config ?? customConfig;
}
