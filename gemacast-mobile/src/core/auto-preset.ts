/**
 * Auto preset — the Rust jitter controller owns the live target.
 *
 * Field data on AudioGo 1.3.0 (2026-12-20, Xiaomi 13 Ultra on 5 GHz) showed why
 * a TypeScript tier picker must not drive the runtime target:
 *   - Rust's old Auto quantum=2 frames / hysteresis=3 frames stuck at 20 ms
 *     while `raw_target=3` (30 ms needed) on 1,500 of 1,612 depth lines.
 *   - After one 81 ms receive stall the TS selector jumped the *floor* from
 *     20 ms to 70 ms and held it for ~50 s, resetting the Rust controller and
 *     discarding its evidence-driven convergence back to 30 ms.
 *
 * With `preciseTarget: true` the Rust target controller resolves one 10 ms
 * frame per step, keeps a zero dead-zone, and never probes under the depth the
 * live delivery-gap evidence asks for. So Auto's job in TS is only:
 *   1. pick the persistent safety floor for the radio band (20 ms on 5 GHz,
 *      30 ms on 2.4 GHz / unknown for DTIM batching),
 *   2. hand Rust one stable adaptive config (400 ms cap, no static target),
 *   3. surface the *actual* effective target reported by playback telemetry.
 *
 * Jitter/loss spikes are deliberately NOT escalated into config changes here:
 * Rust's max-gap window already raises the target on the next callback, and
 * its evidence decays over seconds instead of pinning a coarse tier for 30-50 s.
 */
import type { JitterConfig, NetworkLink, PresetId } from './types';
import { getPresetConfig, JITTER_PRESETS } from './presets';

/** Input sample for the Auto floor selector. Jitter/loss are accepted for
 * compatibility with callers/metrics but do not drive config escalation. */
export type LinkSample = {
  link: NetworkLink;
  jitterMs?: number;
  lossPct?: number;
};

export const MILLIS_PER_FRAME = 10;

/** Auto never runs at 1 frame (static 10 ms collapsed in 1.3.0 field logs). */
export const AUTO_FRAMES_SAFE = 2;

/** 2.4 GHz / unknown links add one frame for DTIM beacon batching. */
export const AUTO_2G_FLOOR_FRAMES = 3;

/** Base adaptive cap: 400 ms (40 frames), 1-frame target steps in Rust. */
export const AUTO_CAP_MS = 400;

const AUTO_CANDIDATES: PresetId[] = ['ultra', 'wired', 'fast', 'balanced', 'stable', 'resilient'];

export type AutoDecision = {
  presetId: PresetId;
  /** Persistent floor in frames; live target comes from Rust telemetry. */
  targetFrames: number;
  targetMs: number;
  requiredMs: number;
  config: JitterConfig;
  reason: string;
  changed: boolean;
};

export function framesForMs(ms: number): number {
  return Math.max(1, Math.ceil(ms / MILLIS_PER_FRAME));
}

function capOf(presetId: PresetId): number {
  return getPresetConfig(presetId, JITTER_PRESETS[0].config!).comfortCapMs;
}

/** Lowest-latency preset whose cap covers `requiredDepth`. */
export function presetForDepth(requiredDepth: number): PresetId {
  for (const id of AUTO_CANDIDATES) {
    if (capOf(id) >= requiredDepth) return id;
  }
  return AUTO_CANDIDATES[AUTO_CANDIDATES.length - 1];
}

/** Nearest named tier for a frame count, for the badge label. */
export function framesToPreset(frames: number): PresetId {
  const ms = frames * MILLIS_PER_FRAME;
  for (const id of AUTO_CANDIDATES) {
    if (capOf(id) >= ms) return id;
  }
  return AUTO_CANDIDATES[AUTO_CANDIDATES.length - 1];
}

/** Persistent radio-band floor. Jitter is intentionally not part of this. */
export function baselineFrames(sample: Pick<LinkSample, 'link'>): number {
  if (
    sample.link === 'wifi2_4Ghz' ||
    sample.link === 'unknown' ||
    sample.link === 'wifiUnknown'
  ) {
    return AUTO_2G_FLOOR_FRAMES;
  }
  return AUTO_FRAMES_SAFE;
}

export function baselineDepthMs(sample: Pick<LinkSample, 'link'>): number {
  return baselineFrames(sample) * MILLIS_PER_FRAME;
}

function configForFrames(frames: number): JitterConfig {
  const ms = Math.max(AUTO_FRAMES_SAFE, frames) * MILLIS_PER_FRAME;
  const cap = Math.min(1000, Math.max(AUTO_CAP_MS, ms * 8));
  return {
    minDepthMs: ms,
    comfortCapMs: cap,
    peakDecayHalflifeMs: 0,
    resumeThresholdPct: 0.25,
    preciseTarget: true,
  };
}

/**
 * Thin floor selector. Only the persistent band floor can cause a config
 * change; volatility is handled by the Rust 1-frame adaptive controller.
 */
export class AutoPresetSelector {
  private currentFrames: number | null = null;
  private currentConfig: JitterConfig | null = null;

  getCurrentFrames(): number | null {
    return this.currentFrames;
  }

  reset(): void {
    this.currentFrames = null;
    this.currentConfig = null;
  }

  decide(sample: LinkSample, _now: number): AutoDecision {
    const frames = baselineFrames(sample);
    const ms = frames * MILLIS_PER_FRAME;
    const changed = this.currentFrames !== frames;
    if (changed) {
      this.currentFrames = frames;
      this.currentConfig = configForFrames(frames);
    }
    const config = this.currentConfig ?? configForFrames(frames);
    return {
      presetId: framesToPreset(frames),
      targetFrames: frames,
      targetMs: ms,
      requiredMs: ms,
      config,
      reason: `自动：最低${ms}ms 弹性底，按实测到达间隙以 10ms 为步长自适应`,
      changed,
    };
  }
}