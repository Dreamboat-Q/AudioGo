use std::time::Duration;
use tokio::time::Instant;

pub(crate) struct PacketPacer {
    pub deadline: Instant,
}

impl PacketPacer {
    pub fn new(now: Instant) -> Self {
        Self { deadline: now }
    }

    pub fn sent(&mut self, now: Instant, period: Duration) {
        // Keep the media clock through timer rounding. After a stall, cap catch-up
        // at twice the nominal rate instead of dispatching all missed ticks at once.
        self.deadline = (self.deadline + period).max(now + period / 2);
    }

    /// Drop the wait for the current slot because the frame in hand is already
    /// late (see `BACKLOG_EVIDENCE` in the sender loop).
    ///
    /// `sent` alone can only recover half a period per packet, so once the
    /// deadline chain falls a whole frame behind the capture clock the surplus
    /// stays in the channel forever — observed in the field as
    /// `max_queue_depth` sitting at 3–4 and `max_frame_age_us` at 30–40 ms for
    /// minutes, which is that many milliseconds of pure added latency. Letting
    /// a late frame go immediately re-anchors the cadence to the capture clock:
    /// the next `sent` then lands the deadline at `now + period / 2` or later,
    /// never behind it.
    pub fn expedite(&mut self, now: Instant) {
        if self.deadline > now {
            self.deadline = now;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn timer_rounding_should_not_reduce_the_audio_sample_rate() {
        let start = Instant::now();
        let mut pacer = PacketPacer::new(start);
        let period = Duration::from_millis(10);
        for tick in 0..100 {
            let actual = start + period * tick + Duration::from_micros(900);
            pacer.sent(actual, period);
        }
        assert_eq!(pacer.deadline, start + Duration::from_secs(1));
    }

    #[test]
    fn a_stalled_sender_should_not_replay_missed_deadlines_in_a_burst() {
        let start = Instant::now();
        let mut pacer = PacketPacer::new(start);
        let period = Duration::from_millis(10);
        let resumed = start + Duration::from_millis(100);
        pacer.sent(resumed, period);
        assert_eq!(pacer.deadline, resumed + period / 2);
        for _ in 0..10 {
            let actual = pacer.deadline;
            pacer.sent(actual, period);
            assert_eq!(pacer.deadline, actual + period);
        }
    }

    #[test]
    fn a_late_frame_should_pull_the_deadline_forward_to_now() {
        let start = Instant::now();
        let mut pacer = PacketPacer::new(start);
        let period = Duration::from_millis(10);
        pacer.sent(start, period);
        let slot = pacer.deadline;
        assert_eq!(slot, start + period);
        // A late frame in hand is sent at once: the wait for the slot is
        // dropped, and the chain restarts from that send.
        let now = slot - Duration::from_millis(3);
        pacer.expedite(now);
        assert_eq!(pacer.deadline, now);
        pacer.sent(now, period);
        assert_eq!(pacer.deadline, now + period);
        // A slot already in the past is left alone (the wait is a no-op) and
        // the usual catch-up cap applies after the send.
        let slot2 = pacer.deadline;
        let late = slot2 + Duration::from_millis(12);
        pacer.expedite(late);
        assert_eq!(pacer.deadline, slot2);
        pacer.sent(late, period);
        assert_eq!(pacer.deadline, late + period / 2);
    }
}
