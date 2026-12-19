import { describe, it, expect } from 'bun:test';
import {
  AUTO_COOLDOWN_MS,
  AUTO_DOWNGRADE_CONFIRMATIONS,
  AUTO_START_MAX_FRAMES,
  AUTO_ULTRA_CONFIRMATIONS,
  AutoPresetSelector,
  framesForMs,
  framesToPreset,
  presetForDepth,
  requiredDepthMs,
  targetFrames,
  ultraEligible,
} from './auto-preset';

describe('requiredDepthMs', () => {
  it('reports the continuous estimate, not a tier', () => {
    expect(requiredDepthMs({ link: 'wifi5Ghz', jitterMs: 4 })).toBe(12); // 4*2+4
    expect(requiredDepthMs({ link: 'wifi5Ghz', jitterMs: 6 })).toBe(16);
    expect(requiredDepthMs({ link: 'wifi5Ghz', jitterMs: 10 })).toBe(24);
    expect(requiredDepthMs({ link: 'wifi5Ghz', jitterMs: 20 })).toBe(44);
  });

  it('never asks for less than one frame', () => {
    expect(requiredDepthMs({ link: 'ethernet', jitterMs: 0 })).toBe(10);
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

describe('framesForMs', () => {
  it('rounds up, because a short buffer is a dropped syllable', () => {
    expect(framesForMs(0)).toBe(1);
    expect(framesForMs(10)).toBe(1);
    expect(framesForMs(11)).toBe(2);
    expect(framesForMs(12)).toBe(2);
    expect(framesForMs(13)).toBe(2);
    expect(framesForMs(17)).toBe(2);
    expect(framesForMs(20)).toBe(2);
    expect(framesForMs(21)).toBe(3);
    expect(framesForMs(220)).toBe(22);
  });
});

describe('targetFrames', () => {
  it('allows one frame only on a measured, near-perfect 5 GHz link', () => {
    expect(targetFrames({ link: 'wifi5Ghz', jitterMs: 1, lossPct: 0 })).toBe(1);
    // 3 ms of jitter is not proof enough: two frames.
    expect(targetFrames({ link: 'wifi5Ghz', jitterMs: 3, lossPct: 0 })).toBe(2);
    expect(targetFrames({ link: 'wifi2_4Ghz', jitterMs: 1, lossPct: 0 })).toBe(3);
  });

  it('follows the estimate upwards in single frames', () => {
    // 9 ms of jitter needs 22 ms, which is three frames.
    expect(targetFrames({ link: 'wifi5Ghz', jitterMs: 9 })).toBe(3);
    expect(targetFrames({ link: 'wifi5Ghz', jitterMs: 15 })).toBe(4);
    expect(targetFrames({ link: 'wifi5Ghz', jitterMs: 30 })).toBe(7);
  });
});

describe('framesToPreset', () => {
  it('maps a depth back to the nearest tier name', () => {
    expect(framesToPreset(1)).toBe('ultra');
    expect(framesToPreset(2)).toBe('wired');
    expect(framesToPreset(3)).toBe('fast');
    expect(framesToPreset(4)).toBe('fast');
    expect(framesToPreset(8)).toBe('stable');
    expect(framesToPreset(22)).toBe('resilient');
  });
});

describe('presetForDepth', () => {
  it('still resolves a tier from a millisecond figure', () => {
    expect(presetForDepth(20)).toBe('wired');
    expect(presetForDepth(40)).toBe('fast');
    expect(presetForDepth(70)).toBe('balanced');
    expect(presetForDepth(121)).toBe('resilient');
  });
});

describe('AutoPresetSelector', () => {
  const clean = { link: 'wifi5Ghz' as const, jitterMs: 3 };
  const noisy = { link: 'wifi5Ghz' as const, jitterMs: 30 };

  it('adopts the first decision immediately, in frames', () => {
    const selector = new AutoPresetSelector();
    const decision = selector.decide(clean, 0);
    expect(decision.targetFrames).toBe(2);
    expect(decision.targetMs).toBe(20);
    expect(decision.presetId).toBe('wired');
    expect(decision.changed).toBe(true);
    expect(decision.reason).toContain('自动');
  });

  it('deepens the buffer on the first bad sample', () => {
    const selector = new AutoPresetSelector();
    selector.decide(clean, 0);
    const decision = selector.decide(noisy, 1000);
    expect(decision.changed).toBe(true);
    expect(decision.targetFrames).toBeGreaterThan(2);
  });

  it('leaves a one-frame increase to the adaptive controller, then takes it', () => {
    const selector = new AutoPresetSelector();
    // 3 ms of jitter → two frames.
    expect(selector.decide(clean, 0).targetFrames).toBe(2);
    // 10 ms of jitter needs 24 ms → three frames. A single frame is not worth a
    // re-buffer on its own.
    const oneFrame = { link: 'wifi5Ghz' as const, jitterMs: 10 };
    const first = selector.decide(oneFrame, 15000);
    expect(first.changed).toBe(false);
    expect(first.targetFrames).toBe(2);
    // Persisting for a second sample commits it.
    const second = selector.decide(oneFrame, 30000);
    expect(second.changed).toBe(true);
    expect(second.targetFrames).toBe(3);
  });

  it('takes a two-frame jump immediately', () => {
    const selector = new AutoPresetSelector();
    selector.decide(clean, 0);
    // 15 ms of jitter needs 34 ms → four frames, i.e. two more than the floor.
    const decision = selector.decide({ link: 'wifi5Ghz', jitterMs: 15 }, 15000);
    expect(decision.changed).toBe(true);
    expect(decision.targetFrames).toBe(4);
  });

  it('needs several clean samples and a cooldown before dropping back', () => {
    const selector = new AutoPresetSelector();
    selector.decide(clean, 0);
    selector.decide(noisy, 1000); // climbs, sets lastChangeAt = 1000
    for (let i = 1; i < AUTO_DOWNGRADE_CONFIRMATIONS; i += 1) {
      expect(selector.decide(clean, 1000 + i * 1000).changed).toBe(false);
    }
    expect(selector.decide(clean, 2000).changed).toBe(false);
    const decision = selector.decide(clean, 1000 + AUTO_COOLDOWN_MS + 1);
    expect(decision.changed).toBe(true);
    expect(decision.targetFrames).toBe(2);
  });

  it('resets its streak when a sample is not clean', () => {
    const selector = new AutoPresetSelector();
    selector.decide(clean, 0);
    selector.decide(noisy, 1000);
    selector.decide(clean, 1001);
    selector.decide(noisy, 1002);
    selector.decide(clean, 1003);
    expect(selector.getCurrentFrames()).toBeGreaterThan(2);
  });

  it('does not flap while the estimate stays inside one frame', () => {
    const selector = new AutoPresetSelector();
    selector.decide({ link: 'wifi5Ghz', jitterMs: 12 }, 0);
    const before = selector.getCurrentFrames();
    for (let i = 1; i <= 20; i += 1) {
      selector.decide({ link: 'wifi5Ghz', jitterMs: 11 + (i % 3) }, i * 1000);
    }
    expect(selector.getCurrentFrames()).toBe(before);
  });
});

describe('auto → one frame gate', () => {
  it('only clears on a measured, near-perfect 5 GHz link', () => {
    expect(ultraEligible({ link: 'wifi5Ghz', jitterMs: 2, lossPct: 0 })).toBe(true);
    // An unmeasured link reports zero jitter; that is not a perfect link.
    expect(ultraEligible({ link: 'wifi5Ghz', jitterMs: 0, lossPct: 0 })).toBe(false);
    expect(ultraEligible({ link: 'wifi5Ghz', jitterMs: 3, lossPct: 0 })).toBe(false);
    expect(ultraEligible({ link: 'wifi5Ghz', jitterMs: 2, lossPct: 1 })).toBe(false);
    expect(ultraEligible({ link: 'wifi2_4Ghz', jitterMs: 1, lossPct: 0 })).toBe(false);
    expect(ultraEligible({ link: 'ethernet', jitterMs: 1, lossPct: 0 })).toBe(false);
  });

  it('requires a sustained streak before auto adopts one frame', () => {
    const selector = new AutoPresetSelector();
    const perfect = { link: 'wifi5Ghz' as const, jitterMs: 1, lossPct: 0 };
    selector.decide(perfect, 0);
    expect(selector.getCurrentFrames()).toBe(2);
    for (let i = 1; i < AUTO_ULTRA_CONFIRMATIONS; i += 1) {
      selector.decide(perfect, i * 15000);
      expect(selector.getCurrentFrames()).toBe(2);
    }
    // Streak is now satisfied; the one-frame cooldown still has to elapse.
    selector.decide(perfect, 59999);
    expect(selector.getCurrentFrames()).toBe(2);
    const decision = selector.decide(perfect, 60000);
    expect(decision.changed).toBe(true);
    expect(decision.targetFrames).toBe(1);
    expect(decision.targetMs).toBe(10);
    // One frame is the static path; the adaptive controller cannot sit there.
    expect(decision.config.staticTargetMs).toBe(10);
    expect(decision.config.minDepthMs).toBe(10);
  });

  it('keeps Auto adaptive (no static target) above one frame', () => {
    const selector = new AutoPresetSelector();
    const decision = selector.decide({ link: 'wifi5Ghz', jitterMs: 9 }, 0);
    expect(decision.targetFrames).toBe(3);
    expect(decision.config.minDepthMs).toBe(30);
    expect(decision.config.staticTargetMs).toBeUndefined();
    // The sentinel the Rust side recognises: fully adaptive, no static target.
    expect(decision.config.peakDecayHalflifeMs).toBe(0);
  });

  it('leaves one frame immediately when the link stops being clean', () => {
    const selector = new AutoPresetSelector();
    const perfect = { link: 'wifi5Ghz' as const, jitterMs: 1, lossPct: 0 };
    selector.decide(perfect, 0);
    selector.decide(perfect, 20000);
    selector.decide(perfect, 40000);
    selector.decide(perfect, 60000);
    expect(selector.getCurrentFrames()).toBe(1);
    const decision = selector.decide({ link: 'wifi5Ghz', jitterMs: 30 }, 61000);
    expect(decision.targetFrames).toBeGreaterThan(1);
    expect(decision.changed).toBe(true);
  });

  it('holds one frame through whole-ms jitter noise around the 2 ms gate', () => {
    const selector = new AutoPresetSelector();
    const perfect = { link: 'wifi5Ghz' as const, jitterMs: 1, lossPct: 0 };
    selector.decide(perfect, 0);
    selector.decide(perfect, 20000);
    selector.decide(perfect, 40000);
    selector.decide(perfect, 60000);
    expect(selector.getCurrentFrames()).toBe(1);

    // 3–4 ms is inside the hold band: one frame stays put instead of bouncing
    // 10 ms ↔ 20 ms on every other 5 s sample.
    for (let i = 0; i < 8; i += 1) {
      const jitterMs = i % 2 === 0 ? 3 : 4;
      const decision = selector.decide({ link: 'wifi5Ghz', jitterMs, lossPct: 0 }, 61000 + i * 5000);
      expect(decision.changed).toBe(false);
      expect(decision.targetFrames).toBe(1);
    }

    // A real spike (outside the hold band) still leaves after the usual
    // one-frame confirmations.
    const first = selector.decide({ link: 'wifi5Ghz', jitterMs: 6, lossPct: 0 }, 110000);
    expect(first.changed).toBe(false);
    const second = selector.decide({ link: 'wifi5Ghz', jitterMs: 6, lossPct: 0 }, 115000);
    expect(second.changed).toBe(true);
    expect(second.targetFrames).toBe(2);
  });
});

describe('auto → first-decision ceiling', () => {
  it('does not adopt a connect-burst measurement as the starting floor', () => {
    const selector = new AutoPresetSelector();
    // The connect moment: the catch-up burst inflates jitter far above what the
    // same link measures a second later. 80 ms would ask for 17 frames.
    const burst = { link: 'wifi5Ghz' as const, jitterMs: 80 };
    expect(targetFrames(burst)).toBe(17);

    const first = selector.decide(burst, 0);
    expect(first.targetFrames).toBe(AUTO_START_MAX_FRAMES);
    expect(first.targetMs).toBe(AUTO_START_MAX_FRAMES * 10);

    // Climbing is immediate: the very next sample reaches the real depth, so
    // the ceiling only ever costs the first moment of the session.
    const second = selector.decide(burst, 1000);
    expect(second.targetFrames).toBe(17);
    expect(second.changed).toBe(true);
  });

  it('still adopts a small first decision at face value', () => {
    const selector = new AutoPresetSelector();
    const decision = selector.decide({ link: 'wifi5Ghz', jitterMs: 4 }, 0);
    expect(decision.targetFrames).toBe(2); // 12 ms → 2 frames
  });
});
