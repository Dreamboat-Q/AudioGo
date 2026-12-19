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
export const AUTO_CANDIDATES: PresetId[] = [
  'ultra',
  'wired',
  'fast',
  'balanced',
  'stable',
  'resilient',
];

export const AUTO_MIN_REQUIRED_MS = 20;
export const AUTO_MAX_REQUIRED_MS = 220;
/** Climb (safer preset) needs no confirmation; dropping needs this many. */
export const AUTO_DOWNGRADE_CONFIRMATIONS = 3;
/** Minimum time between two "towards lower latency" switches. */
export const AUTO_COOLDOWN_MS = 5 * 60 * 1000;
/**
 * Ultra is one 10 ms frame of headroom: a single late packet is an audible PLC
 * drop. Auto therefore only adopts it after the link has proved over several
 * samples that nothing is late, and only on an explicit 5 GHz association.
 */
export const AUTO_ULTRA_CONFIRMATIONS = 3;
/** Ultra's own cooldown: shorter than the generic one, because the gate above
 * already requires a *sustained* clean link rather than one quiet second. */
export const AUTO_ULTRA_COOLDOWN_MS = 60 * 1000;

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

/**
 * Whether the current sample proves a link can carry a single-frame buffer.
 *
 * Deliberately strict: an explicit 5 GHz association (2.4 GHz has DTIM batching
 * that no jitter measurement captures), a *measured* jitter (zero means "no
 * samples yet", not "perfect link"), at most 2 ms of it, and essentially no
 * loss. `requiredDepthMs` keeps its own 20 ms floor, so this gate is additive —
 * it can only ever lower the auto target to Ultra, never raise any other tier.
 */
export function ultraEligible(sample: LinkSample): boolean {
  if (sample.link !== 'wifi5Ghz') return false;
  const jitter = sample.jitterMs;
  if (!Number.isFinite(jitter) || jitter <= 0 || jitter > 2) return false;
  return (sample.lossPct ?? 0) < 0.5;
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
  private ultraStreak = 0;
  private lastChangeAt = 0;

  reset(): void {
    this.current = null;
    this.downgradeStreak = 0;
    this.ultraStreak = 0;
    this.lastChangeAt = 0;
  }

  getCurrent(): PresetId | null {
    return this.current;
  }

  decide(sample: LinkSample, now: number): AutoDecision {
    const required = requiredDepthMs(sample);
    // Count consecutive samples that clear the Ultra gate. Any sample that does
    // not clear it resets the count, so a single late packet costs the whole
    // streak rather than being averaged away.
    this.ultraStreak = ultraEligible(sample) ? this.ultraStreak + 1 : 0;

    let target = presetForDepth(required);
    if (target === 'wired' && this.ultraStreak >= AUTO_ULTRA_CONFIRMATIONS) {
      target = 'ultra';
    }
    const reason = this.describe(sample, required, target);

    if (this.current === null) {
      // The first decision is measured, never provisional: adopt it at once.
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
    // Ultra carries its own, shorter cooldown because its gate already demands
    // a sustained clean streak, and its confirmation count is that streak.
    this.downgradeStreak += 1;
    const toUltra = target === 'ultra';
    const coolDownMs = toUltra ? AUTO_ULTRA_COOLDOWN_MS : AUTO_COOLDOWN_MS;
    const cooledDown = now - this.lastChangeAt >= coolDownMs;
    const confirmations = toUltra ? this.ultraStreak : this.downgradeStreak;
    const neededConfirmations = toUltra ? AUTO_ULTRA_CONFIRMATIONS : AUTO_DOWNGRADE_CONFIRMATIONS;
    if (confirmations >= neededConfirmations && cooledDown) {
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
