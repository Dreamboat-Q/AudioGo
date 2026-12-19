//! Predictive codec-pressure policy used by the Wi-Fi UDP sender.
//!
//! The EWMA CPU predictor and three-tier pressure policy are adapted from
//! MengBad/lan-audio (MIT); see THIRD_PARTY_NOTICES.md. Recovery hysteresis is
//! intentionally stricter than the upstream implementation: time spent under
//! continuing pressure never counts toward a later promotion.

use std::time::Duration;

use crate::domain::types::AudioBitrate;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) enum DegradationTier {
    Green,
    Yellow,
    Red,
}

impl DegradationTier {
    pub(crate) fn label(self) -> &'static str {
        match self {
            Self::Green => "green",
            Self::Yellow => "yellow",
            Self::Red => "red",
        }
    }

    fn index(self) -> u8 {
        match self {
            Self::Green => 0,
            Self::Yellow => 1,
            Self::Red => 2,
        }
    }

    fn promote_one_step(self) -> Self {
        match self {
            Self::Red => Self::Yellow,
            Self::Yellow | Self::Green => Self::Green,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) struct AdaptiveEncoderProfile {
    pub(crate) bitrate: AudioBitrate,
    pub(crate) complexity: i32,
}

impl AdaptiveEncoderProfile {
    #[allow(dead_code)] // exercised by the profile tests; the live path uses the floored form
    pub(crate) fn for_tier(tier: DegradationTier, requested: AudioBitrate) -> Self {
        Self::for_tier_with_floor(tier, requested, None)
    }

    /// Same as [`Self::for_tier`], but the degraded bitrate is never pulled
    /// below the user's quality floor.
    ///
    /// The floor is a *lower bound on the target bitrate*, not a request for
    /// more: it can only shrink the degradation a pressure tier applies, never
    /// push the encoder above `requested`. That ordering matters because the
    /// floor is set from the phone while `requested` is the ceiling the user
    /// picked in the same screen — a floor above the ceiling is user error and
    /// must resolve to the ceiling rather than to the floor.
    pub(crate) fn for_tier_with_floor(
        tier: DegradationTier,
        requested: AudioBitrate,
        floor: Option<i32>,
    ) -> Self {
        match requested {
            AudioBitrate::Uncompressed => Self {
                bitrate: AudioBitrate::Uncompressed,
                complexity: 0,
            },
            AudioBitrate::Opus(requested_bps) => {
                let (bitrate_cap, complexity) = match tier {
                    DegradationTier::Green => (i32::MAX, 5),
                    DegradationTier::Yellow => (96_000, 2),
                    DegradationTier::Red => (64_000, 1),
                };
                let degraded = requested_bps.min(bitrate_cap);
                let floored = match floor {
                    Some(floor_bps) if floor_bps > 0 => degraded.max(floor_bps.min(requested_bps)),
                    _ => degraded,
                };
                Self {
                    bitrate: AudioBitrate::Opus(floored),
                    complexity,
                }
            }
        }
    }
}

#[derive(Debug, Clone, Copy, Default)]
pub(crate) struct PressureSignals {
    pub(crate) current_cpu_percent: f64,
    pub(crate) dropped_frames_in_window: u32,
    pub(crate) encode_queue_depth: u32,
    pub(crate) encode_queue_capacity: u32,
}

impl PressureSignals {
    fn queue_fill_ratio(self) -> f64 {
        if self.encode_queue_capacity == 0 {
            return 0.0;
        }
        (f64::from(self.encode_queue_depth) / f64::from(self.encode_queue_capacity)).clamp(0.0, 1.0)
    }
}

#[derive(Debug, Clone, Copy)]
struct CpuPredictor {
    ewma: f64,
    trend: f64,
    last_sample: f64,
    forecast_horizon_seconds: f64,
    alpha_ewma: f64,
    alpha_trend: f64,
}

impl CpuPredictor {
    fn new(forecast_horizon_seconds: f64) -> Self {
        Self {
            ewma: 0.0,
            trend: 0.0,
            last_sample: 0.0,
            forecast_horizon_seconds,
            alpha_ewma: 0.3,
            alpha_trend: 0.3,
        }
    }

    fn observe(&mut self, current_cpu: f64) -> f64 {
        let current_cpu = if current_cpu.is_finite() {
            current_cpu.clamp(0.0, 100.0)
        } else {
            0.0
        };
        let delta = current_cpu - self.last_sample;
        self.trend = (1.0 - self.alpha_trend) * self.trend + self.alpha_trend * delta;
        self.ewma = (1.0 - self.alpha_ewma) * self.ewma + self.alpha_ewma * current_cpu;
        self.last_sample = current_cpu;
        self.forecast()
    }

    fn forecast(self) -> f64 {
        (self.ewma + self.trend * self.forecast_horizon_seconds).clamp(0.0, 100.0)
    }
}

#[derive(Debug, Clone, Copy)]
struct WatchdogConfig {
    yellow_cpu_threshold: f64,
    red_cpu_threshold: f64,
    red_drop_threshold: u32,
    yellow_queue_ratio: f64,
    red_queue_ratio: f64,
    upgrade_hold: Duration,
}

impl Default for WatchdogConfig {
    fn default() -> Self {
        Self {
            yellow_cpu_threshold: 60.0,
            red_cpu_threshold: 85.0,
            red_drop_threshold: 3,
            yellow_queue_ratio: 0.5,
            red_queue_ratio: 0.85,
            upgrade_hold: Duration::from_secs(3),
        }
    }
}

pub(crate) struct AdaptiveEncoderWatchdog {
    config: WatchdogConfig,
    predictor: CpuPredictor,
    tier: DegradationTier,
    healthy_streak: Duration,
}

impl AdaptiveEncoderWatchdog {
    pub(crate) fn new() -> Self {
        Self {
            config: WatchdogConfig::default(),
            predictor: CpuPredictor::new(3.0),
            tier: DegradationTier::Green,
            healthy_streak: Duration::ZERO,
        }
    }

    pub(crate) fn tier(&self) -> DegradationTier {
        self.tier
    }

    /// Demote immediately; promote one tier only after a continuous healthy hold.
    pub(crate) fn tick(
        &mut self,
        signals: PressureSignals,
        cadence: Duration,
    ) -> Option<(DegradationTier, DegradationTier)> {
        let predicted_cpu = self.predictor.observe(signals.current_cpu_percent);
        let queue_ratio = signals.queue_fill_ratio();
        let desired = self.desired_tier(predicted_cpu, queue_ratio, signals);
        let previous = self.tier;

        if desired.index() > previous.index() {
            self.tier = desired;
            self.healthy_streak = Duration::ZERO;
        } else if desired.index() < previous.index() {
            self.healthy_streak = self.healthy_streak.saturating_add(cadence);
            if self.healthy_streak >= self.config.upgrade_hold {
                self.tier = previous.promote_one_step();
                self.healthy_streak = Duration::ZERO;
            }
        } else {
            self.healthy_streak = Duration::ZERO;
        }

        (self.tier != previous).then_some((previous, self.tier))
    }

    fn desired_tier(
        &self,
        predicted_cpu: f64,
        queue_ratio: f64,
        signals: PressureSignals,
    ) -> DegradationTier {
        if predicted_cpu >= self.config.red_cpu_threshold
            || signals.dropped_frames_in_window >= self.config.red_drop_threshold
            || queue_ratio >= self.config.red_queue_ratio
        {
            DegradationTier::Red
        } else if predicted_cpu >= self.config.yellow_cpu_threshold
            || queue_ratio >= self.config.yellow_queue_ratio
        {
            DegradationTier::Yellow
        } else {
            DegradationTier::Green
        }
    }
}

impl Default for AdaptiveEncoderWatchdog {
    fn default() -> Self {
        Self::new()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn signals(cpu: f64) -> PressureSignals {
        PressureSignals {
            current_cpu_percent: cpu,
            dropped_frames_in_window: 0,
            encode_queue_depth: 0,
            encode_queue_capacity: 16,
        }
    }

    #[test]
    fn rising_cpu_forecast_runs_ahead_of_the_last_sample() {
        let mut predictor = CpuPredictor::new(3.0);
        for index in 0..10 {
            predictor.observe(40.0 + f64::from(index) * 2.0);
        }
        assert!(predictor.forecast() > predictor.last_sample);
    }

    #[test]
    fn queue_pressure_and_frame_drops_demote_immediately() {
        let mut watchdog = AdaptiveEncoderWatchdog::default();
        let mut yellow = signals(10.0);
        yellow.encode_queue_depth = 8;
        assert_eq!(
            watchdog.tick(yellow, Duration::from_secs(1)),
            Some((DegradationTier::Green, DegradationTier::Yellow))
        );
        let mut red = signals(10.0);
        red.dropped_frames_in_window = 3;
        assert_eq!(
            watchdog.tick(red, Duration::from_secs(1)),
            Some((DegradationTier::Yellow, DegradationTier::Red))
        );
    }

    #[test]
    fn red_queue_pressure_demotes_immediately_at_eighty_five_percent() {
        let mut watchdog = AdaptiveEncoderWatchdog::default();
        let mut pressured = signals(10.0);
        pressured.encode_queue_depth = 14;
        assert_eq!(
            watchdog.tick(pressured, Duration::from_secs(1)),
            Some((DegradationTier::Green, DegradationTier::Red))
        );
    }

    #[test]
    fn zero_capacity_queue_is_treated_as_no_queue_pressure() {
        let mut watchdog = AdaptiveEncoderWatchdog::default();
        let mut signals = signals(10.0);
        signals.encode_queue_capacity = 0;
        signals.encode_queue_depth = u32::MAX;
        assert_eq!(watchdog.tick(signals, Duration::from_secs(1)), None);
        assert_eq!(watchdog.tier(), DegradationTier::Green);
    }

    #[test]
    fn non_finite_cpu_samples_are_sanitized() {
        let mut predictor = CpuPredictor::new(3.0);
        assert_eq!(predictor.observe(f64::NAN), 0.0);
        assert_eq!(predictor.observe(f64::INFINITY), 0.0);
    }

    #[test]
    fn time_under_continuing_pressure_never_counts_toward_promotion() {
        let mut watchdog = AdaptiveEncoderWatchdog::default();
        let mut pressured = signals(10.0);
        pressured.dropped_frames_in_window = 3;
        watchdog.tick(pressured, Duration::from_secs(1));
        for _ in 0..5 {
            watchdog.tick(pressured, Duration::from_secs(1));
        }
        assert_eq!(watchdog.tier(), DegradationTier::Red);
        let healthy = signals(10.0);
        watchdog.tick(healthy, Duration::from_secs(1));
        watchdog.tick(healthy, Duration::from_secs(1));
        assert_eq!(watchdog.tier(), DegradationTier::Red);
        watchdog.tick(healthy, Duration::from_secs(1));
        assert_eq!(watchdog.tier(), DegradationTier::Yellow);
        for _ in 0..3 {
            watchdog.tick(healthy, Duration::from_secs(1));
        }
        assert_eq!(watchdog.tier(), DegradationTier::Green);
    }

    #[test]
    fn quality_floor_caps_the_degradation_but_never_exceeds_the_request() {
        // Red would cap at 64k; a 96k floor wins.
        assert_eq!(
            AdaptiveEncoderProfile::for_tier_with_floor(
                DegradationTier::Red,
                AudioBitrate::Opus(192_000),
                Some(96_000),
            )
            .bitrate,
            AudioBitrate::Opus(96_000)
        );
        // A floor above the request must resolve to the request, never upward.
        assert_eq!(
            AdaptiveEncoderProfile::for_tier_with_floor(
                DegradationTier::Red,
                AudioBitrate::Opus(48_000),
                Some(128_000),
            )
            .bitrate,
            AudioBitrate::Opus(48_000)
        );
        // Zero/None means "no floor": the tier cap applies untouched.
        assert_eq!(
            AdaptiveEncoderProfile::for_tier_with_floor(
                DegradationTier::Red,
                AudioBitrate::Opus(192_000),
                Some(0),
            )
            .bitrate,
            AudioBitrate::Opus(64_000)
        );
        assert_eq!(
            AdaptiveEncoderProfile::for_tier_with_floor(
                DegradationTier::Red,
                AudioBitrate::Opus(192_000),
                None,
            )
            .bitrate,
            AudioBitrate::Opus(64_000)
        );
        // A floor below the cap changes nothing.
        assert_eq!(
            AdaptiveEncoderProfile::for_tier_with_floor(
                DegradationTier::Yellow,
                AudioBitrate::Opus(192_000),
                Some(48_000),
            )
            .bitrate,
            AudioBitrate::Opus(96_000)
        );
    }

    #[test]
    fn adaptive_profiles_never_exceed_the_user_requested_bitrate() {
        let requested = AudioBitrate::Opus(192_000);
        assert_eq!(
            AdaptiveEncoderProfile::for_tier(DegradationTier::Green, requested),
            AdaptiveEncoderProfile {
                bitrate: AudioBitrate::Opus(192_000),
                complexity: 5,
            }
        );
        assert_eq!(
            AdaptiveEncoderProfile::for_tier(DegradationTier::Yellow, requested),
            AdaptiveEncoderProfile {
                bitrate: AudioBitrate::Opus(96_000),
                complexity: 2,
            }
        );
        assert_eq!(
            AdaptiveEncoderProfile::for_tier(DegradationTier::Red, requested),
            AdaptiveEncoderProfile {
                bitrate: AudioBitrate::Opus(64_000),
                complexity: 1,
            }
        );
        assert_eq!(
            AdaptiveEncoderProfile::for_tier(DegradationTier::Red, AudioBitrate::Opus(48_000)),
            AdaptiveEncoderProfile {
                bitrate: AudioBitrate::Opus(48_000),
                complexity: 1,
            }
        );
        assert_eq!(
            AdaptiveEncoderProfile::for_tier(DegradationTier::Red, AudioBitrate::Uncompressed),
            AdaptiveEncoderProfile {
                bitrate: AudioBitrate::Uncompressed,
                complexity: 0,
            }
        );
    }
}
