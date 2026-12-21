use super::stream::PlaybackOutput;
use crate::{
    domain::error::{AudioError, GemaCastError},
    domain::types::{JitterConfig, NetworkLink},
    jitter::RawPacket,
    network::Ports,
};
use cpal::StreamError;
use ringbuf::{HeapRb, traits::*};
use std::sync::{
    Arc,
    atomic::{AtomicBool, AtomicU16, AtomicU32, Ordering},
};
use tokio::sync::{mpsc, oneshot};

use super::heartbeat::KeepaliveHeartbeat;
use super::packet_receiver::{PacketProducerSlot, PacketReceiver};
use super::playback_control::{PlaybackCommand, PlaybackControl};
use super::playback_worker::{PlaybackWorker, StreamRebuilder};
use super::stream::PlaybackStream;

const PACKET_CHANNEL_CAPACITY: usize = 1024;
// Xiaomi/HyperOS mutes an active AudioTrack after about 60 seconds of zero or
// "small" samples. Keep a 30 s grace so ordinary pauses between short clips
// stay hot (no A2DP restart / clipped first second), while still suspending the
// track well before the OEM detector can fire. Field capture 2026-12-21
// (4.4 h, 67 silence gaps >=5 s): 39 gaps were only 5-30 s and caused a
// stop/restart with a ~0.6-1.2 s first-callback delay; long gaps (>30 s) still
// suspend and account for most of the battery saving.
const SOURCE_IDLE_SUSPEND_AFTER: std::time::Duration = std::time::Duration::from_secs(30);

pub struct AudioStreamPlayer {
    packet_producer: PacketProducerSlot,
    playback_stream: PlaybackStream,
    stream_error_rx: mpsc::Receiver<StreamError>,
    playback_shutdown_rx: oneshot::Receiver<()>,
    latency_metric: Arc<AtomicU32>,
    jitter_metric: Arc<AtomicU32>,
    target_metric: Arc<AtomicU32>,
    playback_control: PlaybackControl,
    playback_command_rx: mpsc::UnboundedReceiver<PlaybackCommand>,
    render_enabled: Arc<AtomicBool>,
    reset_requested: Arc<AtomicBool>,
    rebuild: Option<StreamRebuilder>,
    pub exclusive_granted: bool,
}

impl AudioStreamPlayer {
    pub fn new(
        config_ref: Arc<std::sync::RwLock<JitterConfig>>,
        network_link: NetworkLink,
        volume: Arc<AtomicU32>,
        _exclusive_mode: bool,
        playback_shutdown_rx: oneshot::Receiver<()>,
    ) -> Result<Self, GemaCastError> {
        let (_stream_error_tx, stream_error_rx) = mpsc::channel::<StreamError>(1);
        let packet_rb = HeapRb::<RawPacket>::new(PACKET_CHANNEL_CAPACITY);
        let (packet_producer, packet_consumer) = packet_rb.split();
        let packet_producer = PacketProducerSlot::new(packet_producer);
        let latency_metric = Arc::new(AtomicU32::new(0));
        let jitter_metric = Arc::new(AtomicU32::new(0));
        let target_metric = Arc::new(AtomicU32::new(0));
        let render_enabled = Arc::new(AtomicBool::new(true));
        let reset_requested = Arc::new(AtomicBool::new(false));
        let (playback_control, playback_command_rx) = PlaybackControl::channel();

        #[cfg(not(target_os = "android"))]
        let playback_stream = PlaybackOutput::build(
            packet_consumer,
            config_ref,
            network_link,
            render_enabled.clone(),
            reset_requested.clone(),
            volume,
            latency_metric.clone(),
            jitter_metric.clone(),
            target_metric.clone(),
            _stream_error_tx,
        )?;

        #[cfg(not(target_os = "android"))]
        let exclusive_granted = false;

        #[cfg(not(target_os = "android"))]
        let rebuild: Option<StreamRebuilder> = None;

        #[cfg(target_os = "android")]
        let (playback_stream, exclusive_granted) = {
            // Try Oboe first; if it fails, the consumer is consumed by the
            // failed callback so we must create a fresh ring buffer for cpal.
            match PlaybackOutput::build(
                packet_consumer,
                config_ref.clone(),
                network_link,
                render_enabled.clone(),
                reset_requested.clone(),
                volume.clone(),
                latency_metric.clone(),
                jitter_metric.clone(),
                target_metric.clone(),
                _exclusive_mode,
                _stream_error_tx.clone(),
            ) {
                Ok((stream, granted)) => (stream, granted),
                Err(oboe_err) => {
                    tracing::warn!("Oboe failed ({}), retrying with cpal fallback", oboe_err);
                    let fallback_rb = HeapRb::<RawPacket>::new(PACKET_CHANNEL_CAPACITY);
                    let (fb_producer, fb_consumer) = fallback_rb.split();
                    let stream = PlaybackOutput::build_cpal_fallback(
                        fb_consumer,
                        config_ref.clone(),
                        network_link,
                        render_enabled.clone(),
                        reset_requested.clone(),
                        volume.clone(),
                        latency_metric.clone(),
                        jitter_metric.clone(),
                        target_metric.clone(),
                        _stream_error_tx.clone(),
                    )?;
                    packet_producer.replace(fb_producer);
                    (stream, false)
                }
            }
        };

        // Android only: how to reopen the output stream after a pause→start
        // cycle fell off the AAudio fast path (see PlaybackWorker). Everything
        // it needs is a shared handle, so the closure is cheap to keep around.
        #[cfg(target_os = "android")]
        let rebuild: Option<StreamRebuilder> = {
            let slot = packet_producer.clone();
            let config_ref = config_ref.clone();
            let render_enabled = render_enabled.clone();
            let reset_requested = reset_requested.clone();
            let volume = volume.clone();
            let latency_metric = latency_metric.clone();
            let jitter_metric = jitter_metric.clone();
            let target_metric = target_metric.clone();
            let stream_error_tx = _stream_error_tx.clone();
            Some(Box::new(move || {
                let rb = HeapRb::<RawPacket>::new(PACKET_CHANNEL_CAPACITY);
                let (producer, consumer) = rb.split();
                let (stream, _granted) = PlaybackOutput::build(
                    consumer,
                    config_ref.clone(),
                    network_link,
                    render_enabled.clone(),
                    reset_requested.clone(),
                    volume.clone(),
                    latency_metric.clone(),
                    jitter_metric.clone(),
                    target_metric.clone(),
                    _exclusive_mode,
                    stream_error_tx.clone(),
                )?;
                // Publish the new ring only after the stream actually opened: a
                // failed open must leave the receive path feeding the old ring.
                slot.replace(producer);
                Ok(stream)
            }))
        };

        Ok(Self {
            packet_producer,
            playback_stream,
            stream_error_rx,
            playback_shutdown_rx,
            latency_metric,
            jitter_metric,
            target_metric,
            playback_control,
            playback_command_rx,
            render_enabled,
            reset_requested,
            rebuild,
            exclusive_granted,
        })
    }

    pub fn playback_control(&self) -> PlaybackControl {
        self.playback_control.clone()
    }

    pub async fn run_audio_receive_loop(
        mut self,
        streamer_ip_tx: Option<oneshot::Sender<String>>,
        latency_tx: Option<mpsc::Sender<super::telemetry::PlaybackTelemetry>>,
        rtt_tx: Option<mpsc::Sender<f32>>,
        target_ip: Option<std::net::IpAddr>,
    ) -> Result<(), GemaCastError> {
        let (transport, heartbeat_socket) =
            super::transport::AudioTransportFactory::create_udp(target_ip)?;
        let heartbeat_active = Arc::new(AtomicBool::new(true));
        let streamer_port = Arc::new(AtomicU16::new(Ports::AUDIO_UDP));

        let heartbeat_thread = match (target_ip, heartbeat_socket) {
            (Some(target), hb_socket) => Some(
                KeepaliveHeartbeat::new(
                    target,
                    streamer_port.clone(),
                    heartbeat_active.clone(),
                    hb_socket,
                )
                .spawn(),
            ),
            _ => None,
        };

        let (playback_control_error_tx, mut playback_control_error_rx) = mpsc::channel(1);
        let playback_control_thread = PlaybackWorker::spawn(
            self.playback_stream,
            self.playback_command_rx,
            self.render_enabled,
            self.reset_requested,
            playback_control_error_tx,
            self.rebuild,
        );
        let player_active = Arc::new(AtomicBool::new(true));
        let (network_dropped_tx, mut network_dropped_rx) = mpsc::channel::<()>(1);

        let player_thread = PacketReceiver::spawn(
            transport,
            self.packet_producer,
            self.latency_metric.clone(),
            self.jitter_metric.clone(),
            self.target_metric.clone(),
            streamer_ip_tx,
            latency_tx,
            rtt_tx,
            player_active.clone(),
            streamer_port,
            network_dropped_tx,
            target_ip,
            self.playback_control.clone(),
            cfg!(target_os = "android").then_some(SOURCE_IDLE_SUSPEND_AFTER),
        );

        struct ScopeGuard {
            heartbeat_active: Arc<AtomicBool>,
            player_active: Arc<AtomicBool>,
            heartbeat_thread: Option<std::thread::JoinHandle<()>>,
            player_thread: Option<std::thread::JoinHandle<()>>,
            playback_control: PlaybackControl,
            playback_control_thread: Option<std::thread::JoinHandle<()>>,
        }

        impl Drop for ScopeGuard {
            fn drop(&mut self) {
                self.heartbeat_active.store(false, Ordering::Relaxed);
                self.player_active.store(false, Ordering::Relaxed);
                self.playback_control.shutdown();
                if let Some(t) = self.heartbeat_thread.take() {
                    // Detach thread instead of blocking the Tokio worker
                    drop(t);
                }
                if let Some(t) = self.player_thread.take() {
                    // Detach thread instead of blocking the Tokio worker
                    drop(t);
                }
                if let Some(t) = self.playback_control_thread.take() {
                    // The control thread owns the stream so start/pause/drop are
                    // serialized. Joining prevents a new exclusive stream from
                    // racing the previous stream's close during reconnect.
                    let _ = t.join();
                }
            }
        }

        let mut _guard = ScopeGuard {
            heartbeat_active,
            player_active,
            heartbeat_thread,
            player_thread: Some(player_thread),
            playback_control: self.playback_control,
            playback_control_thread: Some(playback_control_thread),
        };

        tokio::select! {
            Some(stream_err) = self.stream_error_rx.recv() => {
                return Err(AudioError::StreamError(stream_err).into());
            }
            _ = network_dropped_rx.recv() => {
                return Err(crate::domain::error::NetworkError::ConnectionLost.into());
            }
            Some(message) = playback_control_error_rx.recv() => {
                return Err(AudioError::PlaybackControlFailed(message).into());
            }
            _ = &mut self.playback_shutdown_rx => {}
        }

        Ok(())
    }

    #[cfg(target_os = "android")]
    pub fn output_buffer_ms(&self) -> Option<f32> {
        PlaybackOutput::output_buffer_ms(&self.playback_stream)
    }

    pub fn activate_playback_stream(&mut self) -> Result<(), GemaCastError> {
        PlaybackOutput::start(&mut self.playback_stream)
    }
}
