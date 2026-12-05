//! Platform-neutral sample decoding, channel folding, and format validation.
//!
//! These are pure functions over `f32` and byte slices with no platform dependency.
//! They live here rather than beside the WASAPI adapter that first needed them for
//! one reason: `wasapi_common.rs` is `#![cfg(target_os = "windows")]`, so anything
//! inside it **cannot compile on three of the four CI backend legs** and therefore
//! could not be tested at all. Both functions below had zero test coverage while they
//! were in there, which is how the two downmix defects recorded on
//! [`downmix_to_stereo`] survived unnoticed.
//!
//! `wasapi_common` re-exports these, so Windows call sites are unchanged.
//!
//! The arithmetic here is a **verbatim move**. Nothing in this module changes what a
//! correctly-behaving device produces; the only new behaviour is the `channels == 0`
//! guard in [`downmix_to_stereo`], which replaces an integer division by zero.

use crate::audio::{OPUS_CHANNELS, OPUS_SAMPLE_RATE};
use crate::domain::error::{AudioError, GemaCastError};

/// Validate a negotiated capture format against the pipeline contract.
///
/// The contract is 48 kHz stereo (see [`crate::ports::capture`]). Call this **once at
/// adapter construction**, after format negotiation resolves — never per buffer.
///
/// A backend that can resample or downmix into the contract should do so and not call
/// this at all. The error exists for formats that cannot be adapted — a planar
/// layout, a sample type the decoder does not handle — and for catching a degenerate
/// descriptor such as zero channels before it reaches arithmetic that divides by it.
///
/// # Errors
///
/// [`AudioError::UnsupportedCaptureFormat`] if the rate is not 48 kHz or the channel
/// count is not 2.
pub fn validate_capture_format(rate: u32, channels: usize) -> Result<(), GemaCastError> {
    if rate == OPUS_SAMPLE_RATE && channels == OPUS_CHANNELS as usize {
        Ok(())
    } else {
        Err(AudioError::UnsupportedCaptureFormat { rate, channels }.into())
    }
}

/// Windows speaker-position bits from WAVEFORMATEXTENSIBLE.dwChannelMask.
const SPEAKER_FRONT_LEFT: u32 = 0x0000_0001;
const SPEAKER_FRONT_RIGHT: u32 = 0x0000_0002;
const SPEAKER_FRONT_CENTER: u32 = 0x0000_0004;
const SPEAKER_LOW_FREQUENCY: u32 = 0x0000_0008;
const SPEAKER_BACK_LEFT: u32 = 0x0000_0010;
const SPEAKER_BACK_RIGHT: u32 = 0x0000_0020;
const SPEAKER_FRONT_LEFT_OF_CENTER: u32 = 0x0000_0040;
const SPEAKER_FRONT_RIGHT_OF_CENTER: u32 = 0x0000_0080;
const SPEAKER_BACK_CENTER: u32 = 0x0000_0100;
const SPEAKER_SIDE_LEFT: u32 = 0x0000_0200;
const SPEAKER_SIDE_RIGHT: u32 = 0x0000_0400;
const SPEAKER_TOP_CENTER: u32 = 0x0000_0800;
const SPEAKER_TOP_FRONT_LEFT: u32 = 0x0000_1000;
const SPEAKER_TOP_FRONT_CENTER: u32 = 0x0000_2000;
const SPEAKER_TOP_FRONT_RIGHT: u32 = 0x0000_4000;
const SPEAKER_TOP_BACK_LEFT: u32 = 0x0000_8000;
const SPEAKER_TOP_BACK_CENTER: u32 = 0x0001_0000;
const SPEAKER_TOP_BACK_RIGHT: u32 = 0x0002_0000;

/// Common legacy WAVEFORMATEX layouts when a speaker mask is not supplied.
fn fallback_channel_mask(channels: usize) -> Option<u32> {
    match channels {
        1 => Some(SPEAKER_FRONT_CENTER),
        2 => Some(SPEAKER_FRONT_LEFT | SPEAKER_FRONT_RIGHT),
        3 => Some(SPEAKER_FRONT_LEFT | SPEAKER_FRONT_RIGHT | SPEAKER_FRONT_CENTER),
        // Quad, FL/FR/BL/BR. Do not assume channel three is LFE.
        4 => {
            Some(SPEAKER_FRONT_LEFT | SPEAKER_FRONT_RIGHT | SPEAKER_BACK_LEFT | SPEAKER_BACK_RIGHT)
        }
        5 => Some(
            SPEAKER_FRONT_LEFT
                | SPEAKER_FRONT_RIGHT
                | SPEAKER_FRONT_CENTER
                | SPEAKER_BACK_LEFT
                | SPEAKER_BACK_RIGHT,
        ),
        6 => Some(
            SPEAKER_FRONT_LEFT
                | SPEAKER_FRONT_RIGHT
                | SPEAKER_FRONT_CENTER
                | SPEAKER_LOW_FREQUENCY
                | SPEAKER_BACK_LEFT
                | SPEAKER_BACK_RIGHT,
        ),
        7 => Some(
            SPEAKER_FRONT_LEFT
                | SPEAKER_FRONT_RIGHT
                | SPEAKER_FRONT_CENTER
                | SPEAKER_LOW_FREQUENCY
                | SPEAKER_BACK_CENTER
                | SPEAKER_SIDE_LEFT
                | SPEAKER_SIDE_RIGHT,
        ),
        8 => Some(0x0000_063F), // 7.1: FL/FR/FC/LFE/BL/BR/SL/SR.
        _ => None,
    }
}

/// Fold interleaved audio into stereo using ordered speaker positions from a channel mask.
/// A supplied mask is used only when its set-bit count matches the frame channel count.
/// Unknown speaker positions are retained as quiet, centred contributions.
pub fn downmix_to_stereo_with_mask(
    input: &[f32],
    channels: usize,
    channel_mask: Option<u32>,
    output: &mut Vec<f32>,
) {
    output.clear();
    if channels == 0 {
        return;
    }

    let frames = input.len() / channels;
    if channels == 1 {
        output.reserve(frames * 2);
        for &sample in input.iter().take(frames) {
            output.push(sample);
            output.push(sample);
        }
        return;
    }

    let valid_mask = channel_mask
        .filter(|mask| *mask != 0 && mask.count_ones() as usize == channels)
        .or_else(|| fallback_channel_mask(channels));

    output.reserve(frames * 2);
    for frame in input.chunks_exact(channels) {
        let mut left = 0.0f32;
        let mut right = 0.0f32;

        if let Some(mask) = valid_mask {
            let mut channel_index = 0usize;
            for bit_index in 0..32 {
                let bit = 1u32 << bit_index;
                if mask & bit == 0 {
                    continue;
                }
                let sample = frame[channel_index];
                channel_index += 1;
                let (left_gain, right_gain) = speaker_gains(bit);
                left += sample * left_gain;
                right += sample * right_gain;
            }
        } else {
            // Non-standard layouts without a usable mask: preserve all samples.
            for (index, &sample) in frame.iter().enumerate() {
                match index {
                    0 => left += sample,
                    1 => right += sample,
                    _ if index % 2 == 0 => left += sample * 0.5,
                    _ => right += sample * 0.5,
                }
            }
        }

        // Preserve isolated-channel gain. Attenuate only when the actual mix exceeds
        // full scale; a fixed divisor needlessly reduces front-only 5.1 by about 8.7 dB.
        let peak = left.abs().max(right.abs());
        if peak > 1.0 {
            let gain = 1.0 / peak;
            left *= gain;
            right *= gain;
        }
        output.push(left);
        output.push(right);
    }
}

fn speaker_gains(bit: u32) -> (f32, f32) {
    const SURROUND_GAIN: f32 = 0.707;
    const HEIGHT_GAIN: f32 = 0.5;
    match bit {
        SPEAKER_FRONT_LEFT => (1.0, 0.0),
        SPEAKER_FRONT_RIGHT => (0.0, 1.0),
        SPEAKER_FRONT_CENTER => (SURROUND_GAIN, SURROUND_GAIN),
        SPEAKER_LOW_FREQUENCY => (0.3, 0.3),
        SPEAKER_BACK_LEFT
        | SPEAKER_SIDE_LEFT
        | SPEAKER_FRONT_LEFT_OF_CENTER
        | SPEAKER_TOP_FRONT_LEFT
        | SPEAKER_TOP_BACK_LEFT => (SURROUND_GAIN, 0.0),
        SPEAKER_BACK_RIGHT
        | SPEAKER_SIDE_RIGHT
        | SPEAKER_FRONT_RIGHT_OF_CENTER
        | SPEAKER_TOP_FRONT_RIGHT
        | SPEAKER_TOP_BACK_RIGHT => (0.0, SURROUND_GAIN),
        SPEAKER_BACK_CENTER
        | SPEAKER_TOP_CENTER
        | SPEAKER_TOP_FRONT_CENTER
        | SPEAKER_TOP_BACK_CENTER => (HEIGHT_GAIN, HEIGHT_GAIN),
        _ => (HEIGHT_GAIN, HEIGHT_GAIN),
    }
}

/// Backwards-compatible helper for callers without a speaker mask.
pub fn downmix_to_stereo(input: &[f32], channels: usize, output: &mut Vec<f32>) {
    downmix_to_stereo_with_mask(input, channels, None, output);
}

/// Convert one packed little-endian PCM sample to `f32`, nominally −1.0..=1.0.
///
/// `bytes` must be at least `bytes_per_sample` long; extra bytes are ignored. Returns
/// `None` for a width this does not handle, so a caller can report an unrecognised
/// format rather than emitting silence indistinguishable from real silence.
///
/// This is the reference definition of the pipeline's sample arithmetic, extracted so
/// it can be tested on every CI leg. The 24-bit case places the sample in the **high**
/// three bytes of an `i32` and scales by the full 32-bit range, which keeps one scale
/// factor across all widths — a value at half of full scale decodes to the same `f32`
/// whether it arrived as 16-, 24-, or 32-bit.
///
/// Endianness is little-endian throughout. Every target this ships on is
/// little-endian, matching the supported Windows/WASAPI capture path.
pub fn pcm_sample_to_f32(bytes: &[u8], bytes_per_sample: usize, is_float: bool) -> Option<f32> {
    /// Scale for a signed sample occupying the full width of an `i32`.
    const I32_SCALE: f32 = 2_147_483_648.0;

    if bytes.len() < bytes_per_sample {
        return None;
    }

    match (is_float, bytes_per_sample) {
        (true, 4) => Some(f32::from_le_bytes([bytes[0], bytes[1], bytes[2], bytes[3]])),
        (false, 2) => Some(i16::from_le_bytes([bytes[0], bytes[1]]) as f32 / 32768.0),
        // 24-bit packed: shifted into the high three bytes so the divisor matches the
        // 32-bit case rather than needing one of its own.
        (false, 3) => {
            let val = i32::from_le_bytes([0, bytes[0], bytes[1], bytes[2]]);
            Some(val as f32 / I32_SCALE)
        }
        (false, 4) => {
            let val = i32::from_le_bytes([bytes[0], bytes[1], bytes[2], bytes[3]]);
            Some(val as f32 / I32_SCALE)
        }
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    mod format_validation {
        use super::*;

        #[test]
        fn should_accept_the_pipeline_contract() {
            assert!(validate_capture_format(OPUS_SAMPLE_RATE, 2).is_ok());
        }

        #[test]
        fn should_reject_a_non_48k_rate() {
            assert!(validate_capture_format(44_100, 2).is_err());
        }

        #[test]
        fn should_reject_a_non_stereo_channel_count() {
            assert!(validate_capture_format(OPUS_SAMPLE_RATE, 6).is_err());
            assert!(validate_capture_format(OPUS_SAMPLE_RATE, 1).is_err());
        }

        // Zero channels is the descriptor that reaches an integer division downstream,
        // so it must be rejected rather than treated as "some channel count".
        #[test]
        fn should_reject_zero_channels() {
            assert!(validate_capture_format(OPUS_SAMPLE_RATE, 0).is_err());
        }

        #[test]
        fn should_name_the_offending_values_in_the_error() {
            let err = validate_capture_format(44_100, 6).unwrap_err().to_string();
            assert!(
                err.contains("44100") && err.contains('6'),
                "error should carry the rejected format, got: {err}"
            );
        }
    }

    mod downmix {
        use super::*;

        #[test]
        fn should_duplicate_mono_into_both_channels() {
            let mut out = Vec::new();
            downmix_to_stereo(&[0.5, -0.25], 1, &mut out);
            assert_eq!(out, vec![0.5, 0.5, -0.25, -0.25]);
        }

        #[test]
        fn should_pass_stereo_through_at_unity_gain() {
            let mut out = Vec::new();
            let input = [0.1, -0.2, 0.3, -0.4];
            downmix_to_stereo(&input, 2, &mut out);
            assert_eq!(out, input.to_vec());
        }

        // The crash this module's move fixes: the old first statement was
        // `input.len() / channels`, which panics on integer division by zero. A zero
        // channel count is reachable because `parse_mix_format` does not reject it.
        #[test]
        fn should_not_panic_on_zero_channels() {
            let mut out = Vec::new();
            downmix_to_stereo(&[0.1, 0.2], 0, &mut out);
            assert!(out.is_empty());
        }

        #[test]
        fn should_clear_previous_contents_before_writing() {
            let mut out = vec![9.0; 16];
            downmix_to_stereo(&[0.5, 0.5], 2, &mut out);
            assert_eq!(out, vec![0.5, 0.5]);
        }

        #[test]
        fn should_discard_a_trailing_partial_frame() {
            let mut out = Vec::new();
            // Seven samples of a 6-channel stream: one whole frame plus a stray.
            downmix_to_stereo(&[0.5, 0.5, 0.0, 0.0, 0.0, 0.0, 0.9], 6, &mut out);
            assert_eq!(out.len(), 2, "one complete frame in, one stereo pair out");
        }

        #[test]
        fn should_emit_nothing_for_an_empty_input() {
            let mut out = vec![1.0; 4];
            downmix_to_stereo(&[], 6, &mut out);
            assert!(out.is_empty());
        }

        #[test]
        fn should_split_the_centre_channel_evenly_between_both_sides() {
            let mut out = Vec::new();
            downmix_to_stereo(&[0.0, 0.0, 1.0, 0.0, 0.0, 0.0], 6, &mut out);
            assert_eq!(
                out[0], out[1],
                "centre must arrive equally in both channels"
            );
            assert!(out[0] > 0.0, "centre must arrive at all, got {}", out[0]);
        }

        #[test]
        fn should_mix_the_lfe_channel_into_both_sides() {
            let mut out = Vec::new();
            downmix_to_stereo_with_mask(
                &[0.0, 0.0, 0.0, 1.0],
                4,
                Some(0x0000_000F), // FL, FR, FC, LFE.
                &mut out,
            );
            assert_eq!(out[0], out[1], "LFE is non-directional");
            assert!(out[0] > 0.0);
        }

        #[test]
        fn should_keep_the_rear_pair_on_its_own_side() {
            let mut out = Vec::new();
            // 5.1 with content only in rear-left (index 4).
            downmix_to_stereo(&[0.0, 0.0, 0.0, 0.0, 1.0, 0.0], 6, &mut out);
            assert!(out[0] > 0.0, "rear-left should reach the left output");
            assert_eq!(out[1], 0.0, "rear-left must not leak into the right output");
        }

        #[test]
        fn should_preserve_front_left_unity_gain_in_a_silent_51_mix() {
            let mut out = Vec::new();
            downmix_to_stereo_with_mask(
                &[1.0, 0.0, 0.0, 0.0, 0.0, 0.0],
                6,
                Some(0x0000_003F), // FL, FR, FC, LFE, BL, BR.
                &mut out,
            );
            assert_eq!(out, vec![1.0, 0.0]);
        }

        #[test]
        fn should_limit_correlated_multichannel_peaks_without_fixed_attenuation() {
            let mut out = Vec::new();
            downmix_to_stereo_with_mask(&[1.0; 6], 6, Some(0x0000_003F), &mut out);
            assert!(out.iter().all(|sample| sample.abs() <= 1.0));
            assert!(out[0] > 0.99 && out[1] > 0.99);
        }

        #[test]
        fn should_route_quad_back_left_to_left_only_using_speaker_mask() {
            let mut out = Vec::new();
            downmix_to_stereo_with_mask(
                &[0.0, 0.0, 1.0, 0.0],
                4,
                Some(0x0000_0033), // FL, FR, BL, BR.
                &mut out,
            );
            assert!(out[0] > 0.7);
            assert_eq!(out[1], 0.0);
        }

        #[test]
        fn should_fallback_to_quad_speaker_order_when_mask_is_missing() {
            let mut out = Vec::new();
            downmix_to_stereo(&[0.0, 0.0, 1.0, 0.0], 4, &mut out);
            assert!(out[0] > 0.7);
            assert_eq!(out[1], 0.0);
        }

        #[test]
        fn should_handle_every_channel_count_from_one_to_eight_without_panicking() {
            for channels in 1..=8usize {
                let input = vec![0.25f32; channels * 3];
                let mut out = Vec::new();
                downmix_to_stereo(&input, channels, &mut out);
                assert_eq!(
                    out.len(),
                    6,
                    "{channels} channels x 3 frames should yield 3 stereo pairs"
                );
                assert!(
                    out.iter().all(|s| s.is_finite()),
                    "{channels} channels produced a non-finite sample: {out:?}"
                );
            }
        }
    }

    mod sample_decode {
        use super::*;

        #[test]
        fn should_round_trip_f32_samples_bit_exactly() {
            let bytes = 0.375f32.to_le_bytes();
            assert_eq!(pcm_sample_to_f32(&bytes, 4, true), Some(0.375));
        }

        #[test]
        fn should_scale_i16_full_scale_to_unity() {
            assert_eq!(
                pcm_sample_to_f32(&i16::MIN.to_le_bytes(), 2, false),
                Some(-1.0)
            );
            let max = pcm_sample_to_f32(&i16::MAX.to_le_bytes(), 2, false).unwrap();
            assert!((max - 1.0).abs() < 0.0001, "got {max}");
        }

        #[test]
        fn should_scale_i32_full_scale_to_unity() {
            assert_eq!(
                pcm_sample_to_f32(&i32::MIN.to_le_bytes(), 4, false),
                Some(-1.0)
            );
        }

        // 24-bit sits in the high three bytes, so full-scale negative is 0x800000
        // stored little-endian, and it must scale to -1.0 like every other width.
        #[test]
        fn should_scale_24_bit_on_the_same_scale_as_other_widths() {
            assert_eq!(pcm_sample_to_f32(&[0x00, 0x00, 0x80], 3, false), Some(-1.0));
            assert_eq!(pcm_sample_to_f32(&[0x00, 0x00, 0x00], 3, false), Some(0.0));
        }

        #[test]
        fn should_agree_across_widths_for_the_same_nominal_level() {
            let half_16 = pcm_sample_to_f32(&(i16::MAX / 2).to_le_bytes(), 2, false).unwrap();
            let half_24 = pcm_sample_to_f32(&[0x00, 0x00, 0x40], 3, false).unwrap();
            let half_32 = pcm_sample_to_f32(&(i32::MAX / 2).to_le_bytes(), 4, false).unwrap();
            assert!(
                (half_16 - half_24).abs() < 0.001 && (half_24 - half_32).abs() < 0.001,
                "16-bit {half_16}, 24-bit {half_24}, 32-bit {half_32} should agree"
            );
        }

        // The caller must be able to tell "unhandled width" from "silence", which the
        // old code could not do — it emitted zeros for both.
        #[test]
        fn should_report_an_unhandled_width_rather_than_returning_silence() {
            assert_eq!(pcm_sample_to_f32(&[0; 8], 8, true), None);
            assert_eq!(pcm_sample_to_f32(&[0; 4], 1, false), None);
            // f32 is the only float width; a 2-byte float is not a format we decode.
            assert_eq!(pcm_sample_to_f32(&[0; 4], 2, true), None);
        }

        #[test]
        fn should_reject_a_slice_shorter_than_the_sample_width() {
            assert_eq!(pcm_sample_to_f32(&[0x01, 0x02], 4, false), None);
            assert_eq!(pcm_sample_to_f32(&[], 2, false), None);
        }

        #[test]
        fn should_ignore_bytes_past_the_sample_width() {
            let padded = [0x00, 0x00, 0x80, 0xFF, 0xFF];
            assert_eq!(pcm_sample_to_f32(&padded, 3, false), Some(-1.0));
        }
    }
}
