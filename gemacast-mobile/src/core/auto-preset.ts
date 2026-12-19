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
 *     (`requiredDepthMs`), from measured jitter and loss — a continuous number
 *     in milliseconds, never a tier,
 *  2. converts that number to the *frames* the pipeline can actually represent
 *     (see {@link framesForMs}: the buffer is counted in 10 ms frames, so 13 ms
 *     and 17 ms both land on two frames — the rounding is reported, not hidden),
 *  3. and moves with hysteresis: one more frame of safety is adopted at once,
 *     dropping back needs several consecutive clean samples plus a cooldown, so
 *     a single quiet second cannot yo-yo the buffer.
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

/** One Opus frame: the unit the jitter buffer is actually counted in. */
export const MILLIS_PER_FRAME = 10;

/** Hard floor of the estimate itself (a link cannot need less than one frame). */
export const AUTO_MIN_REQUIRED_MS = 10;
export const AUTO_MAX_REQUIRED_MS = 220;
/** Climb (deeper buffer) needs no confirmation; dropping needs this many. */
export const AUTO_DOWNGRADE_CONFIRMATIONS = 3;
/**
 * Minimum time between two "towards lower latency" switches.
 *
 * This was five minutes, which the field showed to be a trap: the first
 * decision adopts whatever the link measured at connect time — when the
 * catch-up burst inflates jitter — so Auto could land on the deepest preset
 * and then sit there for a full five minutes while the user listened to a
 * 200 ms buffer. Three consecutive clean samples are already a strong filter;
 * the cooldown only has to stop a yo-yo, not lock the preset in.
 */
export const AUTO_COOLDOWN_MS = 30 * 1000;
/**
 * A single frame of headroom means one late packet is an audible PLC drop. Auto
 * therefore only adopts it after the link has proved over several samples that
 * nothing is late, and only on an explicit 5 GHz association.
 */
export const AUTO_ULTRA_CONFIRMATIONS = 3;
/** Ultra's own cooldown: shorter than the generic one, because the gate above
 * already requires a *sustained* clean link rather than one quiet second. */
export const AUTO_ULTRA_COOLDOWN_MS = 60 * 1000;
/** One frame: only reachable through the Ultra gate. */
export const AUTO_FRAMES_ULTRA = 1;
/** Two frames: the floor for any link that has not passed the Ultra gate. */
export const AUTO_FRAMES_SAFE = 2;

/**
 * A config change is not free: the Rust side treats one as a new config, turns
 * pre-buffering back on and may flush the queue down to 1.5x the target
 * (`JitterBufferManager` config poll). One frame of extra floor is therefore not
 * worth an audible re-buffer — the adaptive controller above the floor owns that
 * frame anyway. A gap this wide (or the streak below) is what justifies it.
 */
export const AUTO_UP_STEP_FRAMES = 2;
/** Consecutive samples needed before honouring a one-frame increase. */
export const AUTO_UP_STEP_CONFIRMATIONS = 2;

/**
 * Ceiling for the very first decision.
 *
 * The connect moment is the worst possible sample to trust: the receiver's
 * catch-up burst hands the jitter buffer hundreds of frames within one
 * callback, so the inter-arrival jitter it reports is far above what the same
 * link measures a second later. Adopting that number as the starting floor is
 * exactly the field report "it starts at maximum latency and never comes
 * down". Starting at 6 frames (60 ms) costs at most one re-buffer — climbing is
 * immediate — and keeps the first seconds intelligible.
 */
export const AUTO_START_MAX_FRAMES = 6;

export type LinkSample = {
  link: NetworkLink;
  /** EMA inter-arrival jitter reported by the jitter buffer, milliseconds. */
  jitterMs: number;
  /** Packet loss over the recent window, percent (0 when unknown). */
  lossPct?: number;
};

export type AutoDecision = {
  /** Nearest named tier, kept for the badge and for older call sites. */
  presetId: PresetId;
  /** Buffer depth the pipeline will actually run at, in frames. */
  targetFrames: number;
  /** Same depth in milliseconds — always a whole number of frames. */
  targetMs: number;
  /** The continuous estimate this frame count came from, in ms. */
  requiredMs: number;
  config: JitterConfig;
  /** Human-readable justification for the home screen. */
  reason: string;
  changed: boolean;
};

/** Frames needed to hold `ms` of audio. Rounding up is the safe direction. */
export function framesForMs(ms: number): number {
  const frames = Math.ceil(Math.max(0, ms) / MILLIS_PER_FRAME);
  return frames < AUTO_FRAMES_ULTRA ? AUTO_FRAMES_ULTRA : frames;
}

/**
 * Depth the link needs, in ms, before the time-scaler has to fight.
 *
 * Continuous on purpose: the number is the estimate, and the frame conversion
 * happens once, in {@link framesForMs}. Reporting the estimate lets the UI say
 * "needs 13 ms, running at 20 ms (2 frames)" instead of pretending 13 ms was
 * achievable.
 */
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
 * loss.
 */
export function ultraEligible(sample: LinkSample): boolean {
  if (sample.link !== 'wifi5Ghz') return false;
  const jitter = sample.jitterMs;
  if (!Number.isFinite(jitter) || jitter <= 0 || jitter > 2) return false;
  return (sample.lossPct ?? 0) < 0.5;
}

/**
 * Wider jitter band for *staying* on one frame.
 *
 * The reported jitter is whole milliseconds and on a healthy 5 GHz link it
 * hovers right around the 2 ms entry gate (2→3→2). Without a hold band that
 * wobble bounced the preset 10 ms ↔ 20 ms every few seconds; every switch
 * re-buffers and flushes the queue, which is audible. Entering still demands
 * the strict {@link ultraEligible} gate; leaving waits until the jitter
 * clearly exceeds this band (or loss appears).
 */
export const AUTO_ULTRA_HOLD_JITTER_MS = 4;

export function ultraHoldEligible(sample: LinkSample): boolean {
  if (sample.link !== 'wifi5Ghz') return false;
  const jitter = sample.jitterMs;
  if (!Number.isFinite(jitter) || jitter <= 0 || jitter > AUTO_ULTRA_HOLD_JITTER_MS) return false;
  return (sample.lossPct ?? 0) < 0.5;
}

/** Lowest-latency preset whose cap covers `requiredDepth`. */
export function presetForDepth(requiredDepth: number): PresetId {
  for (const id of AUTO_CANDIDATES) {
    if (capOf(id) >= requiredDepth) return id;
  }
  return AUTO_CANDIDATES[AUTO_CANDIDATES.length - 1];
}

/** Frame count the link needs, before hysteresis. */
export function targetFrames(sample: LinkSample): number {
  const required = requiredDepthMs(sample);
  const floor = ultraEligible(sample) ? AUTO_FRAMES_ULTRA : AUTO_FRAMES_SAFE;
  const wanted = framesForMs(required);
  return wanted < floor ? floor : wanted;
}

/** Nearest named tier for a frame count, for the badge label. */
export function framesToPreset(frames: number): PresetId {
  const ms = frames * MILLIS_PER_FRAME;
  for (const id of AUTO_CANDIDATES) {
    if (capOf(id) >= ms) return id;
  }
  return AUTO_CANDIDATES[AUTO_CANDIDATES.length - 1];
}

function configForFrames(frames: number): JitterConfig {
  if (frames <= AUTO_FRAMES_ULTRA) {
    // One frame is only reachable through the static path: the adaptive
    // controller pins its floor at `ceil(min_depth / 10).max(2)` frames
    // (`TargetController::reset_for_config`), so a non-static config can never
    // sit at one frame. This is exactly the Ultra preset's config, which is the
    // only 10 ms the Rust side already holds in the field.
    const ultra = getPresetConfig('ultra', JITTER_PRESETS[0].config!);
    return { ...ultra };
  }
  const ms = frames * MILLIS_PER_FRAME;
  const cap = Math.min(1000, Math.max(400, ms * 8));
  return {
    minDepthMs: ms,
    comfortCapMs: cap,
    peakDecayHalflifeMs: 0,
    resumeThresholdPct: 0.25,
  };
}

/**
 * Stateful hysteresis around {@link targetFrames}.
 *
 * State is kept in *frames*, which is the only thing the pipeline can express.
 * Pure w.r.t. the clock: callers pass `now`, so the behaviour is testable
 * without timers.
 */
export class AutoPresetSelector {
  private currentFrames: number | null = null;
  private downgradeStreak = 0;
  private ultraStreak = 0;
  private upStreak = 0;
  private lastChangeAt = 0;

  reset(): void {
    this.currentFrames = null;
    this.downgradeStreak = 0;
    this.ultraStreak = 0;
    this.upStreak = 0;
    this.lastChangeAt = 0;
  }

  /** Current frame depth, or null before the first decision. */
  getCurrentFrames(): number | null {
    return this.currentFrames;
  }

  /** Current tier name, or null before the first decision. */
  getCurrent(): PresetId | null {
    return this.currentFrames === null ? null : framesToPreset(this.currentFrames);
  }

  decide(sample: LinkSample, now: number): AutoDecision {
    const required = requiredDepthMs(sample);
    // Count consecutive samples that clear the one-frame gate. Any sample that
    // does not clear it resets the count, so a single late packet costs the
    // whole streak rather than being averaged away.
    const eligible = ultraEligible(sample);
    this.ultraStreak = eligible ? this.ultraStreak + 1 : 0;

    let target = targetFrames(sample);
    // A one-frame target is only honoured once the streak proves it.
    if (target <= AUTO_FRAMES_ULTRA && this.ultraStreak < AUTO_ULTRA_CONFIRMATIONS) {
      target = AUTO_FRAMES_SAFE;
    }
    // While already on one frame, mild jitter inside the hold band must not
    // push the target back to two — otherwise whole-ms noise around the gate
    // flaps 10 ms ↔ 20 ms and every switch flushes the queue.
    if (
      this.currentFrames === AUTO_FRAMES_ULTRA &&
      target > AUTO_FRAMES_ULTRA &&
      ultraHoldEligible(sample)
    ) {
      target = AUTO_FRAMES_ULTRA;
    }

    const reason = this.describe(sample, required, target);

    if (this.currentFrames === null) {
      // The first decision is measured, but the connect-moment measurement is
      // the least trustworthy sample this selector will ever see (catch-up
      // burst). Adopt it with a ceiling instead of at face value; the climb
      // path is immediate, so a genuinely deep link is back at its real depth
      // within a second or two.
      const start = Math.min(target, AUTO_START_MAX_FRAMES);
      this.currentFrames = start;
      this.lastChangeAt = now;
      this.downgradeStreak = 0;
      this.upStreak = 0;
      return this.decisionFor(start, required, reason, true);
    }

    if (target === this.currentFrames) {
      this.downgradeStreak = 0;
      this.upStreak = 0;
      return this.decisionFor(this.currentFrames, required, reason, false);
    }

    if (target > this.currentFrames) {
      // A bigger gap is adopted at once: too shallow a floor costs a stutter.
      // A single frame is left to the adaptive controller, which already owns
      // everything above the floor — paying a re-buffer for 10 ms would be a
      // net loss. Persist for two samples and even that frame is taken.
      this.downgradeStreak = 0;
      const gap = target - this.currentFrames;
      if (gap >= AUTO_UP_STEP_FRAMES) {
        this.upStreak = 0;
        this.currentFrames = target;
        this.lastChangeAt = now;
        return this.decisionFor(target, required, reason, true);
      }
      this.upStreak += 1;
      if (this.upStreak >= AUTO_UP_STEP_CONFIRMATIONS) {
        this.upStreak = 0;
        this.currentFrames = target;
        this.lastChangeAt = now;
        return this.decisionFor(target, required, reason, true);
      }
      return this.decisionFor(this.currentFrames, required, reason, false);
    }

    // Towards lower latency: require several clean samples *and* a cooldown.
    // The one-frame target carries its own, shorter cooldown because its gate
    // already demands a sustained clean streak.
    this.upStreak = 0;
    this.downgradeStreak += 1;
    const toUltra = target <= AUTO_FRAMES_ULTRA;
    const cooldownMs = toUltra ? AUTO_ULTRA_COOLDOWN_MS : AUTO_COOLDOWN_MS;
    const cooledDown = now - this.lastChangeAt >= cooldownMs;
    const confirmations = toUltra ? this.ultraStreak : this.downgradeStreak;
    const needed = toUltra ? AUTO_ULTRA_CONFIRMATIONS : AUTO_DOWNGRADE_CONFIRMATIONS;
    if (confirmations >= needed && cooledDown) {
      this.currentFrames = target;
      this.downgradeStreak = 0;
      this.lastChangeAt = now;
      return this.decisionFor(target, required, reason, true);
    }

    return this.decisionFor(this.currentFrames, required, reason, false);
  }

  private decisionFor(
    frames: number,
    requiredMs: number,
    reason: string,
    changed: boolean,
  ): AutoDecision {
    return {
      presetId: framesToPreset(frames),
      targetFrames: frames,
      targetMs: frames * MILLIS_PER_FRAME,
      requiredMs,
      config: configForFrames(frames),
      reason,
      changed,
    };
  }

  private describe(sample: LinkSample, required: number, frames: number): string {
    const ms = frames * MILLIS_PER_FRAME;
    const loss = sample.lossPct ?? 0;
    const lossPart = loss >= 0.5 ? `，丢包 ${loss.toFixed(1)}%` : '';
    // Show the continuous estimate next to what the pipeline can actually hold,
    // so a rounded-up frame count never looks like a fixed set of tiers.
    const rounding = ms > required ? ` → ${ms}ms（${frames} 帧）` : `，${frames} 帧`;
    return `自动：需要 ≥${required}ms${rounding}；抖动 ${sample.jitterMs.toFixed(0)}ms${lossPart}`;
  }
}
