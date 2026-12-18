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

  it('returns an adaptive bounded window for the low-latency preset', () => {
    const config = getPresetConfig('wired', fallback);
    // No fixed target: a static 10 ms target is a single Opus frame and starves.
    expect(config.staticTargetMs).toBeUndefined();
    expect(config.minDepthMs).toBe(12);
    expect(config.comfortCapMs).toBe(25);
  });

  it('keeps every latency tier ordered from tight to loose', () => {
    const tiers = ['wired', 'fast', 'balanced', 'stable', 'resilient'] as const;
    const caps = tiers.map((id) => getPresetConfig(id, fallback).comfortCapMs);
    const floors = tiers.map((id) => getPresetConfig(id, fallback).minDepthMs);
    for (let i = 1; i < tiers.length; i++) {
      expect(caps[i]).toBeGreaterThan(caps[i - 1]);
      expect(floors[i]).toBeGreaterThan(floors[i - 1]);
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
