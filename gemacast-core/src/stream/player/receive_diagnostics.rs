use std::time::{Duration, Instant};

/// Keep a bounded history for duplicate detection without unbounded growth.
const SEQUENCE_HISTORY_WINDOW: usize = 512;
const SEQUENCE_HISTORY_SLOTS: usize = SEQUENCE_HISTORY_WINDOW + 1;
/// Maximum late-arrival window considered recoverable by the jitter buffer:
/// six 10 ms frames covers its widest 2.4 GHz reorder tolerance.
const SEQUENCE_REORDER_WINDOW: u64 = 6;

/// Application delivery timing; deliberately not labelled as wire latency.
///
/// Sequence counters describe valid audio frames received by this process.
/// Missing is provisional within the 60 ms transport observation window. The
/// jitter buffer applies a link-specific reorder wait (30 ms on clean links,
/// 60 ms on 2.4 GHz); its playhead skips and PLC/pitch concealment are logged
/// separately as the actual playback outcome.
pub(crate) struct ReceiveDiagnostics {
    window_start: Instant,
    last_datagram: Option<Instant>,
    datagrams: u64,
    bytes: u64,
    timeouts: u64,
    max_gap_us: u64,
    first_sequence: Option<u64>,
    highest_sequence: Option<u64>,
    seen_sequences: [Option<u64>; SEQUENCE_HISTORY_SLOTS],
    unique_sequences: u64,
    duplicate_sequences: u64,
    reordered_sequences: u64,
    too_late_sequences: u64,
    queue_drops: u64,
}

impl ReceiveDiagnostics {
    pub fn new(now: Instant) -> Self {
        Self {
            window_start: now,
            last_datagram: None,
            datagrams: 0,
            bytes: 0,
            timeouts: 0,
            max_gap_us: 0,
            first_sequence: None,
            highest_sequence: None,
            seen_sequences: [None; SEQUENCE_HISTORY_SLOTS],
            unique_sequences: 0,
            duplicate_sequences: 0,
            reordered_sequences: 0,
            too_late_sequences: 0,
            queue_drops: 0,
        }
    }

    pub fn received(&mut self, bytes: usize, now: Instant) {
        if let Some(last) = self.last_datagram {
            self.max_gap_us = self
                .max_gap_us
                .max(now.duration_since(last).as_micros() as u64);
        }
        self.last_datagram = Some(now);
        self.datagrams += 1;
        self.bytes += bytes as u64;
    }

    /// Track a decoded audio-frame sequence number. Returns whether this packet
    /// is new audio: a retransmitted copy, or anything older than the reorder
    /// window, is already represented in the jitter buffer and must not be
    /// played a second time. A gap remains provisional for at most 60 ms in this
    /// transport-level estimate; playback recovery is determined by the jitter
    /// buffer's link-specific wait and logged separately.
    pub fn sequence_received(&mut self, sequence: u64) -> bool {
        let slot = (sequence % SEQUENCE_HISTORY_SLOTS as u64) as usize;
        if self.seen_sequences[slot] == Some(sequence) {
            self.duplicate_sequences += 1;
            return false;
        }

        match self.highest_sequence {
            None => {
                self.first_sequence = Some(sequence);
                self.highest_sequence = Some(sequence);
                self.seen_sequences[slot] = Some(sequence);
                self.unique_sequences = 1;
            }
            Some(highest) if sequence > highest => {
                self.highest_sequence = Some(sequence);
                self.unique_sequences += 1;
                self.seen_sequences[slot] = Some(sequence);
            }
            Some(highest) => {
                if highest.saturating_sub(sequence) > SEQUENCE_REORDER_WINDOW {
                    self.too_late_sequences += 1;
                    return false;
                }

                self.seen_sequences[slot] = Some(sequence);
                self.unique_sequences += 1;
                self.reordered_sequences += 1;
                self.first_sequence = Some(
                    self.first_sequence
                        .map_or(sequence, |first| first.min(sequence)),
                );
            }
        }
        true
    }

    pub fn queue_dropped(&mut self) {
        self.queue_drops += 1;
    }

    /// The first observed sequence is the baseline; losses before it cannot be inferred.
    fn sequence_counts(&self) -> (u64, u64, u64, f64) {
        let expected = match (self.first_sequence, self.highest_sequence) {
            (Some(first), Some(highest)) => highest.saturating_sub(first).saturating_add(1),
            _ => 0,
        };
        let missing = expected.saturating_sub(self.unique_sequences);
        let loss_percent = if expected == 0 {
            0.0
        } else {
            missing as f64 * 100.0 / expected as f64
        };
        (expected, self.unique_sequences, missing, loss_percent)
    }

    pub fn timeout(&mut self) {
        self.timeouts += 1;
    }

    /// Session-cumulative packet loss, in percent, from sequence gaps.
    ///
    /// Cumulative on purpose: the Auto preset asks "how lossy has this link
    /// been", not "how lossy was the last second" — a burst that already
    /// resolved itself should not keep the window wide, and a link that has
    /// been clean for ten minutes should be allowed to narrow.
    pub fn loss_percent(&self) -> f32 {
        self.sequence_counts().3 as f32
    }

    pub fn report(&mut self, now: Instant, completed_pcm_frames: u64, expired_pcm_frames: u64) {
        if now.duration_since(self.window_start) < Duration::from_secs(1) {
            return;
        }
        let (
            observed_sequence_span,
            observed_sequence_unique,
            observed_sequence_missing,
            observed_sequence_loss_percent,
        ) = self.sequence_counts();
        tracing::info!(
            datagrams = self.datagrams,
            bytes = self.bytes,
            timeouts = self.timeouts,
            max_delivery_gap_us = self.max_gap_us,
            observed_sequence_span,
            observed_sequence_unique,
            observed_sequence_missing,
            observed_sequence_loss_percent,
            window_sequence_duplicates = self.duplicate_sequences,
            window_sequence_reordered = self.reordered_sequences,
            window_sequence_too_late = self.too_late_sequences,
            window_queue_drops = self.queue_drops,
            completed_pcm_frames,
            expired_pcm_frames,
            window_ms = now.duration_since(self.window_start).as_millis() as u64,
            "[AudioReceive] Window"
        );
        self.window_start = now;
        self.datagrams = 0;
        self.bytes = 0;
        self.timeouts = 0;
        self.max_gap_us = 0;
        self.duplicate_sequences = 0;
        self.reordered_sequences = 0;
        self.too_late_sequences = 0;
        self.queue_drops = 0;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn diagnostics() -> ReceiveDiagnostics {
        ReceiveDiagnostics::new(Instant::now())
    }

    #[test]
    fn a_late_reordered_packet_fills_a_provisional_sequence_gap() {
        let mut diagnostics = diagnostics();
        diagnostics.sequence_received(100);
        diagnostics.sequence_received(102);

        let (expected, unique, missing, loss_percent) = diagnostics.sequence_counts();
        assert_eq!((expected, unique, missing), (3, 2, 1));
        assert!((loss_percent - 100.0 / 3.0).abs() < f64::EPSILON);

        diagnostics.sequence_received(101);

        let (expected, unique, missing, loss_percent) = diagnostics.sequence_counts();
        assert_eq!((expected, unique, missing), (3, 3, 0));
        assert_eq!(loss_percent, 0.0);
        assert_eq!(diagnostics.reordered_sequences, 1);
    }

    #[test]
    fn duplicate_packets_do_not_inflate_unique_receive_counts() {
        let mut diagnostics = diagnostics();
        diagnostics.sequence_received(7);
        diagnostics.sequence_received(7);
        diagnostics.sequence_received(8);
        diagnostics.sequence_received(8);

        assert_eq!(diagnostics.sequence_counts().0, 2);
        assert_eq!(diagnostics.sequence_counts().1, 2);
        assert_eq!(diagnostics.sequence_counts().2, 0);
        assert_eq!(diagnostics.duplicate_sequences, 2);
    }

    #[test]
    fn duplicates_older_than_the_reorder_window_are_still_identified_in_history() {
        let mut diagnostics = diagnostics();
        diagnostics.sequence_received(1_000);
        diagnostics.sequence_received(1_008);
        diagnostics.sequence_received(1_000);

        assert_eq!(diagnostics.sequence_counts().1, 2);
        assert_eq!(diagnostics.sequence_counts().2, 7);
        assert_eq!(diagnostics.duplicate_sequences, 1);
        assert_eq!(diagnostics.too_late_sequences, 0);
    }

    #[test]
    fn a_packet_older_than_the_reorder_window_is_not_counted_as_recovered() {
        let mut diagnostics = diagnostics();
        diagnostics.sequence_received(1_000);
        diagnostics.sequence_received(1_000 + SEQUENCE_REORDER_WINDOW + 2);
        diagnostics.sequence_received(1_001);

        let (expected, unique, missing, _) = diagnostics.sequence_counts();
        assert_eq!(expected, SEQUENCE_REORDER_WINDOW + 3);
        assert_eq!(unique, 2);
        assert_eq!(missing, SEQUENCE_REORDER_WINDOW + 1);
        assert_eq!(diagnostics.too_late_sequences, 1);
    }

    #[test]
    fn a_reordered_packet_before_the_first_observed_sequence_moves_the_origin_back() {
        let mut diagnostics = diagnostics();
        diagnostics.sequence_received(42);
        diagnostics.sequence_received(41);

        assert_eq!(diagnostics.sequence_counts().0, 2);
        assert_eq!(diagnostics.sequence_counts().1, 2);
        assert_eq!(diagnostics.sequence_counts().2, 0);
    }

    #[test]
    fn local_queue_drops_are_counted_separately_from_network_sequence_gaps() {
        let mut diagnostics = diagnostics();
        diagnostics.sequence_received(10);
        diagnostics.sequence_received(11);
        diagnostics.queue_dropped();
        diagnostics.queue_dropped();

        assert_eq!(diagnostics.sequence_counts().2, 0);
        assert_eq!(diagnostics.queue_drops, 2);
    }
}

