import type { NetworkLink, PresetId } from './types';
import { getPresetConfig, JITTER_PRESETS } from './presets';
import type { JitterConfig } from './types';

/**
 * Auto preset selection, scored from *measurements* rather than from the link
 * band alone.
 *
 * Design rule (from the field): Auto must never behave like "sit at the lowest
 * preset, stutter, climb one step, stutter again". It therefore
 *
 *  1. estimates the buffer depth the current link actually needs
 *     (`requiredDepthMs`), from measured jitter and loss,
 *  2. picks the *lowest-latency preset whose comfort cap can cover that depth*,
 *  3. and moves with hysteresis: climbing to a higher (safer) preset is
 *     immediate, dropping back to a lower one needs several consecutive clean
 *     samples plus a cooldown, so a single quiet second cannot yo-yo the buffer.
 */

/** Latency tiers in ascending comfort cap, i.e. ascending latency. */
export const AUTO_CANDIDATES: PresetId[] = ['wired', 'fast', 'balanced', 'stable', 'resilient'];

export const AUTO_MIN_REQUIRED_MS = 20;
export const AUTO_MAX_REQUIRED_MS = 220;
/** Climb (safer preset) needs no confirmation; dropping needs this many. */
export const AUTO_DOWNGRADE_CONFIRMATIONS = 3;
/** Minimum time between two "towards lower latency" switches. */
export const AUTO_COOLDOWN_MS = 5 * 60 * 1000;

export type LinkSample = {
  link: NetworkLink;
  /** EMA inter-arrival jitter reported by the jitter buffer, milliseconds. */
  jitterMs: number;
  /** Packet loss over the recent window, percent (0 when unknown). */
  lossPct?: number;
};

export type AutoDecision = {
  presetId: PresetId;
  config: JitterConfig;
  /** Human-readable justification for the home screen. */
  reason: string;
  changed: boolean;
};

/** Depth the link needs, in ms, before the time-scaler has to fight. */
export function requiredDepthMs(sample: LinkSample): number {
  const jitter = Number.isFinite(sample.jitterMs) ? Math.max(0, sample.jitterMs) : 0;
  // Two jitter periods cover a late packet without stretching: one period of
  // slip is absorbed by the buffer, the second before WSOLA has to act.
  let required = Math.round(jitter * 2 + 4);

  // Unknown / 2.4 GHz links have DTIM batching and scan pauses that a 5 GHz
  // measurement does not show, so they get a floor of their own.
  if (sample.link === 'wifi2_4Ghz' || sample.link === 'wifiUnknown' || sample.link === 'unknown') {
    required = Math.max(required, 30);
  }

  const loss = sample.lossPct ?? 0;
  if (loss >= 5) required = Math.max(required, 120);
  else if (loss >= 2) required = Math.max(required, 60);

  return Math.min(AUTO_MAX_REQUIRED_MS, Math.max(AUTO_MIN_REQUIRED_MS, required));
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

/**
 * Stateful hysteresis around {@link presetForDepth}.
 *
 * Pure w.r.t. the clock: callers pass `now`, so the behaviour is testable
 * without timers.
 */
export class AutoPresetSelector {
  private current: PresetId | null = null;
  private downgradeStreak = 0;
  private lastChangeAt = 0;

  reset(): void {
    this.current = null;
    this.downgradeStreak = 0;
    this.lastChangeAt = 0;
  }

  getCurrent(): PresetId | null {
    return this.current;
  }

  decide(sample: LinkSample, now: number): AutoDecision {
    const required = requiredDepthMs(sample);
    const target = presetForDepth(required);
    const reason = this.describe(sample, required, target);

    if (this.current === null) {
      this.current = target;
      this.lastChangeAt = now;
      this.downgradeStreak = 0;
      return { presetId: target, config: getPresetConfig(target, JITTER_PRESETS[0].config!), reason, changed: true };
    }

    const targetIndex = AUTO_CANDIDATES.indexOf(target);
    const currentIndex = AUTO_CANDIDATES.indexOf(this.current);

    if (targetIndex === currentIndex) {
      this.downgradeStreak = 0;
      return {
        presetId: this.current,
        config: getPresetConfig(this.current, JITTER_PRESETS[0].config!),
        reason,
        changed: false,
      };
    }

    const climbing = targetIndex > currentIndex;
    if (climbing) {
      // A link that just got worse is handled at once: a late preset costs one
      // stutter, a late climb costs a stream of them.
      this.current = target;
      this.downgradeStreak = 0;
      this.lastChangeAt = now;
      return { presetId: target, config: getPresetConfig(target, JITTER_PRESETS[0].config!), reason, changed: true };
    }

    // Towards lower latency: require several clean samples *and* a cooldown.
    this.downgradeStreak += 1;
    const cooledDown = now - this.lastChangeAt >= AUTO_COOLDOWN_MS;
    if (this.downgradeStreak >= AUTO_DOWNGRADE_CONFIRMATIONS && cooledDown) {
      this.current = target;
      this.downgradeStreak = 0;
      this.lastChangeAt = now;
      return { presetId: target, config: getPresetConfig(target, JITTER_PRESETS[0].config!), reason, changed: true };
    }

    return {
      presetId: this.current,
      config: getPresetConfig(this.current, JITTER_PRESETS[0].config!),
      reason,
      changed: false,
    };
  }

  private describe(sample: LinkSample, required: number, target: PresetId): string {
    const label = JITTER_PRESETS.find((preset) => preset.id === target)?.name ?? target;
    const loss = sample.lossPct ?? 0;
    const lossPart = loss >= 0.5 ? `，丢包 ${loss.toFixed(1)}%` : '';
    return `自动 → ${label}（抖动 ${sample.jitterMs.toFixed(0)}ms${lossPart}，需要 ≥${required}ms 缓冲）`;
  }
}
