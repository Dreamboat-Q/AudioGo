//! One telemetry sample published by the playback path.
//!
//! Replaces the anonymous `(f32, f32, f32)` tuple that used to carry
//! `(buffer_delay_ms, rms, jitter_ms)`. Three unnamed floats stopped being
//! self-describing the moment a fourth and fifth number were added, and the
//! receive loop, the Tauri playback bridge and the notifier all had to agree on
//! their order.

/// A single playback telemetry reading.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct PlaybackTelemetry {
    /// How long the frame that just started playing had waited in the buffer.
    pub buffer_delay_ms: f32,
    /// Rough level of the packet that carried it, 0.0..=1.0.
    pub rms: f32,
    /// Rolling network arrival-jitter estimate, milliseconds.
    pub jitter_ms: f32,
    /// Effective jitter-buffer target in milliseconds (10 ms frame grid).
    /// Pre-scaled to whole ms by the manager; 0 before the first target tick.
    pub target_ms: f32,
    /// Session-cumulative packet loss from sequence gaps, percent.
    pub loss_pct: f32,
    /// Frames of audio dropped (never played) in this session so far.
    pub dropped_frames: u32,
    /// Frames of audio played twice to refill the buffer in this session so far.
    pub replayed_frames: u32,
}
