import type { JitterConfig, PresetId } from './types';

export type PresetDefinition = {
  id: PresetId;
  name: string;
  description: string;
  config: JitterConfig | null;
};

export const JITTER_PRESETS: PresetDefinition[] = [
  {
    id: 'auto',
    name: 'Auto',
    description: '自动寻找当前连接下稳定的最低延迟。',
    config: {
      minDepthMs: 25,
      comfortCapMs: 1000,
      peakDecayHalflifeMs: 0,
      resumeThresholdPct: 0.25,
    },
  },
  {
    id: 'wired',
    name: 'Wired',
    description: '适用于近乎完美的连接。固定 10 ms 缓冲。',
    config: {
      minDepthMs: 0,
      comfortCapMs: 10,
      peakDecayHalflifeMs: 1000,
      resumeThresholdPct: 0.5,
      staticTargetMs: 10,
    },
  },
  {
    id: 'fast',
    name: 'Fast',
    description: '适用于良好的 5 GHz Wi-Fi。固定 30 ms 缓冲，延迟很低。',
    config: {
      minDepthMs: 10,
      comfortCapMs: 30,
      peakDecayHalflifeMs: 1000,
      resumeThresholdPct: 0.5,
      staticTargetMs: 30,
    },
  },
  {
    id: 'balanced',
    name: 'Balanced',
    description: '适用于大多数 Wi-Fi 网络。固定 60 ms 缓冲，兼顾稳定与低延迟。',
    config: {
      minDepthMs: 20,
      comfortCapMs: 60,
      peakDecayHalflifeMs: 1000,
      resumeThresholdPct: 0.5,
      staticTargetMs: 60,
    },
  },
  {
    id: 'stable',
    name: 'Stable',
    description: '适用于拥堵或 2.4 GHz Wi-Fi。固定 120 ms 缓冲，提供更多余量。',
    config: {
      minDepthMs: 40,
      comfortCapMs: 120,
      peakDecayHalflifeMs: 1000,
      resumeThresholdPct: 0.5,
      staticTargetMs: 120,
    },
  },
  {
    id: 'resilient',
    name: 'Resilient',
    description: '适用于较差的 Wi-Fi 或息屏播放。固定 200 ms 缓冲，优先保证稳定。',
    config: {
      minDepthMs: 60,
      comfortCapMs: 200,
      peakDecayHalflifeMs: 1000,
      resumeThresholdPct: 0.5,
      staticTargetMs: 200,
    },
  },
  {
    id: 'custom',
    name: 'Custom',
    description: '手动设置缓冲参数。',
    config: null,
  },
  {
    id: 'nobuffer',
    name: 'No Buffer',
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
