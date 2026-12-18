use std::sync::Arc;
use std::time::{Duration, Instant};

use gemacast_core::control::{ControlEventBus, types::WsEvent};
use gemacast_core::ports::output_volume::{OutputVolumeState, OutputVolumeStateReader};
use tokio::task::JoinSet;

use crate::adapters::device::WsConnectionMap;
use crate::traits::DeviceRegistry;

/// How often the PC endpoint volume is read.
///
/// This is a local WASAPI endpoint read (no network, microseconds), and it is
/// the dominant part of the delay the user feels between moving the PC slider
/// and hearing the phone follow: the change cannot be published until a poll
/// notices it, so the average added latency was half the old 250 ms interval —
/// ~125 ms on top of the WebSocket hop. At 100 ms that drops to ~50 ms, while
/// still costing only ten cheap reads a second.
const POLL_INTERVAL: Duration = Duration::from_millis(100);
const RESYNC_INTERVAL: Duration = Duration::from_secs(2);
const EPSILON: f32 = 0.004;

pub fn is_meaningful_change(
    previous: Option<OutputVolumeState>,
    current: OutputVolumeState,
) -> bool {
    match previous {
        None => true,
        Some(previous) => {
            (previous.level - current.level).abs() >= EPSILON || previous.muted != current.muted
        }
    }
}

pub async fn poll_once(
    reader: &dyn OutputVolumeStateReader,
    registry: &dyn DeviceRegistry,
    ws_connections: &WsConnectionMap,
    last_sent: &mut Option<OutputVolumeState>,
    last_sent_at: &mut Option<Instant>,
    now: Instant,
) -> Option<OutputVolumeState> {
    if registry.all_devices().is_empty() {
        *last_sent = None;
        *last_sent_at = None;
        return None;
    }

    let state = match reader.read_state() {
        Some(state) => state,
        None => {
            *last_sent = None;
            *last_sent_at = None;
            return None;
        }
    };
    let changed = is_meaningful_change(*last_sent, state);
    let resync_due = last_sent_at
        .map(|sent_at| now.duration_since(sent_at) >= RESYNC_INTERVAL)
        .unwrap_or(true);
    if !changed && !resync_due {
        return None;
    }

    let delivered = ControlEventBus::broadcast(
        ws_connections,
        WsEvent::VolumeChanged {
            level: state.level,
            muted: state.muted,
        },
    )
    .await;
    if delivered == 0 {
        return None;
    }

    *last_sent = Some(state);
    *last_sent_at = Some(now);
    Some(state)
}

pub fn spawn_volume_watcher<R: OutputVolumeStateReader>(
    set: &mut JoinSet<()>,
    reader: R,
    registry: Arc<dyn DeviceRegistry>,
    ws_connections: WsConnectionMap,
) {
    set.spawn(async move {
        let mut ticker = tokio::time::interval(POLL_INTERVAL);
        ticker.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Skip);
        let mut last_sent: Option<OutputVolumeState> = None;
        let mut last_sent_at: Option<Instant> = None;

        loop {
            ticker.tick().await;
            poll_once(
                &reader,
                registry.as_ref(),
                &ws_connections,
                &mut last_sent,
                &mut last_sent_at,
                Instant::now(),
            )
            .await;
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::testing::mocks::MockDeviceRegistry;
    use gemacast_core::domain::types::DeviceId;
    use std::sync::Mutex;

    struct StubReader {
        states: Mutex<Vec<Option<OutputVolumeState>>>,
    }

    impl StubReader {
        fn new(states: Vec<Option<OutputVolumeState>>) -> Self {
            Self {
                states: Mutex::new(states),
            }
        }

        fn fixed(state: Option<OutputVolumeState>) -> Self {
            Self::new(vec![state])
        }
    }

    impl OutputVolumeStateReader for StubReader {
        fn read_state(&self) -> Option<OutputVolumeState> {
            let mut states = self.states.lock().unwrap();
            if states.len() > 1 {
                states.remove(0)
            } else {
                states.first().copied().flatten()
            }
        }
    }

    fn state(level: f32, muted: bool) -> OutputVolumeState {
        OutputVolumeState { level, muted }
    }

    fn registry_with_one_device() -> MockDeviceRegistry {
        MockDeviceRegistry::with_device("phone_1", "192.168.1.20:23556")
    }

    fn empty_connections() -> WsConnectionMap {
        Arc::new(std::sync::Mutex::new(Default::default()))
    }

    fn active_connection() -> (WsConnectionMap, tokio::sync::mpsc::Receiver<WsEvent>) {
        let connections = empty_connections();
        let (sender, receiver) = tokio::sync::mpsc::channel(8);
        connections
            .lock()
            .unwrap()
            .insert(DeviceId("phone_1".to_string()), sender);
        (connections, receiver)
    }

    #[test]
    fn mute_toggle_publishes_even_when_level_is_unchanged() {
        assert!(is_meaningful_change(
            Some(state(0.6, false)),
            state(0.6, true)
        ));
        assert!(is_meaningful_change(
            Some(state(0.6, true)),
            state(0.6, false)
        ));
    }

    #[test]
    fn zero_level_is_distinct_from_system_mute() {
        assert!(is_meaningful_change(
            Some(state(0.0, false)),
            state(0.0, true)
        ));
    }

    #[tokio::test]
    async fn no_subscribers_clears_memo() {
        let reader = StubReader::fixed(Some(state(0.7, false)));
        let mut last = Some(state(0.4, false));
        let mut last_sent_at = Some(Instant::now());
        let now = Instant::now();
        assert_eq!(
            poll_once(
                &reader,
                &MockDeviceRegistry::new(),
                &empty_connections(),
                &mut last,
                &mut last_sent_at,
                now,
            )
            .await,
            None
        );
        assert_eq!(last, None);
        assert_eq!(last_sent_at, None);
    }

    #[tokio::test]
    async fn mute_only_changes_are_published() {
        let reader = StubReader::new(vec![Some(state(0.7, false)), Some(state(0.7, true))]);
        let registry = registry_with_one_device();
        let (connections, _receiver) = active_connection();
        let mut last = None;
        let mut last_sent_at = None;
        let now = Instant::now();
        assert_eq!(
            poll_once(
                &reader,
                &registry,
                &connections,
                &mut last,
                &mut last_sent_at,
                now
            )
            .await,
            Some(state(0.7, false))
        );
        assert_eq!(
            poll_once(
                &reader,
                &registry,
                &connections,
                &mut last,
                &mut last_sent_at,
                now + Duration::from_millis(250),
            )
            .await,
            Some(state(0.7, true))
        );
    }

    #[tokio::test]
    async fn unchanged_and_unreadable_states_are_suppressed() {
        let reader = StubReader::new(vec![Some(state(0.7, false)), Some(state(0.7, false)), None]);
        let registry = registry_with_one_device();
        let (connections, _receiver) = active_connection();
        let mut last = None;
        let mut last_sent_at = None;
        let now = Instant::now();
        assert_eq!(
            poll_once(
                &reader,
                &registry,
                &connections,
                &mut last,
                &mut last_sent_at,
                now
            )
            .await,
            Some(state(0.7, false))
        );
        assert_eq!(
            poll_once(
                &reader,
                &registry,
                &connections,
                &mut last,
                &mut last_sent_at,
                now + Duration::from_millis(250),
            )
            .await,
            None
        );
        assert_eq!(
            poll_once(
                &reader,
                &registry,
                &connections,
                &mut last,
                &mut last_sent_at,
                now + Duration::from_millis(500),
            )
            .await,
            None
        );
        assert_eq!(last, None);
        assert_eq!(last_sent_at, None);
    }

    #[tokio::test]
    async fn a_state_is_retried_when_no_websocket_was_ready_for_the_first_broadcast() {
        let reader = StubReader::fixed(Some(state(0.7, false)));
        let registry = registry_with_one_device();
        let connections = empty_connections();
        let mut last = None;
        let mut last_sent_at = None;
        let now = Instant::now();

        assert_eq!(
            poll_once(
                &reader,
                &registry,
                &connections,
                &mut last,
                &mut last_sent_at,
                now
            )
            .await,
            None
        );
        assert_eq!(last, None);
        assert_eq!(last_sent_at, None);

        let (sender, mut receiver) = tokio::sync::mpsc::channel(8);
        connections
            .lock()
            .unwrap()
            .insert(DeviceId("phone_1".to_string()), sender);
        assert_eq!(
            poll_once(
                &reader,
                &registry,
                &connections,
                &mut last,
                &mut last_sent_at,
                now + Duration::from_millis(250),
            )
            .await,
            Some(state(0.7, false))
        );
        assert!(matches!(
            receiver.recv().await,
            Some(WsEvent::VolumeChanged { level, muted: false }) if level == 0.7
        ));
    }

    #[tokio::test]
    async fn unchanged_volume_is_rebroadcast_periodically_for_websocket_reconnects() {
        let reader = StubReader::fixed(Some(state(0.7, false)));
        let registry = registry_with_one_device();
        let (connections, mut receiver) = active_connection();
        let mut last = None;
        let mut last_sent_at = None;
        let now = Instant::now();

        assert_eq!(
            poll_once(
                &reader,
                &registry,
                &connections,
                &mut last,
                &mut last_sent_at,
                now
            )
            .await,
            Some(state(0.7, false))
        );
        let _ = receiver.recv().await;

        assert_eq!(
            poll_once(
                &reader,
                &registry,
                &connections,
                &mut last,
                &mut last_sent_at,
                now + Duration::from_secs(1),
            )
            .await,
            None
        );
        assert_eq!(
            poll_once(
                &reader,
                &registry,
                &connections,
                &mut last,
                &mut last_sent_at,
                now + RESYNC_INTERVAL,
            )
            .await,
            Some(state(0.7, false))
        );
        assert!(matches!(
            receiver.recv().await,
            Some(WsEvent::VolumeChanged { level, muted: false }) if level == 0.7
        ));
    }

    #[tokio::test]
    async fn rejoin_gets_a_fresh_state_after_last_subscriber_leaves() {
        let reader = StubReader::fixed(Some(state(0.7, false)));
        let registry = registry_with_one_device();
        let (connections, _receiver) = active_connection();
        let mut last = None;
        let mut last_sent_at = None;
        let now = Instant::now();
        poll_once(
            &reader,
            &registry,
            &connections,
            &mut last,
            &mut last_sent_at,
            now,
        )
        .await;
        registry.unregister(&DeviceId("phone_1".to_string()));
        poll_once(
            &reader,
            &registry,
            &connections,
            &mut last,
            &mut last_sent_at,
            now + Duration::from_millis(250),
        )
        .await;
        assert_eq!(last, None);
        assert_eq!(last_sent_at, None);

        let rejoined = registry_with_one_device();
        assert_eq!(
            poll_once(
                &reader,
                &rejoined,
                &connections,
                &mut last,
                &mut last_sent_at,
                now + Duration::from_millis(500),
            )
            .await,
            Some(state(0.7, false))
        );
    }
}
