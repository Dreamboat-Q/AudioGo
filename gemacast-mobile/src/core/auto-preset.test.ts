import { describe, it, expect } from 'bun:test';
import {
  AUTO_CAP_MS,
  AutoPresetSelector,
  baselineDepthMs,
  baselineFrames,
  framesForMs,
  framesToPreset,
  presetForDepth,
} from './auto-preset';

describe('frames and tier helpers', () => {
  it('rounds ms up to whole 10 ms frames', () => {
    expect(framesForMs(0)).toBe(1);
    expect(framesForMs(10)).toBe(1);
    expect(framesForMs(11)).toBe(2);
    expect(framesForMs(20)).toBe(2);
    expect(framesForMs(21)).toBe(3);
    expect(framesForMs(220)).toBe(22);
  });

  it('maps depths and frames onto named tiers for the badge', () => {
    expect(framesToPreset(1)).toBe('ultra');
    expect(framesToPreset(2)).toBe('wired');
    expect(framesToPreset(3)).toBe('fast');
    expect(framesToPreset(4)).toBe('fast');
    expect(framesToPreset(8)).toBe('stable');
    expect(framesToPreset(22)).toBe('resilient');
    expect(presetForDepth(20)).toBe('wired');
    expect(presetForDepth(40)).toBe('fast');
    expect(presetForDepth(70)).toBe('balanced');
    expect(presetForDepth(121)).toBe('resilient');
  });
});

describe('baseline radio-band floor', () => {
  it('uses 20 ms on 5 GHz / ethernet and 30 ms on 2.4 GHz / unknown', () => {
    expect(baselineFrames({ link: 'wifi5Ghz' })).toBe(2);
    expect(baselineFrames({ link: 'ethernet' })).toBe(2);
    expect(baselineFrames({ link: 'wifi2_4Ghz' })).toBe(3);
    expect(baselineFrames({ link: 'unknown' })).toBe(3);
    expect(baselineDepthMs({ link: 'wifi5Ghz' })).toBe(20);
    expect(baselineDepthMs({ link: 'wifi2_4Ghz' })).toBe(30);
  });
});

describe('AutoPresetSelector', () => {
  it('gives Rust one stable, precise adaptive config on 5 GHz', () => {
    const selector = new AutoPresetSelector();
    const decision = selector.decide({ link: 'wifi5Ghz', jitterMs: 3, lossPct: 0 }, 0);
    expect(decision.changed).toBe(true);
    expect(decision.targetFrames).toBe(2);
    expect(decision.targetMs).toBe(20);
    expect(decision.presetId).toBe('wired');
    expect(decision.config.minDepthMs).toBe(20);
    expect(decision.config.comfortCapMs).toBe(AUTO_CAP_MS);
    expect(decision.config.staticTargetMs).toBeUndefined();
    expect(decision.config.peakDecayHalflifeMs).toBe(0);
    expect(decision.config.preciseTarget).toBe(true);
    expect(decision.reason).toContain('自动');
    expect(decision.reason).toContain('10ms');
  });

  it('does not escalate jitter or one-off spikes into a coarse config change', () => {
    const selector = new AutoPresetSelector();
    selector.decide({ link: 'wifi5Ghz', jitterMs: 3, lossPct: 0 }, 0);
    for (const jitterMs of [15, 30, 80, 4]) {
      const decision = selector.decide({ link: 'wifi5Ghz', jitterMs, lossPct: 0 }, 15000);
      expect(decision.changed).toBe(false);
      expect(decision.targetFrames).toBe(2);
      expect(decision.config.minDepthMs).toBe(20);
      expect(decision.config.preciseTarget).toBe(true);
    }
  });

  it('only reconfigures when the persistent radio-band floor changes', () => {
    const selector = new AutoPresetSelector();
    selector.decide({ link: 'wifi5Ghz', jitterMs: 2, lossPct: 0 }, 0);
    const on24 = selector.decide({ link: 'wifi2_4Ghz', jitterMs: 2, lossPct: 0 }, 5000);
    expect(on24.changed).toBe(true);
    expect(on24.targetFrames).toBe(3);
    expect(on24.targetMs).toBe(30);
    expect(on24.config.minDepthMs).toBe(30);
    expect(on24.config.comfortCapMs).toBe(AUTO_CAP_MS);
    const back = selector.decide({ link: 'wifi5Ghz', jitterMs: 2, lossPct: 0 }, 10000);
    expect(back.changed).toBe(true);
    expect(back.targetFrames).toBe(2);
  });

  it('holds steady inside one band and resets cleanly', () => {
    const selector = new AutoPresetSelector();
    selector.decide({ link: 'wifi5Ghz', jitterMs: 1, lossPct: 0 }, 0);
    for (let i = 1; i <= 6; i += 1) {
      const d = selector.decide({ link: 'wifi5Ghz', jitterMs: 1 + (i % 3), lossPct: 0 }, i * 5000);
      expect(d.changed).toBe(false);
      expect(selector.getCurrentFrames()).toBe(2);
    }
    selector.reset();
    expect(selector.getCurrentFrames()).toBeNull();
    expect(selector.decide({ link: 'wifi5Ghz', jitterMs: 1 }, 0).changed).toBe(true);
  });
});
