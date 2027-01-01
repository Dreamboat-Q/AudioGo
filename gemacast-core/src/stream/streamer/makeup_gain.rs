//! Send-side automatic make-up gain.
//!
//! WASAPI loopback captures the endpoint mix, i.e. *after* the Windows volume
//! slider. With the slider at 39 % the captured waveform is about 8 dB quieter
//! than the source — which is why "±0 dB" on the phone sounded tiny next to
//! every other app, and why moving the manual gain slider (+8 dB or so) was the
//! only way to hear it properly. The right amount changes whenever the PC
//! slider moves, so a fixed phone-side number cannot track it.
//!
//! This stage levels the captured program toward a fixed average level before
//! it is broadcast to the encoders. Design constraints, in order:
//!
//! * **Boost only.** Gain never drops below 1.0, so loud material is untouched.
//! * **Bounded.** At most +24 dB (`MAX_GAIN`), so a quiet passage cannot be
//!   blown up into noise.
//! * **Steady, not reactive.** The level meter averages *power* and is
//!   deliberately slow (1 s up / 3 s down); the gain only moves when the
//!   desired value leaves a ±1.5 dB dead band around the current gain, and
//!   then slews at a capped rate (3 dB/s up, 8 dB/s down). Tracking speech
//!   syllable by syllable — which an earlier version did — makes the level
//!   breathe audibly and writes a log line every couple of seconds.
//! * **Quick first estimate.** A slow meter alone would take half a minute to
//!   find the right boost after every (re)connect, so the first 200 ms of
//!   non-silent audio set the gain in one step; the slow meter takes over
//!   from there.
//! * **Quiet passages hold the envelope, not the gain.** Frames below
//!   `ENVELOPE_HOLD_RMS` do not move the level meter, so a background bed cannot
//!   pump the gain up or lift a noise floor. They still receive the *current*
//!   gain. Skipping the multiplier on those frames created a noise gate: with
//!   the PC slider at 10 % a quiet game bed falls under the hold threshold while
//!   speech does not, so the bed lost the whole 24 dB boost and then crossed the
//!   encoder's silence marker — audible as background audio cutting in and out
//!   whenever the streamer stopped talking.
//! * **Only digital silence is skipped.** Anything above `INIT_FLOOR_RMS`
//!   (≈ −120 dBFS) is program material and can seed the first estimate, so a
//!   session that opens during a quiet passage still normalizes instead of
//!   waiting for speech.
//! * **Per-frame peak guard with smooth recovery.** A frame whose peak times the
//!   gain would pass `PEAK_CEILING` is scaled back for that frame; the reduction
//!   then releases over ~50 ms instead of snapping back on the next 10 ms frame.
//!   The slow gain keeps its state, so a single transient does not pump the
//!   level down; the smooth release also avoids the frame-boundary zipper that
//!   made loud passages sound torn when the guard engaged on consecutive frames.
//!
//! * **Quiet background lift — never an overall gain raise.** Field captures
//!   of a streamer with a deliberately quiet game bed show speech around
//!   −35…−40 dBFS RMS (100 ms) but the bed around −64…−71 dBFS — 25–30 dB
//!   underneath. A uniform makeup boost leaves that gap unchanged; raising the
//!   overall target made speech audibly too loud instead of fixing the bed.
//!   A second, long-release power envelope drives an extra +16 dB only while
//!   the post-makeup level sits below −38 dBFS RMS, ramping to 0 dB by −24 dBFS.
//!   Its attack is immediate so speech never receives the lift, and any frame's
//!   total gain (makeup × peak guard × lift) is still capped so the output
//!   sample peak never exceeds `PEAK_CEILING`.
//!
//! Everything is per-sample multiply-add on the capture task (960 samples per
//! 10 ms frame), so it adds no latency and no ordering change to the pipeline.

/// Target average level the stage tries to restore, about −15 dBFS RMS —
/// in the same range as mainstream music/video streaming loudness.
const TARGET_RMS: f32 = 0.18;
/// Target as mean power (RMS²). The envelope works on power, not amplitude:
/// averaging amplitude slants low and then over-boosts.
const TARGET_POWER: f32 = TARGET_RMS * TARGET_RMS;
/// Boost ceiling: +24 dB (16× linear). Sized for the observed use case: the
/// PC volume slider at ~15 % (≈ −16 dB) with speech near −25 dBFS RMS needs
/// roughly +25 dB to land on the target; the extra headroom covers lower
/// sliders while still keeping quiet-passage boosts bounded.
const MAX_GAIN: f32 = 16.0;
/// Boost ceiling in dB — `20·log10(MAX_GAIN)`, kept as a literal so the
/// clamp below and the docs cannot drift apart.
const MAX_GAIN_DB: f32 = 24.08;
/// Frames quieter than this (≈ −66 dBFS) hold the envelope so a quiet background
/// bed cannot pump the level meter, but they still receive the current gain.
/// This is a *measurement* gate only — never a playback gate.
const ENVELOPE_HOLD_RMS: f32 = 0.0005;
/// Lowest energy (≈ −120 dBFS) that may seed the first estimate. Digital zero
/// is real silence; anything above this is program material, however quiet the
/// PC volume slider has made it. The encoder sends a silence marker only for
/// exact zero frames so quiet program is never dropped downstream.
const INIT_FLOOR_RMS: f32 = 1.0e-6;
/// Per-frame sample ceiling after the gain; leaves headroom for the phone-side
/// soft limiter.
const PEAK_CEILING: f32 = 0.98;
/// Release step of the peak guard per 10 ms frame (tau ≈ 50 ms). Instant attack
/// catches the offending frame; smooth release keeps the guard from stepping
/// gain abruptly back up at the next 10 ms boundary.
const PEAK_RELEASE_ALPHA: f32 = 0.18;

// 1 - exp(-dt / tau) for a 10 ms frame.
/// Power envelope attack: tau 1.0 s. A sudden louder source reaches the new
/// level within about a second, so the gain starts coming down promptly.
const ENV_ATTACK_ALPHA: f32 = 0.00995;
/// Power envelope release: tau 4 s. Long enough that pauses between words or
/// sentences barely move the level meter, short enough to follow a deliberate
/// Windows volume change within seconds.
const ENV_RELEASE_ALPHA: f32 = 0.00250;
/// Non-silent frames averaged for the first gain estimate (200 ms).
const INIT_FRAMES: u32 = 20;
/// No gain change while the desired gain stays within this many dB of the
/// current gain — the hysteresis that stops the stage from chasing content.
const DEADBAND_DB: f32 = 1.5;
/// Fastest gain rise, dB per second: a +12 dB deficit is recovered in ~4 s.
const SLEW_UP_DB_PER_SEC: f32 = 3.0;
/// Fastest gain fall, dB per second: loud material sheds an old boost quickly.
const SLEW_DOWN_DB_PER_SEC: f32 = 8.0;
/// Duration of one processed frame, seconds (10 ms Opus frame).
const FRAME_SECS: f32 = 0.01;

/// Maximum extra gain for quiet passages (post-makeup RMS below
/// `LOW_LIFT_FULL_BELOW_DB`). Fifteen–sixteen dB is what lifts the measured
/// −40…−47 dBFS post-makeup game bed back into the −24…−31 dBFS range that the
/// glasses reproduce at the user's normal media volume, without making speech
/// any louder than the 4.10 baseline.
const LOW_LIFT_MAX_DB: f32 = 16.0;
/// Post-makeup RMS (dBFS) at or below which the full `LOW_LIFT_MAX_DB` applies.
const LOW_LIFT_FULL_BELOW_DB: f32 = -38.0;
/// Post-makeup RMS (dBFS) at or above which no low-level lift applies. Normal
/// speech after makeup sits well above this (about −12…−17 dBFS in the field),
/// so speech stays exactly at the 4.10 gain.
const LOW_LIFT_ZERO_ABOVE_DB: f32 = -24.0;
/// Power-envelope attack per 10 ms frame when the post-makeup level rises: half
/// the distance per frame, so the onset frame of speech is already inside the
/// zero-lift region and never receives the quiet boost.
const LOW_LIFT_ATTACK_ALPHA: f32 = 0.50;
/// Power-envelope release per 10 ms frame when the level falls (tau ≈ 160 ms):
/// the lift fades in over several hundred milliseconds after speech stops,
/// avoiding an abrupt pump at the pause boundary.
const LOW_LIFT_RELEASE_ALPHA: f32 = 0.06;

/// Slow automatic make-up gain with the invariants described in the module docs.
#[derive(Debug)]
pub(crate) struct AutoMakeupGain {
    /// Mean power of recent non-silent frames (linear, RMS²).
    smoothed_power: f32,
    gain: f32,
    /// Sum of the first `INIT_FRAMES` non-silent frame powers; the first gain
    /// estimate is the ratio of the target to their mean.
    init_power_sum: f32,
    init_frames: u32,
    /// Set once the first estimate has been applied; until then `gain` is 1.0
    /// and the frames pass through untouched.
    initialized: bool,
    /// Multiplier of `gain` imposed by the per-frame peak guard, 1.0 when no
    /// peak reduction is active. Attack is immediate, release is exponential.
    peak_scale: f32,
    /// Short-term power envelope *after* makeup and peak guard (linear RMS²),
    /// driving the quiet-background lift. `None` until the first initialized
    /// frame seeds it.
    low_level_env: Option<f32>,
    /// Quiet-background lift used on the most recent frame (linear, 1.0 = off).
    /// Reflected in the return value of `process`; `gain()` deliberately reports
    /// only the slow makeup gain for logging/stability.
    low_level_lift: f32,
}

impl AutoMakeupGain {
    pub(crate) fn new() -> Self {
        Self {
            smoothed_power: TARGET_POWER,
            gain: 1.0,
            init_power_sum: 0.0,
            init_frames: 0,
            initialized: false,
            peak_scale: 1.0,
            low_level_env: None,
            low_level_lift: 1.0,
        }
    }

    fn clamp_gain(gain: f32) -> f32 {
        gain.clamp(1.0, MAX_GAIN)
    }

    /// Current steady gain (linear). Logged by the capture loop; the per-frame
    /// peak guard is deliberately not reflected here.
    pub(crate) fn gain(&self) -> f32 {
        self.gain
    }

    /// Quiet-background lift used on the most recent frame (linear). 1.0 means
    /// the frame was outside the quiet region and received no extra boost.
    pub(crate) fn low_level_lift(&self) -> f32 {
        self.low_level_lift
    }

    /// Apply the current make-up gain in place and return the total linear gain
    /// used for this frame (makeup × peak guard × quiet-background lift).
    pub(crate) fn process(&mut self, samples: &mut [f32]) -> f32 {
        if samples.is_empty() {
            return self.gain;
        }

        let mut sum_sq = 0.0f32;
        let mut peak = 0.0f32;
        for &sample in samples.iter() {
            sum_sq += sample * sample;
            let magnitude = sample.abs();
            if magnitude > peak {
                peak = magnitude;
            }
        }
        let rms = (sum_sq / samples.len() as f32).sqrt();

        let power = rms * rms;

        // Envelope adaptation is deliberately held on quiet frames; the gain
        // multiplier below is not. Amplitude and gain are separate decisions.
        if !self.initialized {
            if rms >= INIT_FLOOR_RMS {
                self.init_power_sum += power;
                self.init_frames += 1;
                if self.init_frames >= INIT_FRAMES {
                    // First estimate from the 200 ms mean: set the gain in one
                    // step so a fresh session (or the first sound after silence)
                    // is at level within a fifth of a second instead of waiting
                    // out the slow meter.
                    let mean_power = (self.init_power_sum / self.init_frames as f32)
                        .max(INIT_FLOOR_RMS * INIT_FLOOR_RMS);
                    self.smoothed_power = mean_power;
                    self.gain = Self::clamp_gain((TARGET_POWER / mean_power).sqrt());
                    self.initialized = true;
                }
            }
        } else if rms >= ENVELOPE_HOLD_RMS {
            let alpha = if power > self.smoothed_power {
                ENV_ATTACK_ALPHA
            } else {
                ENV_RELEASE_ALPHA
            };
            self.smoothed_power += (power - self.smoothed_power) * alpha;
        }

        if self.initialized {
            // Desired steady gain in dB: how far the level sits below the
            // target. Never negative (boost only) and never past the ceiling.
            let floor_power = INIT_FLOOR_RMS * INIT_FLOOR_RMS;
            let desired_db = 10.0 * (TARGET_POWER / self.smoothed_power.max(floor_power)).log10();
            let desired_db = desired_db.clamp(0.0, MAX_GAIN_DB);

            let gain_db = 20.0 * self.gain.log10();
            let error_db = desired_db - gain_db;
            if error_db.abs() > DEADBAND_DB {
                let slew = if error_db < 0.0 {
                    SLEW_DOWN_DB_PER_SEC
                } else {
                    SLEW_UP_DB_PER_SEC
                };
                let step = (slew * FRAME_SECS).min(error_db.abs());
                let next_db = (gain_db + error_db.signum() * step).clamp(0.0, MAX_GAIN_DB);
                self.gain = Self::clamp_gain(10.0f32.powf(next_db / 20.0));
            }
        }

        // Apply the active gain to every frame — quiet program included. Only
        // a frame whose peak is zero (digital silence) multiplies to nothing.
        // The peak guard is stereo/whole-frame and recovers smoothly instead of
        // releasing fully on the next frame.
        let target_scale = if peak > 0.0 {
            (PEAK_CEILING / (peak * self.gain)).min(1.0)
        } else {
            1.0
        };
        if target_scale < self.peak_scale {
            self.peak_scale = target_scale;
        } else {
            self.peak_scale += (target_scale - self.peak_scale) * PEAK_RELEASE_ALPHA;
        }
        let applied = self.gain * self.peak_scale;

        // Quiet-background lift: decide from the post-makeup level of this
        // frame, with an immediate attack (so speech onset never gets the
        // lift) and a ~160 ms release (so the bed fades up smoothly in pauses).
        let mut lift = 1.0f32;
        if self.initialized {
            let post_power = (rms * applied) * (rms * applied);
            let env = match self.low_level_env {
                Some(prev) => {
                    let alpha = if post_power > prev {
                        LOW_LIFT_ATTACK_ALPHA
                    } else {
                        LOW_LIFT_RELEASE_ALPHA
                    };
                    let next = prev + (post_power - prev) * alpha;
                    self.low_level_env = Some(next);
                    next
                }
                None => {
                    self.low_level_env = Some(post_power);
                    post_power
                }
            };
            let env_db = 10.0 * env.max(INIT_FLOOR_RMS * INIT_FLOOR_RMS).log10();
            let lift_fraction = ((LOW_LIFT_ZERO_ABOVE_DB - env_db)
                / (LOW_LIFT_ZERO_ABOVE_DB - LOW_LIFT_FULL_BELOW_DB))
                .clamp(0.0, 1.0);
            lift = 10.0f32.powf((LOW_LIFT_MAX_DB * lift_fraction) / 20.0);
            // Never let the extra lift push a frame past the same ceiling the
            // makeup peak guard enforces. `peak * applied <= PEAK_CEILING` on
            // entry, so the headroom is at least 1.0.
            if peak > 0.0 {
                let headroom = PEAK_CEILING / (peak * applied);
                lift = lift.min(headroom.max(1.0));
            }
        }
        self.low_level_lift = lift;

        let total_gain = applied * lift;
        if (total_gain - 1.0).abs() > f32::EPSILON {
            for sample in samples.iter_mut() {
                *sample *= total_gain;
            }
        }
        total_gain
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const FRAME: usize = 960;

    fn tone(amplitude: f32, phase: &mut f32) -> Vec<f32> {
        (0..FRAME)
            .map(|i| {
                // 1 kHz-ish at 48 kHz, stereo interleaved: same value on both channels.
                let t = (*phase + i as f32) / 48.0;
                amplitude * (t * std::f32::consts::TAU).sin()
            })
            .collect()
    }

    fn gain_db(gain: f32) -> f32 {
        20.0 * gain.log10()
    }

    #[test]
    fn the_two_ceiling_constants_agree() {
        assert!(
            (gain_db(MAX_GAIN) - MAX_GAIN_DB).abs() < 0.01,
            "MAX_GAIN ({MAX_GAIN}x) is {:.2} dB but MAX_GAIN_DB says {MAX_GAIN_DB}",
            gain_db(MAX_GAIN)
        );
    }

    #[test]
    fn quiet_programme_is_boosted_toward_the_target() {
        let mut stage = AutoMakeupGain::new();
        let mut phase = 0.0f32;
        let mut gain = 1.0;
        // 45 s of a −26 dBFS tone (0.05 amplitude → RMS ≈ 0.035).
        for _ in 0..4500 {
            let mut frame = tone(0.05, &mut phase);
            phase += FRAME as f32;
            gain = stage.process(&mut frame);
        }
        // Target is 0.18 RMS vs. 0.035 RMS measured → +14.1 dB, under the +24 dB cap.
        let expected_db = 20.0 * (TARGET_RMS / (0.05 / std::f32::consts::SQRT_2)).log10();
        let settled_db = gain_db(gain);
        assert!(
            (settled_db - expected_db).abs() <= DEADBAND_DB + 0.1,
            "gain {settled_db:.2} dB should settle within the dead band of {expected_db:.2} dB"
        );
        assert!(gain > 3.0 && gain <= MAX_GAIN);
    }

    /// A slow steady-state meter must not delay the first boost: a freshly
    /// started session would play the first half minute too quietly. The first
    /// 200 ms of non-silent audio set the gain in one step; later movement is
    /// left to the dead-banded slew.
    #[test]
    fn the_first_estimate_lands_within_a_few_frames() {
        let mut stage = AutoMakeupGain::new();
        let mut phase = 0.0f32;
        for _ in 0..40 {
            let mut frame = tone(0.05, &mut phase);
            phase += FRAME as f32;
            stage.process(&mut frame);
        }
        let expected_db = 20.0 * (TARGET_RMS / (0.05 / std::f32::consts::SQRT_2)).log10();
        let settled_db = gain_db(stage.gain);
        assert!(
            (settled_db - expected_db).abs() < 0.5,
            "gain {settled_db:.2} dB should match the first estimate {expected_db:.2} dB after 40 frames"
        );
    }

    #[test]
    fn boost_never_exceeds_the_ceiling() {
        let mut stage = AutoMakeupGain::new();
        let mut phase = 0.0f32;
        let mut highest_gain = 1.0f32;
        let mut highest_peak = 0.0f32;
        // A very quiet tone sits inside the low-level lift region, so the
        // total gain is makeup (≤ MAX_GAIN) × low-level lift (≤ LOW_LIFT_MAX_DB)
        // while the sample peak must still never pass PEAK_CEILING.
        let max_total = MAX_GAIN * 10.0f32.powf(LOW_LIFT_MAX_DB / 20.0);
        for _ in 0..3000 {
            let mut frame = tone(0.001, &mut phase);
            phase += FRAME as f32;
            highest_gain = highest_gain.max(stage.process(&mut frame));
            highest_peak = highest_peak.max(frame.iter().fold(0.0f32, |m, s| m.max(s.abs())));
        }
        assert!(
            stage.gain() <= MAX_GAIN + 1e-3,
            "makeup gain {} passed MAX_GAIN",
            stage.gain()
        );
        assert!(
            highest_gain <= max_total + 1e-2,
            "total gain {highest_gain} passed the bounded makeup × lift ceiling {max_total}"
        );
        assert!(
            highest_peak <= PEAK_CEILING + 1e-3,
            "sample peak {highest_peak} passed the ceiling"
        );
    }

    #[test]
    fn loud_material_is_left_alone() {
        let mut stage = AutoMakeupGain::new();
        let mut phase = 0.0f32;
        let mut gain = 1.0;
        for _ in 0..50 {
            let mut frame = tone(0.6, &mut phase);
            phase += FRAME as f32;
            gain = stage.process(&mut frame);
        }
        assert!(
            (gain - 1.0).abs() < 1e-3,
            "loud material must not be attenuated or boosted, got {gain}"
        );
    }

    #[test]
    fn quiet_background_receives_the_active_gain_without_moving_the_envelope() {
        let mut stage = AutoMakeupGain::new();
        let mut phase = 0.0f32;
        // Establish a speech-level boost first (same RMS family as the field
        // case: a −42 dBFS source after a 10 % PC slider).
        for _ in 0..40 {
            let mut frame = tone(0.008, &mut phase);
            phase += FRAME as f32;
            stage.process(&mut frame);
        }
        let gain_before = stage.gain;
        assert!(
            gain_before > 8.0,
            "expected a strong boost, got {gain_before}"
        );

        // A quiet bed below the envelope-hold line must still be multiplied by
        // that boost: holding the level meter is not a playback gate.
        let mut quiet = tone(0.0004, &mut phase);
        let peak_before = quiet[..FRAME].iter().fold(0.0f32, |m, s| m.max(s.abs()));
        let applied = stage.process(&mut quiet);
        let peak_after = quiet[..FRAME].iter().fold(0.0f32, |m, s| m.max(s.abs()));

        assert!(
            (stage.gain - gain_before).abs() < 1e-4,
            "quiet bed moved the envelope: {gain_before} -> {}",
            stage.gain
        );
        assert!(
            (applied - gain_before).abs() < 0.05,
            "quiet bed applied {applied} instead of {gain_before}"
        );
        let ratio = peak_after / peak_before.max(1e-12);
        assert!(
            (ratio / gain_before - 1.0).abs() < 0.02,
            "quiet bed was scaled by {ratio}, expected {gain_before}"
        );
    }

    /// The field capture: speech at −35…−40 dBFS RMS and the quiet game bed
    /// at −64…−71 dBFS, 25–30 dB lower. After the 4.10 makeup gain speech sits
    /// near −15 dBFS and the bed near −43 dBFS, which disappears on the glasses.
    /// The low-level lift must raise that bed by ~16 dB while leaving speech
    /// frames — and the steady makeup gain — exactly at the 4.10 level.
    #[test]
    fn low_level_lift_restores_quiet_background_without_touching_speech() {
        let mut stage = AutoMakeupGain::new();
        let mut phase = 0.0f32;

        // Speech-level frames: 0.009 amplitude → RMS 0.00636 × 16 = 0.102
        // (−19.8 dBFS), above the −24 dBFS zero-lift line.
        for _ in 0..40 {
            let mut frame = tone(0.009, &mut phase);
            phase += FRAME as f32;
            let applied = stage.process(&mut frame);
            assert!(
                (applied - stage.gain).abs() < 0.05,
                "speech frame received unexpected lift: applied {applied} vs gain {}",
                stage.gain
            );
            assert!(
                stage.low_level_lift() <= 1.001,
                "speech frame had lift {}",
                stage.low_level_lift()
            );
        }
        let base = stage.gain;
        assert!(
            (base - MAX_GAIN).abs() < 0.05,
            "expected the 16× makeup ceiling, got {base}×"
        );

        // Quiet bed: 0.0006 amplitude → raw RMS 0.000424 (below the slow
        // envelope-hold line, so the makeup gain cannot move), post-makeup
        // RMS 0.00679 (−43.4 dBFS) → full +16 dB low-level lift after release.
        let mut last_applied = 1.0f32;
        let mut quiet_rms = 0.0f32;
        let mut quiet_peak = 0.0f32;
        for _ in 0..120 {
            let mut frame = tone(0.0006, &mut phase);
            phase += FRAME as f32;
            last_applied = stage.process(&mut frame);
            quiet_rms = (frame.iter().map(|s| s * s).sum::<f32>() / frame.len() as f32).sqrt();
            quiet_peak = quiet_peak.max(frame.iter().fold(0.0f32, |m, s| m.max(s.abs())));
        }
        let expected_lift = 10.0f32.powf(LOW_LIFT_MAX_DB / 20.0);
        assert!(
            (stage.gain - base).abs() < 1e-4,
            "quiet bed moved the steady makeup gain: {base} → {}",
            stage.gain
        );
        assert!(
            (stage.low_level_lift() / expected_lift - 1.0).abs() < 0.02,
            "quiet bed lift {} is not the full {expected_lift}×",
            stage.low_level_lift()
        );
        assert!(
            (last_applied - base * expected_lift).abs() < 0.1,
            "quiet bed applied {last_applied} instead of {}",
            base * expected_lift
        );
        let base_only_rms = (0.0006 / std::f32::consts::SQRT_2) * base;
        assert!(
            quiet_rms > base_only_rms * 5.5,
            "quiet bed RMS {quiet_rms} only rose from base-only {base_only_rms} — expected ~6.3×"
        );
        assert!(quiet_peak <= PEAK_CEILING + 1e-3);

        // Speech returning after a quiet stretch must drop the lift on its
        // very first frame and stay at the untouched 4.10 makeup level.
        let mut speech = tone(0.009, &mut phase);
        let applied = stage.process(&mut speech);
        let speech_peak = speech.iter().fold(0.0f32, |m, s| m.max(s.abs()));
        assert!(
            (stage.low_level_lift() - 1.0).abs() < 0.01,
            "lift did not drop on speech onset: {}×",
            stage.low_level_lift()
        );
        assert!(
            (applied - base).abs() < 0.1,
            "speech onset applied {applied} instead of base {base}"
        );
        assert!(speech_peak <= PEAK_CEILING + 1e-3);
    }

    #[test]
    fn low_level_lift_never_crosses_peak_ceiling() {
        let mut stage = AutoMakeupGain::new();
        let mut phase = 0.0f32;
        for _ in 0..40 {
            let mut frame = tone(0.009, &mut phase);
            phase += FRAME as f32;
            stage.process(&mut frame);
        }
        for _ in 0..120 {
            let mut frame = tone(0.0006, &mut phase);
            phase += FRAME as f32;
            stage.process(&mut frame);
        }
        assert!(
            stage.low_level_lift() > 5.0,
            "expected the lift to be active before the spike"
        );

        // A quiet-enough frame with one near-ceiling sample: without the
        // headroom cap the +16 dB lift would push it far past full scale.
        let mut spike = vec![0.0f32; FRAME];
        spike[0] = 0.061; // × 16 = 0.976 peak before any lift
        let applied = stage.process(&mut spike);
        let out_peak = spike.iter().fold(0.0f32, |m, s| m.max(s.abs()));
        assert!(
            out_peak <= PEAK_CEILING + 1e-3,
            "lifted spike peak {out_peak} passed PEAK_CEILING"
        );
        assert!(
            applied < MAX_GAIN * 2.0,
            "peak headroom did not cap the lift: applied {applied}×"
        );
    }

    #[test]
    fn digital_silence_is_not_amplified_or_measured() {
        let mut stage = AutoMakeupGain::new();
        let mut phase = 0.0f32;
        for _ in 0..40 {
            let mut frame = tone(0.008, &mut phase);
            phase += FRAME as f32;
            stage.process(&mut frame);
        }
        let gain_before = stage.gain;
        let mut frame = vec![0.0f32; FRAME];
        let _ = stage.process(&mut frame);
        assert_eq!(stage.gain, gain_before);
        assert!(frame.iter().all(|s| *s == 0.0));
    }

    /// The exact field failure: PC master volume at 10 % leaves a game bed at
    /// amplitude 0.0001 (−80 dBFS peak). The old stage returned before applying
    /// the +24 dB boost and the encoder replaced the frame with a silence
    /// marker; the phone heard gaps whenever the streamer paused. This pins the
    /// whole send-side chain: the quiet bed must leave the stage above the old
    /// encoder threshold and arrive as real Opus audio.
    #[test]
    fn low_volume_quiet_background_is_transmitted_instead_of_marked_silent() {
        use crate::audio::{
            FORMAT_FLAG_SIZE, FORMAT_OPUS, MAX_OPUS_PACKET_SIZE, SEQ_NUM_SIZE, create_opus_encoder,
        };
        use crate::domain::types::AudioBitrate;
        use crate::stream::streamer::encode::AudioFrameEncoder;

        let mut stage = AutoMakeupGain::new();
        let mut phase = 0.0f32;
        // 10 % PC slider on a speech-level source.
        for _ in 0..40 {
            let mut speech = tone(0.008, &mut phase);
            phase += FRAME as f32;
            stage.process(&mut speech);
        }
        assert!(stage.gain > 8.0);

        // Quiet background bed after the same 10 % slider.
        let mut bed = tone(0.0001, &mut phase);
        let applied = stage.process(&mut bed);
        assert!(applied > 8.0, "quiet bed must receive the active boost");
        let bed_rms = (bed.iter().map(|s| s * s).sum::<f32>() / bed.len() as f32).sqrt();
        assert!(
            bed_rms > 0.0005,
            "boosted bed RMS {bed_rms} is still in the old gated range"
        );

        let mut encoder = create_opus_encoder().unwrap();
        let mut opus_out = vec![0u8; MAX_OPUS_PACKET_SIZE];
        let mut packet = Vec::new();
        AudioFrameEncoder::encode(
            &bed,
            Some(&mut encoder),
            AudioBitrate::Opus(128_000),
            1,
            &mut opus_out,
            &mut packet,
        )
        .unwrap();
        assert_eq!(
            packet[SEQ_NUM_SIZE], FORMAT_OPUS,
            "quiet real audio must be encoded, not replaced by a silence marker"
        );
        assert!(packet.len() > SEQ_NUM_SIZE + FORMAT_FLAG_SIZE);
    }

    #[test]
    fn gain_drops_quickly_when_the_source_gets_louder() {
        let mut stage = AutoMakeupGain::new();
        let mut phase = 0.0f32;
        // 15 s of a quiet tone: the boost comes up to roughly +9 dB.
        for _ in 0..1500 {
            let mut frame = tone(0.02, &mut phase);
            phase += FRAME as f32;
            stage.process(&mut frame);
        }
        let before_db = gain_db(stage.gain);
        assert!(
            before_db > 6.0,
            "quiet tone should have raised the boost, got {before_db:.1} dB"
        );
        // The very first loud frame is already capped by the stateless peak guard.
        let mut loud = tone(0.9, &mut phase);
        let applied = stage.process(&mut loud);
        assert!(applied < 1.2, "applied gain {applied} should have dropped");
        assert!(
            loud.iter().all(|s| s.abs() <= PEAK_CEILING + 1e-3),
            "no sample may pass the peak ceiling"
        );
        // A sustained louder source sheds the boost: the envelope rises with a
        // 1 s time constant and the gain then falls at up to 8 dB/s until it is
        // inside the dead band of the (boost-free) target.
        let mut peak = 0.0f32;
        for _ in 0..500 {
            let mut frame = tone(0.4, &mut phase);
            phase += FRAME as f32;
            peak = peak.max(stage.process(&mut frame));
        }
        let after_db = gain_db(stage.gain);
        assert!(
            before_db - after_db > 5.0,
            "sustained loud passage should shed the boost: {before_db:.1} → {after_db:.1} dB"
        );
        assert!(peak <= MAX_GAIN + 1e-3);
    }

    #[test]
    fn a_single_transient_does_not_slam_the_gain_state() {
        let mut stage = AutoMakeupGain::new();
        let mut phase = 0.0f32;
        for _ in 0..400 {
            let mut frame = tone(0.02, &mut phase);
            phase += FRAME as f32;
            stage.process(&mut frame);
        }
        let before = stage.gain;
        let mut spike = vec![0.95f32; FRAME];
        let applied = stage.process(&mut spike);
        assert!(applied < 1.1, "the spike frame itself is peak-limited");
        assert!(spike.iter().all(|s| s.abs() <= PEAK_CEILING + 1e-3));
        // The smooth guard is separate from the slow gain state; the slow gain barely moved.
        assert!(
            stage.gain > before * 0.9,
            "gain state fell from {before} to {}",
            stage.gain
        );
    }

    #[test]
    fn peak_guard_releases_smoothly_and_never_exceeds_the_ceiling() {
        let mut stage = AutoMakeupGain::new();
        let mut phase = 0.0f32;
        for _ in 0..40 {
            let mut frame = tone(0.02, &mut phase);
            phase += FRAME as f32;
            stage.process(&mut frame);
        }
        let steady = stage.gain;
        assert!(steady > 4.0, "expected an active boost, got {steady}");

        let mut spike = vec![0.9f32; FRAME];
        let spike_applied = stage.process(&mut spike);
        assert!(spike_applied * 0.9 <= PEAK_CEILING + 1e-3);
        assert!(spike.iter().all(|s| s.abs() <= PEAK_CEILING + 1e-3));

        // The frame after the spike must not jump straight back to full gain;
        // recovery is monotonic across subsequent frames.
        let mut previous = 0.0f32;
        for i in 0..10 {
            let mut frame = tone(0.02, &mut phase);
            phase += FRAME as f32;
            let applied = stage.process(&mut frame);
            let peak_out = frame.iter().fold(0.0f32, |m, s| m.max(s.abs()));
            assert!(peak_out <= PEAK_CEILING + 1e-3);
            if i == 0 {
                assert!(
                    applied < steady * 0.3,
                    "next frame snapped back: applied={applied}, steady={steady}"
                );
            } else {
                assert!(
                    applied >= previous * 0.99,
                    "release must be smooth and monotonic: {previous} -> {applied}"
                );
            }
            previous = applied;
        }
        assert!(
            previous > steady * 0.75,
            "guard did not recover within 100 ms: {previous} vs {steady}"
        );
    }

    /// Speech is not a steady tone: syllables swing 6–12 dB several times a
    /// second. The earlier implementation chased that swing and audibly
    /// "breathed" between 17.5 and 24 dB. Once settled, the steady gain must
    /// stay put — count how often it moves by ≥ 0.5 dB across two minutes of
    /// bursting speech-like input and how far it drifts.
    #[test]
    fn gain_does_not_breathe_on_bursty_speech_like_input() {
        let mut stage = AutoMakeupGain::new();
        let mut phase = 0.0f32;
        let mut min_db = f32::INFINITY;
        let mut max_db = f32::NEG_INFINITY;
        let mut moves = 0u32;
        let mut last_db: Option<f32> = None;
        // 150 s of alternating bursts: 300 ms at −22 dBFS, 200 ms at −30 dBFS,
        // plus a 750 ms pause every 4 s (word / sentence gaps).
        for frame_index in 0..15000 {
            let t_s = frame_index as f32 * FRAME_SECS;
            let in_gap = (t_s % 4.0) > 3.25;
            let amp = if in_gap {
                0.0
            } else if ((t_s * 3.333) as u32).is_multiple_of(2) {
                0.079
            } else {
                0.032
            };
            let mut frame = tone(amp, &mut phase);
            phase += FRAME as f32;
            stage.process(&mut frame);
            if t_s >= 30.0 {
                let db = gain_db(stage.gain);
                min_db = min_db.min(db);
                max_db = max_db.max(db);
                if let Some(prev) = last_db
                    && (db - prev).abs() >= DEADBAND_DB * 0.5
                {
                    moves += 1;
                }
                last_db = Some(db);
            }
        }
        let swing = max_db - min_db;
        assert!(
            swing <= 3.0,
            "steady gain drifted {swing:.1} dB over two minutes ({min_db:.1}..{max_db:.1})"
        );
        assert!(
            moves <= 10,
            "gain stepped by ≥0.75 dB {moves} times in 120 s — that is breathing"
        );
    }
}
