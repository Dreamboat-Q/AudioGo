use std::collections::HashMap;
use std::time::{Duration, Instant};
use tokio::sync::mpsc;

use crate::domain::error::GemaCastError;
use crate::domain::types::{AudioSource, DeviceId, TargetId};
use crate::ports::capture::CaptureFactory;
use crate::ports::error_notifier::ErrorNotifier;

use super::capture_pool::CapturePool;
use super::command::{AudioStreamCommand, StreamSessionFailure};
use super::failure::StreamTaskFailure;
use super::stream_session::StreamSession;

#[derive(Debug)]
struct CaptureRecoveryState {
    attempts: u32,
    next_retry_at: Instant,
}

impl CaptureRecoveryState {
    fn new() -> Self {
        Self {
            attempts: 0,
            next_retry_at: Instant::now() + capture_recovery_delay(0),
        }
    }
}

fn capture_recovery_delay(attempts: u32) -> Duration {
    match attempts {
        0 => Duration::from_millis(500),
        1 => Duration::from_secs(1),
        2 => Duration::from_secs(2),
        3 => Duration::from_secs(4),
        4 => Duration::from_secs(8),
        _ => Duration::from_secs(15),
    }
}

pub struct AudioStreamEngine<F: CaptureFactory, N: ErrorNotifier> {
    pool: CapturePool<F>,
    active_player_sessions: HashMap<DeviceId, StreamSession>,
    session_generations: HashMap<DeviceId, u64>,
    pending_capture_recovery: HashMap<AudioSource, CaptureRecoveryState>,
    error_notifier: N,
    session_failure_tx: Option<mpsc::UnboundedSender<StreamSessionFailure>>,
}

impl<F: CaptureFactory, N: ErrorNotifier> AudioStreamEngine<F, N> {
    pub fn new(factory: F, supports_process_capture: bool, error_notifier: N) -> Self {
        Self {
            pool: CapturePool::new(factory, supports_process_capture),
            active_player_sessions: HashMap::new(),
            session_generations: HashMap::new(),
            pending_capture_recovery: HashMap::new(),
            error_notifier,
            session_failure_tx: None,
        }
    }

    pub fn with_session_failure_sender(
        mut self,
        session_failure_tx: mpsc::UnboundedSender<StreamSessionFailure>,
    ) -> Self {
        self.session_failure_tx = Some(session_failure_tx);
        self
    }

    pub async fn run_command_loop(
        &mut self,
        mut audio_engine_command_rx: mpsc::Receiver<AudioStreamCommand>,
    ) -> Result<(), GemaCastError> {
        let mut capture_recovery_tick = tokio::time::interval(Duration::from_millis(250));
        capture_recovery_tick.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Skip);

        loop {
            tokio::select! {
                _ = capture_recovery_tick.tick() => self.retry_pending_capture_recoveries().await,
                command = audio_engine_command_rx.recv() => {
                    let Some(command) = command else {
                        self.pool.shutdown_all().await;
                        self.active_player_sessions.clear();
                        self.session_generations.clear();
                        self.pending_capture_recovery.clear();
                        break;
                    };
                    match command {
                AudioStreamCommand::Subscribe {
                    device_id,
                    generation,
                    target_addr,
                    source,
                    bitrate,
                    floor_bps,
                    reply,
                } => {
                    let mut final_source = source.unwrap_or_default();
                    if let Some(session) = self.active_player_sessions.get(&device_id) {
                        final_source = session.source.clone();
                    }

                    tracing::info!(
                        "[Engine] Subscribe device={:?} source={:?} target_addr={:?} bitrate={:?}",
                        device_id,
                        final_source,
                        target_addr,
                        bitrate
                    );

                    let target = TargetId::Udp(target_addr);

                    let old_session = self.active_player_sessions.get(&device_id).cloned();
                    let result = match self
                        .pool
                        .subscribe_floored(final_source.clone(), target.clone(), bitrate, floor_bps)
                        .await
                    {
                        Ok(_) => {
                            if let Some(old_session) = old_session {
                                let old_target = old_session.target();
                                if old_session.source != final_source || old_target != target {
                                    let _ = self
                                        .pool
                                        .unsubscribe(&old_session.source, old_target)
                                        .await;
                                }
                            }
                            self.active_player_sessions.insert(
                                device_id.clone(),
                                StreamSession::new(target_addr, final_source.clone(), bitrate, floor_bps),
                            );
                            self.session_generations.insert(device_id, generation);
                            self.pending_capture_recovery.remove(&final_source);
                            Ok(())
                        }
                        Err(e) => {
                            let msg = format!("Audio capture failed: {}", e);
                            tracing::error!("[Engine] Subscribe failed: {}", msg);
                            self.error_notifier.notify_error(&device_id, msg);
                            Err(e.to_string())
                        }
                    };
                    let _ = reply.send(result);
                }
                AudioStreamCommand::Unsubscribe { device_id, reply } => {
                    tracing::info!("[Engine] Unsubscribe device={:?}", device_id);
                    if let Some(session) = self.active_player_sessions.remove(&device_id) {
                        self.session_generations.remove(&device_id);
                        let target = session.target();
                        let result = self
                            .pool
                            .unsubscribe(&session.source, target)
                            .await
                            .map_err(|error| error.to_string());
                        if !self
                            .active_player_sessions
                            .values()
                            .any(|active| active.source == session.source)
                        {
                            self.pending_capture_recovery.remove(&session.source);
                        }
                        let _ = reply.send(result);
                    } else {
                        let _ = reply.send(Ok(()));
                    }
                }
                AudioStreamCommand::ChangeSource {
                    device_id,
                    source,
                    reply,
                } => {
                    tracing::info!(
                        "[Engine] ChangeSource device={:?} new_source={:?}",
                        device_id,
                        source
                    );

                    tracing::info!(
                        "[Engine] Active sessions: {:?}",
                        self.active_player_sessions.keys().collect::<Vec<_>>()
                    );

                    if let Some(session) = self.active_player_sessions.get(&device_id) {
                        let old_source = session.source.clone();
                        let target_addr = session.target_addr;
                        let bitrate = session.bitrate;
                        tracing::info!(
                            "[Engine] Found session: old_source={:?} target_addr={:?}",
                            old_source,
                            target_addr
                        );

                        let target = session.target();

                        match self
                            .pool
                            .change_source_floored(&old_source, source.clone(), target, bitrate, session.floor_bps)
                            .await
                        {
                            Ok(_broadcast_tx) => {
                                tracing::info!("[Engine] Source changed successfully");
                                self.active_player_sessions.insert(
                                    device_id,
                                    StreamSession::new(target_addr, source.clone(), bitrate, session.floor_bps),
                                );
                                self.pending_capture_recovery.remove(&source);
                                if !self
                                    .active_player_sessions
                                    .values()
                                    .any(|active| active.source == old_source)
                                {
                                    self.pending_capture_recovery.remove(&old_source);
                                }
                                let _ = reply.send(Ok(()));
                            }
                            Err(e) => {
                                let msg = format!("Failed to change audio source: {}", e);
                                tracing::error!(
                                    "[Engine] Failed to change source from {:?} to {:?}: {}",
                                    old_source,
                                    source,
                                    msg
                                );
                                self.error_notifier.notify_error(&device_id, msg);
                                let _ = reply.send(Err(e.to_string()));
                            }
                        }
                    } else {
                        tracing::warn!(
                            "[Engine] ChangeSource: device {:?} not found in active sessions",
                            device_id
                        );
                        let _ =
                            reply.send(Err(format!("device {} has no active session", device_id)));
                    }
                }
                AudioStreamCommand::ChangeBitrate {
                    device_id,
                    bitrate,
                    floor_bps,
                    reply,
                } => {
                    tracing::info!(
                        "[Engine] ChangeBitrate device={:?} new_bitrate={:?}",
                        device_id,
                        bitrate
                    );

                    if let Some(session) = self.active_player_sessions.get(&device_id) {
                        if session.bitrate == bitrate && session.floor_bps == floor_bps {
                            tracing::info!("[Engine] Bitrate unchanged, skipping.");
                            let _ = reply.send(Ok(()));
                            continue;
                        }

                        let source_clone = session.source.clone();
                        let target_addr_clone = session.target_addr;

                        tracing::info!(
                            "[Engine] Found session to update bitrate: source={:?} target_addr={:?}",
                            source_clone,
                            target_addr_clone
                        );

                        let target = session.target();

                        match self
                            .pool
                            .change_bitrate_floored(&source_clone, target, bitrate, floor_bps)
                            .await
                        {
                            Ok(_broadcast_tx) => {
                                tracing::info!("[Engine] Bitrate changed successfully");
                                self.active_player_sessions.insert(
                                    device_id,
                                    StreamSession::new(target_addr_clone, source_clone.clone(), bitrate, floor_bps),
                                );
                                self.pending_capture_recovery.remove(&source_clone);
                                let _ = reply.send(Ok(()));
                            }
                            Err(e) => {
                                let msg = format!("Failed to change bitrate: {}", e);
                                tracing::error!("[Engine] Bitrate change failed: {}", msg);
                                self.error_notifier.notify_error(&device_id, msg);
                                let _ = reply.send(Err(e.to_string()));
                            }
                        }
                    } else {
                        let _ =
                            reply.send(Err(format!("device {} has no active session", device_id)));
                    }
                }
                #[cfg(test)]
                AudioStreamCommand::InspectSession { device_id, reply } => {
                    let _ = reply.send(
                        self.active_player_sessions
                            .get(&device_id)
                            .map(StreamSession::inspection),
                    );
                }
                AudioStreamCommand::Shutdown { reply } => {
                    tracing::info!("[Engine] Shutdown");
                    self.pool.shutdown_all().await;
                    self.active_player_sessions.clear();
                    self.session_generations.clear();
                    self.pending_capture_recovery.clear();
                    let _ = reply.send(Ok(()));
                    break;
                }
                    }
                }
                failure = self.pool.recv_failure() => {
                    let Some(failure) = failure else {
                        continue;
                    };
                    self.handle_stream_failure(failure).await;
                }
            }
        }
        Ok(())
    }

    async fn handle_stream_failure(&mut self, failure: StreamTaskFailure) {
        match failure {
            StreamTaskFailure::Capture {
                source,
                generation,
                message,
            } => {
                let affected: Vec<_> = self
                    .active_player_sessions
                    .iter()
                    .filter(|(_, session)| session.source == source)
                    .map(|(device_id, session)| (device_id.clone(), session.clone()))
                    .collect();
                if !self.pool.evict_failed_source(&source, generation).await {
                    return;
                }
                if source == AudioSource::Desktop && !affected.is_empty() {
                    // Desktop loopback can be invalidated when the default output
                    // endpoint is removed or switched. Keep player sessions alive and
                    // retry capture silently; keep the existing Wi-Fi/LAN player session alive.
                    self.pending_capture_recovery
                        .insert(source.clone(), CaptureRecoveryState::new());
                    tracing::warn!(
                        affected_players = affected.len(),
                        %message,
                        "Desktop capture stopped; scheduling automatic recovery"
                    );
                    return;
                }
                for (device_id, _) in affected {
                    let generation = self.session_generations.remove(&device_id);
                    self.active_player_sessions.remove(&device_id);
                    self.error_notifier
                        .notify_error(&device_id, format!("Audio source failed: {message}"));
                    if let Some(generation) = generation {
                        self.report_session_failure(device_id, generation);
                    }
                }
            }
            StreamTaskFailure::UdpEncoder {
                target,
                ref message,
                ..
            } => {
                if !self.pool.remove_failed_target(&failure).await {
                    return;
                }
                let device_id = self
                    .active_player_sessions
                    .iter()
                    .find(|(_, session)| session.target_addr == target)
                    .map(|(device_id, _)| device_id.clone());
                if let Some(device_id) = device_id {
                    let generation = self.session_generations.remove(&device_id);
                    self.active_player_sessions.remove(&device_id);
                    self.error_notifier
                        .notify_error(&device_id, format!("Audio encoder failed: {message}"));
                    if let Some(generation) = generation {
                        self.report_session_failure(device_id, generation);
                    }
                }
            }
        }
    }

    async fn retry_pending_capture_recoveries(&mut self) {
        let now = Instant::now();
        let due_sources: Vec<_> = self
            .pending_capture_recovery
            .iter()
            .filter(|(_, state)| state.next_retry_at <= now)
            .map(|(source, _)| source.clone())
            .collect();

        for source in due_sources {
            let sessions: Vec<_> = self
                .active_player_sessions
                .iter()
                .filter(|(_, session)| session.source == source)
                .map(|(device_id, session)| (device_id.clone(), session.clone()))
                .collect();

            if sessions.is_empty() {
                self.pending_capture_recovery.remove(&source);
                continue;
            }

            let mut retry_error = None;
            for (_, session) in &sessions {
                let target = session.target();
                if let Err(error) = self
                    .pool
                    .subscribe_floored(source.clone(), target, session.bitrate, session.floor_bps)
                    .await
                {
                    retry_error = Some(error.to_string());
                    break;
                }
            }

            if let Some(error) = retry_error {
                // A later target may fail after an earlier one has been restored.
                // Tear down the partial instance so the next attempt is all-or-none.
                if let Some(generation) = self
                    .pool
                    .instances
                    .get(&source)
                    .map(|instance| instance.generation)
                {
                    self.pool.evict_failed_source(&source, generation).await;
                }
                if let Some(state) = self.pending_capture_recovery.get_mut(&source) {
                    state.attempts = state.attempts.saturating_add(1);
                    state.next_retry_at = Instant::now() + capture_recovery_delay(state.attempts);
                    tracing::debug!(
                        ?source,
                        attempts = state.attempts,
                        retry_in_ms = state.next_retry_at.saturating_duration_since(Instant::now()).as_millis(),
                        %error,
                        "Desktop capture recovery attempt failed; will retry"
                    );
                }
            } else {
                self.pending_capture_recovery.remove(&source);
                tracing::info!(
                    ?source,
                    restored_players = sessions.len(),
                    "Desktop capture recovered without reconnecting players"
                );
            }
        }
    }

    fn report_session_failure(&self, device_id: DeviceId, generation: u64) {
        if let Some(tx) = &self.session_failure_tx {
            let _ = tx.send(StreamSessionFailure {
                device_id,
                generation,
            });
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::domain::types::AudioSource;
    use crate::ports::capture::{CaptureBackend, CaptureCounters, CaptureFactory, CaptureHandle};
    use ringbuf::HeapRb;
    use ringbuf::traits::*;
    use std::sync::Arc;
    use tokio::sync::Notify;

    struct MockBackend;
    impl CaptureBackend for MockBackend {
        fn play(&mut self) -> Result<(), GemaCastError> {
            Ok(())
        }
        fn pause(&mut self) -> Result<(), GemaCastError> {
            Ok(())
        }
    }

    struct MockCaptureFactory;
    impl CaptureFactory for MockCaptureFactory {
        type Backend = MockBackend;

        fn create_desktop_capture(&self) -> Result<CaptureHandle<Self::Backend>, GemaCastError> {
            let ring_buffer = HeapRb::<f32>::new(48000 * 2);
            let (_producer, consumer) = ring_buffer.split();
            let notify = Arc::new(Notify::new());
            let (_err_tx, err_rx) = mpsc::channel(1);

            Ok(CaptureHandle {
                backend: MockBackend,
                consumer,
                notify,
                stream_error_rx: err_rx,
                counters: Arc::new(CaptureCounters::default()),
            })
        }

        fn create_process_capture(
            &self,
            _pid: u32,
        ) -> Result<CaptureHandle<Self::Backend>, GemaCastError> {
            self.create_desktop_capture()
        }
    }

    struct MockErrorNotifier;
    impl ErrorNotifier for MockErrorNotifier {
        fn notify_error(&self, _device_id: &DeviceId, _message: String) {
            // No-op for tests
        }
    }

    #[test]
    fn desktop_capture_recovery_backoff_grows_then_caps() {
        assert_eq!(capture_recovery_delay(0), Duration::from_millis(500));
        assert_eq!(capture_recovery_delay(1), Duration::from_secs(1));
        assert_eq!(capture_recovery_delay(2), Duration::from_secs(2));
        assert_eq!(capture_recovery_delay(3), Duration::from_secs(4));
        assert_eq!(capture_recovery_delay(4), Duration::from_secs(8));
        assert_eq!(capture_recovery_delay(5), Duration::from_secs(15));
        assert_eq!(capture_recovery_delay(50), Duration::from_secs(15));
    }

    #[tokio::test]
    async fn desktop_capture_failure_recovers_without_dropping_player_session() {
        let mut engine = AudioStreamEngine::new(MockCaptureFactory, true, MockErrorNotifier);
        let source = AudioSource::Desktop;
        let target_addr = "127.0.0.1:1234".parse().unwrap();
        engine
            .pool
            .subscribe(source.clone(), TargetId::Udp(target_addr), None)
            .await
            .unwrap();

        // Seed the state normally created by AudioStreamCommand::Subscribe.
        // This test exercises recovery without going through the command loop.
        let device_id = DeviceId("desktop-recovery-device".to_string());
        engine.active_player_sessions.insert(
            device_id.clone(),
            StreamSession::new(target_addr, source.clone(), None, None),
        );
        engine.session_generations.insert(device_id, 1);

        let failed_generation = engine.pool.instances.get(&source).unwrap().generation;
        engine
            .handle_stream_failure(StreamTaskFailure::Capture {
                source: source.clone(),
                generation: failed_generation,
                message: "default output device changed".to_string(),
            })
            .await;

        assert!(
            engine
                .active_player_sessions
                .contains_key(&DeviceId("desktop-recovery-device".to_string()))
        );
        assert!(engine.pending_capture_recovery.contains_key(&source));
        assert!(!engine.pool.instances.contains_key(&source));

        engine
            .pending_capture_recovery
            .get_mut(&source)
            .unwrap()
            .next_retry_at = Instant::now();
        engine.retry_pending_capture_recoveries().await;

        assert!(!engine.pending_capture_recovery.contains_key(&source));
        assert!(engine.pool.instances.contains_key(&source));
        assert!(
            engine
                .active_player_sessions
                .contains_key(&DeviceId("desktop-recovery-device".to_string()))
        );
        engine.pool.shutdown_all().await;
    }

    #[tokio::test]
    async fn should_register_session_on_subscribe() {
        let mut engine = AudioStreamEngine::new(MockCaptureFactory, true, MockErrorNotifier);
        let (tx, rx) = mpsc::channel(10);
        let device_id = DeviceId("test-device".to_string());

        let target_addr = "127.0.0.1:1234".parse().unwrap();
        let source = AudioSource::Desktop;

        let (subscribe_reply, subscribe_result) = tokio::sync::oneshot::channel();
        tx.send(AudioStreamCommand::Subscribe {
            device_id: device_id.clone(),
            generation: 1,
            target_addr,
            source: Some(source.clone()),
            bitrate: None,
            floor_bps: None,
            reply: subscribe_reply,
        })
        .await
        .unwrap();

        let engine_task = tokio::spawn(async move {
            engine.run_command_loop(rx).await.unwrap();
        });
        subscribe_result.await.unwrap().unwrap();

        let (inspect_reply, inspect_result) = tokio::sync::oneshot::channel();
        tx.send(AudioStreamCommand::InspectSession {
            device_id: device_id.clone(),
            reply: inspect_reply,
        })
        .await
        .unwrap();
        let (actual_target, actual_source, _) = inspect_result.await.unwrap().unwrap();

        assert_eq!(actual_target, target_addr);
        assert_eq!(actual_source, source);

        drop(tx);
        engine_task.await.unwrap();
    }

    #[tokio::test]
    async fn should_update_session_source_on_change_source() {
        let mut engine = AudioStreamEngine::new(MockCaptureFactory, true, MockErrorNotifier);
        let (tx, rx) = mpsc::channel(10);
        let device_id = DeviceId("test-device-2".to_string());

        let (subscribe_reply, subscribe_result) = tokio::sync::oneshot::channel();
        tx.send(AudioStreamCommand::Subscribe {
            device_id: device_id.clone(),
            generation: 1,
            target_addr: "127.0.0.1:1234".parse().unwrap(),
            source: Some(AudioSource::Desktop),
            bitrate: None,
            floor_bps: None,
            reply: subscribe_reply,
        })
        .await
        .unwrap();

        let engine_task = tokio::spawn(async move {
            engine.run_command_loop(rx).await.unwrap();
        });
        subscribe_result.await.unwrap().unwrap();

        let (change_reply, change_result) = tokio::sync::oneshot::channel();
        tx.send(AudioStreamCommand::ChangeSource {
            device_id: device_id.clone(),
            source: AudioSource::Process {
                pid: 1234,
                name: "test".to_string(),
            },
            reply: change_reply,
        })
        .await
        .unwrap();
        change_result.await.unwrap().unwrap();

        let (inspect_reply, inspect_result) = tokio::sync::oneshot::channel();
        tx.send(AudioStreamCommand::InspectSession {
            device_id: device_id.clone(),
            reply: inspect_reply,
        })
        .await
        .unwrap();
        let (_, actual_source, _) = inspect_result.await.unwrap().unwrap();

        assert_eq!(
            actual_source,
            AudioSource::Process {
                pid: 1234,
                name: "test".to_string()
            }
        );

        drop(tx);
        engine_task.await.unwrap();
    }

    #[tokio::test]
    async fn should_remove_session_on_unsubscribe() {
        let mut engine = AudioStreamEngine::new(MockCaptureFactory, true, MockErrorNotifier);
        let (tx, rx) = mpsc::channel(10);
        let device_id = DeviceId("test-device-3".to_string());

        tx.send(AudioStreamCommand::Subscribe {
            device_id: device_id.clone(),
            generation: 1,
            target_addr: "127.0.0.1:1234".parse().unwrap(),
            source: Some(AudioSource::Desktop),
            bitrate: None,
            floor_bps: None,
            reply: tokio::sync::oneshot::channel().0,
        })
        .await
        .unwrap();

        tx.send(AudioStreamCommand::Unsubscribe {
            device_id: device_id.clone(),
            reply: tokio::sync::oneshot::channel().0,
        })
        .await
        .unwrap();

        drop(tx);

        engine.run_command_loop(rx).await.unwrap();

        assert!(!engine.active_player_sessions.contains_key(&device_id));
    }
}
