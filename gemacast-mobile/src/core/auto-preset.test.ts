import { describe, it, expect } from 'bun:test';
import {
  AUTO_COOLDOWN_MS,
  AUTO_DOWNGRADE_CONFIRMATIONS,
  AUTO_ULTRA_CONFIRMATIONS,
  AutoPresetSelector,
  presetForDepth,
  requiredDepthMs,
  ultraEligible,
} from './auto-preset';

const ms = (n: number) => n;

describe('requiredDepthMs', () => {
  it('covers two jitter periods on a clean 5 GHz link', () => {
    expect(requiredDepthMs({ link: 'wifi5Ghz', jitterMs: 4 })).toBe(20); // 4*2+4=12 → floor 20
    expect(requiredDepthMs({ link: 'wifi5Ghz', jitterMs: 10 })).toBe(24);
    expect(requiredDepthMs({ link: 'wifi5Ghz', jitterMs: 20 })).toBe(44);
  });

  it('never asks for less than two frames', () => {
    expect(requiredDepthMs({ link: 'ethernet', jitterMs: 0 })).toBe(20);
  });

  it('adds a band floor for 2.4 GHz and unknown links', () => {
    expect(requiredDepthMs({ link: 'wifi2_4Ghz', jitterMs: 2 })).toBe(30);
    expect(requiredDepthMs({ link: 'unknown', jitterMs: 0 })).toBe(30);
  });

  it('scales with loss', () => {
    expect(requiredDepthMs({ link: 'wifi5Ghz', jitterMs: 4, lossPct: 2 })).toBe(60);
    expect(requiredDepthMs({ link: 'wifi5Ghz', jitterMs: 4, lossPct: 6 })).toBe(120);
  });

  it('clamps to the hard ceiling', () => {
    expect(requiredDepthMs({ link: 'wifi5Ghz', jitterMs: 999 })).toBe(220);
  });
});

describe('presetForDepth', () => {
  it('picks the lowest cap that covers the requirement', () => {
    expect(presetForDepth(20)).toBe('wired');
    expect(presetForDepth(21)).toBe('fast');
    expect(presetForDepth(40)).toBe('fast');
    expect(presetForDepth(41)).toBe('balanced');
    expect(presetForDepth(70)).toBe('balanced');
    expect(presetForDepth(71)).toBe('stable');
    expect(presetForDepth(120)).toBe('stable');
    expect(presetForDepth(121)).toBe('resilient');
    expect(presetForDepth(999)).toBe('resilient');
  });
});

describe('AutoPresetSelector', () => {
  const clean = { link: 'wifi5Ghz' as const, jitterMs: 3 };
  const noisy = { link: 'wifi5Ghz' as const, jitterMs: 30 };

  it('adopts the first decision immediately', () => {
    const selector = new AutoPresetSelector();
    const decision = selector.decide(clean, 0);
    expect(decision.presetId).toBe('wired');
    expect(decision.changed).toBe(true);
    expect(decision.reason).toContain('自动');
  });

  it('climbs to a safer preset on the first bad sample', () => {
    const selector = new AutoPresetSelector();
    selector.decide(clean, ms(0));
    const decision = selector.decide(noisy, ms(1000));
    expect(decision.presetId).not.toBe('wired');
    expect(decision.changed).toBe(true);
  });

  it('needs several clean samples and a cooldown before dropping back', () => {
    const selector = new AutoPresetSelector();
    selector.decide(clean, 0);
    selector.decide(noisy, 1000); // climbs, sets lastChangeAt = 1000
    for (let i = 1; i < AUTO_DOWNGRADE_CONFIRMATIONS; i += 1) {
      expect(selector.decide(clean, 1000 + i * 1000).changed).toBe(false);
    }
    // Confirmed enough times, but still inside the cooldown window.
    expect(selector.decide(clean, 2000).changed).toBe(false);
    // After the cooldown, the downgrade lands.
    const decision = selector.decide(clean, 1000 + AUTO_COOLDOWN_MS + 1);
    expect(decision.changed).toBe(true);
    expect(decision.presetId).toBe('wired');
  });

  it('resets its streak when a sample is not clean', () => {
    const selector = new AutoPresetSelector();
    selector.decide(clean, 0);
    selector.decide(noisy, 1000);
    selector.decide(clean, 1001);
    selector.decide(noisy, 1002); // streak reset, back up (already up)
    selector.decide(clean, 1003);
    expect(selector.getCurrent()).not.toBe('wired');
  });

  it('does not flap while the requirement stays inside one cap', () => {
    const selector = new AutoPresetSelector();
    selector.decide({ link: 'wifi5Ghz', jitterMs: 12 }, 0);
    const before = selector.getCurrent();
    for (let i = 1; i <= 20; i += 1) {
      selector.decide({ link: 'wifi5Ghz', jitterMs: 11 + (i % 3) }, i * 1000);
    }
    expect(selector.getCurrent()).toBe(before);
  });
});

describe('auto → ultra gate', () => {
  it('only clears on a measured, near-perfect 5 GHz link', () => {
    expect(ultraEligible({ link: 'wifi5Ghz', jitterMs: 2, lossPct: 0 })).toBe(true);
    // An unmeasured link reports zero jitter; that is not a perfect link.
    expect(ultraEligible({ link: 'wifi5Ghz', jitterMs: 0, lossPct: 0 })).toBe(false);
    expect(ultraEligible({ link: 'wifi5Ghz', jitterMs: 3, lossPct: 0 })).toBe(false);
    expect(ultraEligible({ link: 'wifi5Ghz', jitterMs: 2, lossPct: 1 })).toBe(false);
    // 2.4 GHz has DTIM batching that no jitter measurement captures.
    expect(ultraEligible({ link: 'wifi2_4Ghz', jitterMs: 1, lossPct: 0 })).toBe(false);
    expect(ultraEligible({ link: 'ethernet', jitterMs: 1, lossPct: 0 })).toBe(false);
  });

  it('requires a sustained streak before auto adopts ultra', () => {
    const selector = new AutoPresetSelector();
    const perfect = { link: 'wifi5Ghz' as const, jitterMs: 1, lossPct: 0 };
    selector.decide(perfect, 0);
    expect(selector.getCurrent()).toBe('wired');
    for (let i = 1; i < AUTO_ULTRA_CONFIRMATIONS; i += 1) {
      selector.decide(perfect, i * 15000);
      expect(selector.getCurrent()).toBe('wired');
    }
    // Streak is now satisfied; the ultra cooldown still has to elapse.
    selector.decide(perfect, 59999);
    expect(selector.getCurrent()).toBe('wired');
    selector.decide(perfect, 60000);
    expect(selector.getCurrent()).toBe('ultra');
  });

  it('leaves ultra immediately when the link stops being clean', () => {
    const selector = new AutoPresetSelector();
    const perfect = { link: 'wifi5Ghz' as const, jitterMs: 1, lossPct: 0 };
    selector.decide(perfect, 0);
    for (let i = 1; i <= AUTO_ULTRA_CONFIRMATIONS; i += 1) {
      selector.decide(perfect, i * 20000);
    }
    selector.decide(perfect, 90000);
    expect(selector.getCurrent()).toBe('ultra');
    const decision = selector.decide({ link: 'wifi5Ghz', jitterMs: 30 }, 91000);
    expect(decision.presetId).not.toBe('ultra');
    expect(decision.changed).toBe(true);
  });
});

