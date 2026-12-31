use crate::traits::SessionManager;

/// Linear Windows endpoint gain at the user's normal PC volume (about 33% on
/// the Windows slider, where the system reports ≈-17.6 dB). AutoMakeupGain on
/// the PC already levels the loopback capture; scaling the phone side relative
/// to this anchor preserves the calibrated ≈audio-share (+22 dB, phone 3 steps,
/// PC 30–35%) loudness while keeping the PC slider and phone volume mutually
/// influential just like audio-share.
pub const REFERENCE_PC_LEVEL: f32 = 0.13215;

/// Cap for the reference-normalized PC multiplier (unity, ~33% slider). The
/// PC capture is already normalized to a hot program level by AutoMakeupGain;
/// boosting it again above the reference pushed phone peaks well past full
/// scale and made the output soft-clipper tear on loud material. Above the
/// reference the PC slider leaves the calibrated phone level unchanged; raising
/// phone/glasses volume stays the clean way to get louder.
pub const MAX_PC_MATCH_MULTIPLIER: f32 = 1.0;

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct VolumeMix {
    pub user_gain: f32,
    pub match_pc: bool,
    pub pc_level: Option<f32>,
    pub pc_muted: bool,
}

impl Default for VolumeMix {
    fn default() -> Self {
        Self {
            user_gain: 1.0,
            match_pc: false,
            pc_level: None,
            pc_muted: false,
        }
    }
}

impl VolumeMix {
    /// Replace the PC state from the current handshake. A missing value means
    /// this streamer cannot report PC volume; never retain the previous PC's state.
    pub fn update_pc_state(&mut self, state: Option<(f32, bool)>) {
        match state {
            Some((level, muted)) => {
                // Treat malformed remote values as an unknown PC level instead of
                // allowing NaN/Infinity to poison the effective output gain.
                self.pc_level = level.is_finite().then(|| level.clamp(0.0, 1.0));
                self.pc_muted = muted;
            }
            None => {
                self.pc_level = None;
                self.pc_muted = false;
            }
        }
    }

    /// Effective phone output gain.
    ///
    /// When matching is on, Windows volume scales the phone/glasses relative to
    /// the calibrated 33% reference (`pc_level / REFERENCE_PC_LEVEL`, capped at
    /// unity). At PC 30–35% the multiplier is ≈1.0, so the phone gain slider at
    /// 0 dB + AutoMakeupGain lands on the audio-share reference loudness;
    /// lowering the PC slider then lowers the stream proportionally while the
    /// phone volume keys still stack. Raising the PC slider above the reference
    /// never amplifies past the calibrated level because the capture is already
    /// normalized by AutoMakeupGain — a second boost drove the phone limiter
    /// into audible tearing on loud scenes.
    ///
    /// The PC **mute** flag is deliberately ignored. It used to force `0.0`, which
    /// silently killed playback whenever Windows was muted — while the phone was
    /// perfectly capable of playing. A mute is a PC-side playback decision, not a
    /// statement about the phone's speaker. It stays tracked in `pc_muted` for
    /// diagnostics only.
    pub fn effective(&self) -> f32 {
        if !self.match_pc {
            return self.user_gain;
        }
        match self.pc_level {
            Some(level) => {
                let ratio =
                    (level.clamp(0.0, 1.0) / REFERENCE_PC_LEVEL).min(MAX_PC_MATCH_MULTIPLIER);
                self.user_gain * ratio
            }
            None => self.user_gain,
        }
    }
}

pub struct VolumeController;

impl VolumeController {
    pub async fn apply_pc_state(
        volume_mix: &std::sync::Mutex<VolumeMix>,
        session: &dyn SessionManager,
        level: f32,
        muted: bool,
    ) {
        let effective = {
            let mut mix = volume_mix.lock().unwrap();
            mix.update_pc_state(Some((level, muted)));
            mix.match_pc.then(|| mix.effective())
        };

        if let Some(effective) = effective {
            session.set_volume(effective).await;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn close(a: f32, b: f32) -> bool {
        (a - b).abs() < 0.001
    }

    #[test]
    fn default_is_unity_unmatched_unmuted() {
        let mix = VolumeMix::default();
        assert_eq!(mix.user_gain, 1.0);
        assert!(!mix.match_pc);
        assert_eq!(mix.pc_level, None);
        assert!(!mix.pc_muted);
        assert_eq!(mix.effective(), 1.0);
    }

    #[test]
    fn missing_handshake_pc_state_clears_previous_level_and_mute() {
        let mut mix = VolumeMix {
            user_gain: 0.8,
            match_pc: true,
            pc_level: Some(0.2),
            pc_muted: true,
        };

        mix.update_pc_state(None);

        assert_eq!(mix.pc_level, None);
        assert!(!mix.pc_muted);
        assert_eq!(mix.effective(), 0.8);
    }

    #[test]
    fn handshake_pc_state_replaces_previous_level_and_mute() {
        let mut mix = VolumeMix {
            user_gain: 0.8,
            match_pc: true,
            pc_level: Some(0.2),
            pc_muted: true,
        };

        mix.update_pc_state(Some((0.5, false)));

        assert_eq!(mix.pc_level, Some(0.5));
        assert!(!mix.pc_muted);
        assert!(close(mix.effective(), 0.8)); // 0.8 * capped 1.0
    }

    #[test]
    fn matching_off_ignores_pc_level_and_mute() {
        let mix = VolumeMix {
            user_gain: 2.0,
            match_pc: false,
            pc_level: Some(0.25),
            pc_muted: true,
        };
        assert_eq!(mix.effective(), 2.0);
    }

    #[test]
    fn matching_at_reference_pc_level_keeps_user_gain() {
        let mix = VolumeMix {
            user_gain: 2.0,
            match_pc: true,
            pc_level: Some(REFERENCE_PC_LEVEL),
            pc_muted: false,
        };
        assert!(close(mix.effective(), 2.0));
    }

    #[test]
    fn matching_scales_down_linearly_and_never_boosts_above_the_reference() {
        let half = VolumeMix {
            user_gain: 2.0,
            match_pc: true,
            pc_level: Some(REFERENCE_PC_LEVEL * 0.5),
            pc_muted: false,
        };
        let double = VolumeMix {
            user_gain: 2.0,
            match_pc: true,
            pc_level: Some(REFERENCE_PC_LEVEL * 2.0),
            pc_muted: false,
        };
        assert!(close(half.effective(), 1.0));
        assert!(close(double.effective(), 2.0));
    }

    #[test]
    fn matching_multiplier_is_capped() {
        let mix = VolumeMix {
            user_gain: 1.0,
            match_pc: true,
            pc_level: Some(1.0),
            pc_muted: false,
        };
        assert!(close(mix.effective(), 1.0));
        assert!(close(mix.effective(), MAX_PC_MATCH_MULTIPLIER));
    }

    #[test]
    fn pc_mute_keeps_the_multiplicative_level_instead_of_silencing() {
        let mix = VolumeMix {
            user_gain: 4.0,
            match_pc: true,
            pc_level: Some(0.7),
            pc_muted: true,
        };
        assert!(close(mix.effective(), 4.0)); // 4.0 * capped 1.0
        assert_eq!(mix.pc_level, Some(0.7));
    }

    #[test]
    fn zero_pc_level_still_silences_while_mute_alone_does_not() {
        let zero = VolumeMix {
            user_gain: 0.8,
            match_pc: true,
            pc_level: Some(0.0),
            pc_muted: false,
        };
        let muted = VolumeMix {
            pc_level: Some(0.7),
            pc_muted: true,
            ..zero
        };
        assert_eq!(zero.effective(), 0.0);
        assert!(close(muted.effective(), 0.8));
        assert!(!zero.pc_muted);
        assert!(muted.pc_muted);
    }

    #[test]
    fn unknown_pc_level_keeps_user_gain() {
        let mix = VolumeMix {
            user_gain: 0.5,
            match_pc: true,
            pc_level: None,
            pc_muted: false,
        };
        assert_eq!(mix.effective(), 0.5);
    }

    #[test]
    fn non_finite_pc_level_is_treated_as_unknown_not_nan_gain() {
        for invalid in [f32::NAN, f32::INFINITY, f32::NEG_INFINITY] {
            let mut mix = VolumeMix {
                user_gain: 0.8,
                match_pc: true,
                pc_level: None,
                pc_muted: false,
            };

            mix.update_pc_state(Some((invalid, false)));

            assert_eq!(mix.pc_level, None);
            assert_eq!(mix.effective(), 0.8);
        }
    }

    #[test]
    fn non_finite_pc_level_with_a_mute_still_keeps_user_gain() {
        let mut mix = VolumeMix {
            user_gain: 0.8,
            match_pc: true,
            pc_level: None,
            pc_muted: false,
        };

        mix.update_pc_state(Some((f32::NAN, true)));

        assert_eq!(mix.pc_level, None);
        assert_eq!(mix.effective(), 0.8);
        assert!(mix.pc_muted);
    }

    #[test]
    fn pc_handshake_level_is_clamped_before_it_enters_the_mix() {
        let mut mix = VolumeMix {
            user_gain: 0.8,
            match_pc: true,
            pc_level: None,
            pc_muted: false,
        };

        mix.update_pc_state(Some((1.5, false)));
        assert_eq!(mix.pc_level, Some(1.0));
        assert!(close(mix.effective(), 0.8));

        mix.update_pc_state(Some((-0.5, false)));
        assert_eq!(mix.pc_level, Some(0.0));
        assert_eq!(mix.effective(), 0.0);
    }

    #[test]
    fn pc_level_is_clamped() {
        let high = VolumeMix {
            user_gain: 1.0,
            match_pc: true,
            pc_level: Some(1.5),
            pc_muted: false,
        };
        let low = VolumeMix {
            user_gain: 1.0,
            match_pc: true,
            pc_level: Some(-0.2),
            pc_muted: false,
        };
        assert_eq!(high.effective(), 1.0);
        assert_eq!(low.effective(), 0.0);
    }

    #[test]
    fn matching_off_restores_user_gain_when_pc_is_muted() {
        let mut mix = VolumeMix {
            user_gain: 1.0,
            match_pc: true,
            pc_level: Some(0.1),
            pc_muted: true,
        };
        assert!(close(mix.effective(), 0.1 / REFERENCE_PC_LEVEL));
        mix.match_pc = false;
        assert_eq!(mix.effective(), 1.0);
    }
}
