import { describe, it, expect } from 'bun:test';
import { getPresetConfig, JITTER_PRESETS } from './presets';

describe('getPresetConfig', () => {
  const fallback = {
    minDepthMs: 999,
    comfortCapMs: 999,
    peakDecayHalflifeMs: 999,
    resumeThresholdPct: 0.99,
  };

  it('returns auto preset config', () => {
    const config = getPresetConfig('auto', fallback);
    expect(config.minDepthMs).toBe(25);
    expect(config.comfortCapMs).toBe(1000);
  });

  it('keeps the startup low-latency tier at a static single frame', () => {
    const config = getPresetConfig('ultra', fallback);
    // This is the v1.0/v1.1 "低延迟" behaviour restored as an explicit opt-in:
    // a static 10 ms target with a pinned window, so the time-scaler never runs.
    expect(config.staticTargetMs).toBe(10);
    expect(config.minDepthMs).toBe(10);
    expect(config.comfortCapMs).toBe(10);
  });

  it('keeps the low-latency preset pinned at two Opus frames', () => {
    const config = getPresetConfig('wired', fallback);
    // No fixed target and no moving window: a static 10 ms target is a single
    // Opus frame and starves (吞字), while a *moving* window makes WSOLA
    // stretch/compress back and forth (叠字). Pin both ends at 20 ms.
    expect(config.staticTargetMs).toBeUndefined();
    expect(config.minDepthMs).toBe(20);
    expect(config.comfortCapMs).toBe(20);
  });

  it('keeps every latency tier ordered from tight to loose', () => {
    const tiers = ['ultra', 'wired', 'fast', 'balanced', 'stable', 'resilient'] as const;
    const caps = tiers.map((id) => getPresetConfig(id, fallback).comfortCapMs);
    const floors = tiers.map((id) => getPresetConfig(id, fallback).minDepthMs);
    for (let i = 1; i < tiers.length; i++) {
      expect(caps[i]).toBeGreaterThan(caps[i - 1]);
      // Floors are allowed to tie (wired and fast both protect two frames);
      // they must never go backwards.
      expect(floors[i]).toBeGreaterThanOrEqual(floors[i - 1]);
    }
  });

  it('never sets a floor below one Opus frame', () => {
    for (const preset of JITTER_PRESETS) {
      if (!preset.config || preset.id === 'nobuffer') continue;
      expect(preset.config.minDepthMs).toBeGreaterThanOrEqual(10);
      expect(preset.config.comfortCapMs).toBeGreaterThanOrEqual(preset.config.minDepthMs);
    }
  });

  it('returns custom config for "custom" preset', () => {
    const config = getPresetConfig('custom', fallback);
    expect(config).toBe(fallback);
  });

  it('falls back to customConfig for unknown ID', () => {
    const config = getPresetConfig('nonexistent', fallback);
    expect(config).toBe(fallback);
  });
});

describe('JITTER_PRESETS data integrity', () => {
  it('all presets have unique IDs', () => {
    const ids = JITTER_PRESETS.map((p) => p.id);
    expect(new Set(ids).size).toBe(ids.length);
  });

  it('all presets except custom have non-null config', () => {
    for (const preset of JITTER_PRESETS) {
      if (preset.id === 'custom') {
        expect(preset.config).toBeNull();
      } else {
        expect(preset.config).not.toBeNull();
      }
    }
  });
});
