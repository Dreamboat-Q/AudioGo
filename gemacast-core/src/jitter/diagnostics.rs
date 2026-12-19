//! Process-wide playback-continuity counters.
//!
//! The jitter manager already counts, per log window, every frame it threw away
//! and every frame it replayed to fill a hole. Those counters are taken by
//! `LogWindow::rotate` and then printed and dropped, which means the only way to
//! answer "did this 30-minute session glitch?" was to read the log and add up
//! windows by hand.
//!
//! These are the running totals of exactly two things a listener can hear:
//!
//! * **dropped frames** — audio the manager had but never played: packets that
//!   arrived behind the playhead, frames the playhead jumped over, and frames a
//!   flush discarded. Each one is a hole the concealment has to cover, i.e. the
//!   mechanical cause of a dropped syllable.
//! * **replayed frames** — audio emitted twice on purpose by the time-scaler to
//!   refill the buffer. This is the mechanical cause of a repeated syllable.
//!
//! They are process-wide statics rather than fields threaded through the
//! manager's constructor because the manager is built at seven call sites and
//! moved into an audio callback; a static keeps every one of those signatures
//! unchanged. One process runs one playback stream, so there is nothing to
//! cross-contaminate. Call [`reset`] when a stream is (re)built so the numbers
//! describe the current session and not the app's lifetime.
//!
//! Cheap enough for the audio callback: two relaxed adds per log window.

use std::sync::atomic::{AtomicU32, Ordering};

static DROPPED_FRAMES: AtomicU32 = AtomicU32::new(0);
static REPLAYED_FRAMES: AtomicU32 = AtomicU32::new(0);

/// Frames of audio that were dropped rather than played, since the last reset.
pub fn dropped_frames() -> u32 {
    DROPPED_FRAMES.load(Ordering::Relaxed)
}

/// Frames of audio that were played twice to refill the buffer, since the last reset.
pub fn replayed_frames() -> u32 {
    REPLAYED_FRAMES.load(Ordering::Relaxed)
}

pub fn add_dropped_frames(frames: u32) {
    if frames > 0 {
        DROPPED_FRAMES.fetch_add(frames, Ordering::Relaxed);
    }
}

pub fn add_replayed_frames(frames: u32) {
    if frames > 0 {
        REPLAYED_FRAMES.fetch_add(frames, Ordering::Relaxed);
    }
}

/// Start a new session's tally. Called when a playback stream is built.
pub fn reset() {
    DROPPED_FRAMES.store(0, Ordering::Relaxed);
    REPLAYED_FRAMES.store(0, Ordering::Relaxed);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn counters_accumulate_and_reset() {
        reset();
        add_dropped_frames(0);
        add_dropped_frames(3);
        add_dropped_frames(2);
        add_replayed_frames(7);
        assert_eq!(dropped_frames(), 5);
        assert_eq!(replayed_frames(), 7);
        reset();
        assert_eq!(dropped_frames(), 0);
        assert_eq!(replayed_frames(), 0);
    }
}
