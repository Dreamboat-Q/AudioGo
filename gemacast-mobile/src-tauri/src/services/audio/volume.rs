use crate::traits::SessionManager;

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

    pub fn effective(&self) -> f32 {
        if !self.match_pc {
            return self.user_gain;
        }
        if self.pc_muted {
            return 0.0;
        }
        match self.pc_level {
            Some(level) => self.user_gain * level.clamp(0.0, 1.0),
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
        assert_eq!(mix.effective(), 0.4);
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
    fn matching_scales_user_gain_by_pc_level() {
        let mix = VolumeMix {
            user_gain: 2.0,
            match_pc: true,
            pc_level: Some(0.25),
            pc_muted: false,
        };
        assert_eq!(mix.effective(), 0.5);
    }

    #[test]
    fn mute_silences_without_erasing_pc_level() {
        let mix = VolumeMix {
            user_gain: 4.0,
            match_pc: true,
            pc_level: Some(0.7),
            pc_muted: true,
        };
        assert_eq!(mix.effective(), 0.0);
        assert_eq!(mix.pc_level, Some(0.7));
    }

    #[test]
    fn zero_level_and_system_mute_are_distinct() {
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
        assert_eq!(muted.effective(), 0.0);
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
    fn non_finite_pc_level_still_preserves_a_real_pc_mute() {
        let mut mix = VolumeMix {
            user_gain: 0.8,
            match_pc: true,
            pc_level: None,
            pc_muted: false,
        };

        mix.update_pc_state(Some((f32::NAN, true)));

        assert_eq!(mix.pc_level, None);
        assert_eq!(mix.effective(), 0.0);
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
        assert_eq!(mix.effective(), 0.8);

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
        assert_eq!(mix.effective(), 0.0);
        mix.match_pc = false;
        assert_eq!(mix.effective(), 1.0);
    }
}
