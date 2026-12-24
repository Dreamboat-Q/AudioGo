use super::adaptive::{
    AdaptiveEncoderProfile, AdaptiveEncoderWatchdog, DegradationTier, PressureSignals,
};
use super::cpu_sampler::ProcessCpuSampler;
use super::packet_pacer::PacketPacer;
use super::{captured_frame::CapturedFrame, encode::AudioFrameEncoder};
use crate::{
    adapters::audio_priority::AudioPriority,
    audio::{FORMAT_UNCOMPRESSED, MAX_OPUS_PACKET_SIZE, pcm_datagram::PcmDatagram},
    domain::{
        error::{GemaCastError, NetworkError},
        types::AudioBitrate,
    },
    stream::echo::EchoPacket,
};
use socket2::{Domain, Protocol, Socket, Type};
use std::{
    net::SocketAddr,
    sync::{
        Arc,
        atomic::{AtomicU64, Ordering},
    },
    time::{Duration, SystemTime, UNIX_EPOCH},
};
use tokio::{
    net::UdpSocket,
    sync::{broadcast, oneshot},
    time::Instant,
};

static LAST_GENERATION: AtomicU64 = AtomicU64::new(0);
const ENCODE_QUEUE_CAPACITY: u32 = 16;
/// Age of a frame at the moment the sender picks it up above which the frame
/// is treated as backlog rather than as normal hand-over. A healthy stream
/// hands frames over within tens of microseconds of `ready_at`
/// (`max_recv_age_us` 18–42 µs in the 2026-12-19 field log); with a backlog
/// the same field read 17–32 ms. Five milliseconds sits in the gap with room
/// for scheduler jitter on both sides.
const BACKLOG_EVIDENCE: Duration = Duration::from_millis(5);

#[derive(Default)]
struct SendCounters {
    packets: u64,
    bytes: u64,
    pcm_frames: u64,
    incomplete_pcm_frames: u64,
    expired_frames: u64,
    lagged_frames: u64,
    would_block: u64,
    send_errors: u64,
    max_age_us: u64,
    max_recv_age_us: u64,
    expired_recv_frames: u64,
    max_queue_depth: usize,
    /// Frames that arrived already older than `BACKLOG_EVIDENCE` and were
    /// therefore sent in the current slot instead of waiting for the next one.
    backlog_expedites: u64,
}

/// One phone owns its pacing clock, encoder, and socket priority.
pub(crate) struct UdpAudioSender {
    socket: UdpSocket,
    _priority: Option<AudioPriority>,
    target: SocketAddr,
    generation: u64,
    sequence_base: u64,
    counters: SendCounters,
}

impl UdpAudioSender {
    fn new(target: SocketAddr) -> Result<Self, NetworkError> {
        let socket =
            Socket::new(Domain::IPV4, Type::DGRAM, Some(Protocol::UDP)).map_err(|source| {
                NetworkError::SocketBindFailed {
                    addr: "0.0.0.0:0".into(),
                    source,
                }
            })?;
        socket
            .bind(&"0.0.0.0:0".parse::<SocketAddr>().unwrap().into())
            .map_err(|source| NetworkError::SocketBindFailed {
                addr: "0.0.0.0:0".into(),
                source,
            })?;
        socket
            .set_nonblocking(true)
            .map_err(|source| NetworkError::SocketOptionFailed {
                option: "nonblocking audio sender",
                source,
            })?;
        let priority = match AudioPriority::attach(&socket, target) {
            Ok(priority) => {
                tracing::info!(%target, "[AudioSend] OS audio priority requested");
                Some(priority)
            }
            Err(error) => {
                tracing::warn!(%target, %error, "[AudioSend] OS audio priority unavailable");
                None
            }
        };
        let epoch = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default();
        let generation = LAST_GENERATION
            .try_update(Ordering::Relaxed, Ordering::Relaxed, |previous| {
                Some((previous + 1).max(epoch.as_micros() as u64))
            })
            .unwrap();
        let generation = (generation + 1).max(epoch.as_micros() as u64);
        let socket = UdpSocket::from_std(socket.into()).map_err(NetworkError::RecvFailed)?;
        Ok(Self {
            socket,
            _priority: priority,
            target,
            generation,
            sequence_base: epoch.as_millis() as u64,
            counters: SendCounters::default(),
        })
    }

    fn send(&mut self, bytes: &[u8]) -> bool {
        match self.socket.try_send_to(bytes, self.target) {
            Ok(len) if len == bytes.len() => {
                self.counters.packets += 1;
                self.counters.bytes += len as u64;
                true
            }
            Ok(len) => {
                if self.counters.send_errors == 0 {
                    tracing::warn!(target = %self.target, expected = bytes.len(), sent = len,
                        "[AudioSend] Incomplete datagram send");
                }
                self.counters.send_errors += 1;
                false
            }
            Err(error) if error.kind() == std::io::ErrorKind::WouldBlock => {
                self.counters.would_block += 1;
                false
            }
            Err(error) => {
                if self.counters.send_errors == 0 {
                    tracing::warn!(target = %self.target, %error, "[AudioSend] Datagram send failed");
                }
                self.counters.send_errors += 1;
                false
            }
        }
    }

    fn report(&mut self) -> SendCounters {
        let counters = std::mem::take(&mut self.counters);
        tracing::info!(target = %self.target, packets = counters.packets, bytes = counters.bytes,
            max_recv_age_us = counters.max_recv_age_us, expired_recv_frames = counters.expired_recv_frames,
            max_queue_depth = counters.max_queue_depth,
            backlog_expedites = counters.backlog_expedites,
            pcm_frames = counters.pcm_frames, incomplete_pcm_frames = counters.incomplete_pcm_frames,
            expired_frames = counters.expired_frames, lagged_frames = counters.lagged_frames,
            would_block = counters.would_block, send_errors = counters.send_errors,
            max_frame_age_us = counters.max_age_us, "[AudioSend] Window");
        counters
    }

    pub async fn run(
        frames: broadcast::Receiver<Arc<CapturedFrame>>,
        target: SocketAddr,
        encoder: Option<opus::Encoder>,
        bitrate: AudioBitrate,
        floor_bps: Option<i32>,
        shutdown: oneshot::Receiver<()>,
    ) -> Result<(), GemaCastError> {
        Self::new(target)?
            .run_session(frames, encoder, bitrate, floor_bps, shutdown)
            .await
    }

    async fn run_session(
        mut self,
        mut frames: broadcast::Receiver<Arc<CapturedFrame>>,
        mut encoder: Option<opus::Encoder>,
        bitrate: AudioBitrate,
        floor_bps: Option<i32>,
        mut shutdown: oneshot::Receiver<()>,
    ) -> Result<(), GemaCastError> {
        let sender = &mut self;
        let target = sender.target;
        let requested_bitrate = bitrate;
        let mut active_bitrate = bitrate;
        let mut active_profile =
            AdaptiveEncoderProfile::for_tier_with_floor(DegradationTier::Green, bitrate, floor_bps);
        let mut watchdog = AdaptiveEncoderWatchdog::default();
        let cpu_sampler = ProcessCpuSampler::new();
        tracing::info!(%target, ?bitrate, pcm_datagram_bytes = PcmDatagram::SIZE, "[AudioSend] Session started");
        let mut opus_output = vec![0; MAX_OPUS_PACKET_SIZE];
        let mut packet = Vec::with_capacity(9 + MAX_OPUS_PACKET_SIZE);
        let mut chunk = [0; PcmDatagram::SIZE];
        let mut inbound = [0; 64];
        let mut pending: Option<Arc<CapturedFrame>> = None;
        let mut chunked = false;
        // The previous Opus datagram, re-sent ten milliseconds after its first
        // airing so a single lost burst does not cost a whole frame. Spacing the
        // copies a frame apart (instead of sending them back to back) is what
        // makes this useful: a burst that eats one copy has usually ended before
        // the next frame's slot arrives. The receiver drops the duplicate by
        // sequence number, so nothing is ever played twice.
        let mut previous_datagram: Option<Vec<u8>> = None;
        let mut pacer = PacketPacer::new(Instant::now());
        let mut report = tokio::time::interval_at(
            Instant::now() + Duration::from_secs(1),
            Duration::from_secs(1),
        );
        report.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Skip);

        loop {
            // Snapshot before select! constructs the mutable broadcast recv future.
            let queue_depth = frames.len().min(u32::MAX as usize) as u32;
            sender.counters.max_queue_depth =
                sender.counters.max_queue_depth.max(queue_depth as usize);
            tokio::select! {
                _ = &mut shutdown => break,
                _ = report.tick() => {
                    let counters = sender.report();
                    let dropped_frames = counters
                        .lagged_frames
                        .saturating_add(counters.expired_frames)
                        .saturating_add(counters.incomplete_pcm_frames)
                        .saturating_add(counters.would_block)
                        .saturating_add(counters.send_errors)
                        .min(u64::from(u32::MAX)) as u32;
                    let cpu_percent = cpu_sampler.sample();
                    let transition = watchdog.tick(
                        PressureSignals {
                            current_cpu_percent: cpu_percent,
                            dropped_frames_in_window: dropped_frames,
                            encode_queue_depth: queue_depth,
                            encode_queue_capacity: ENCODE_QUEUE_CAPACITY,
                        },
                        Duration::from_secs(1),
                    );
                    let desired_profile = AdaptiveEncoderProfile::for_tier_with_floor(
                        watchdog.tier(),
                        requested_bitrate,
                        floor_bps,
                    );
                    if desired_profile != active_profile {
                        match (encoder.as_mut(), desired_profile.bitrate) {
                            (Some(opus_encoder), AudioBitrate::Opus(bps)) => {
                                let result = opus_encoder
                                    .set_bitrate(opus::Bitrate::Bits(bps))
                                    .and_then(|_| {
                                        opus_encoder.set_complexity(desired_profile.complexity)
                                    });
                                match result {
                                    Ok(()) => {
                                        active_profile = desired_profile;
                                        active_bitrate = desired_profile.bitrate;
                                    }
                                    Err(error) => tracing::warn!(%target, %error,
                                        "[AudioSend] Failed to apply adaptive Opus profile; will retry"),
                                }
                            }
                            (None, AudioBitrate::Uncompressed) => {
                                active_profile = desired_profile;
                                active_bitrate = desired_profile.bitrate;
                            }
                            _ => tracing::warn!(%target,
                                "[AudioSend] Adaptive profile does not match the active encoder"),
                        }
                    }
                    if let Some((previous_tier, tier)) = transition {
                        tracing::warn!(%target, previous_tier = previous_tier.label(),
                            tier = tier.label(), cpu_percent, queue_depth, dropped_frames,
                            ?active_bitrate, ?requested_bitrate,
                            "[AudioSend] Adaptive quality tier changed");
                    }
                },
                result = sender.socket.recv_from(&mut inbound) => {
                    match result {
                        Ok((len, source)) => {
                            if source == target && EchoPacket::matches(&inbound, len) {
                                let _ = sender.socket.try_send_to(&inbound[..len], source);
                            }
                        }
                        Err(error) => return Err(NetworkError::RecvFailed(error).into()),
                    }
                }
                result = frames.recv(), if pending.is_none() => {
                    let frame = match result {
                        Ok(frame) => frame,
                        Err(broadcast::error::RecvError::Lagged(count)) => {
                            sender.counters.lagged_frames += count;
                            continue;
                        }
                        Err(broadcast::error::RecvError::Closed) => break,
                    };
                    let received_at = Instant::now();
                    let recv_age = received_at.saturating_duration_since(frame.ready_at);
                    sender.counters.max_recv_age_us = sender.counters.max_recv_age_us.max(
                        recv_age.as_micros() as u64);
                    if frame.expired(received_at) {
                        sender.counters.expired_recv_frames += 1;
                        continue;
                    }
                    if recv_age >= BACKLOG_EVIDENCE {
                        // This frame has been waiting in the channel: the sender
                        // is behind the capture clock. Send it in the current
                        // slot instead of waiting for the next deadline, so the
                        // backlog drains instead of becoming permanent added
                        // latency (see `PacketPacer::expedite`).
                        sender.counters.backlog_expedites += 1;
                        pacer.expedite(received_at);
                    }
                    // Capture positions survive queue drops; the receiver observes the discontinuity.
                    AudioFrameEncoder::encode(&frame.samples, encoder.as_mut(), active_bitrate,
                        sender.sequence_base.wrapping_add(frame.position), &mut opus_output, &mut packet)?;
                    chunked = packet[8] == FORMAT_UNCOMPRESSED;
                    pending = Some(frame);
                }
                _ = tokio::time::sleep_until(pacer.deadline), if pending.is_some() => {
                    let now = Instant::now();
                    let frame = pending.as_ref().unwrap();
                    sender.counters.max_age_us = sender.counters.max_age_us.max(now.saturating_duration_since(frame.ready_at).as_micros() as u64);
                    if frame.expired(now) {
                        sender.counters.expired_frames += 1;
                        if sender.counters.expired_frames <= 5 {
                            tracing::warn!(
                                age_us = now.saturating_duration_since(frame.ready_at).as_micros() as u64,
                                deadline_lag_us = now.saturating_duration_since(pacer.deadline).as_micros() as u64,
                                "[AudioSend] Frame expired at send deadline"
                            );
                        }
                        pending = None;
                        continue;
                    }
                    if chunked {
                        let mut complete = true;
                        for chunk_index in 0..PcmDatagram::CHUNKS {
                            PcmDatagram::encode(&packet, sender.generation, chunk_index, &mut chunk);
                            if !sender.send(&chunk) {
                                complete = false;
                                break;
                            }
                        }
                        sender.counters.pcm_frames += 1;
                        if !complete {
                            sender.counters.incomplete_pcm_frames += 1;
                        }
                    } else {
                        // Re-send the frame that went out one slot earlier, then
                        // this one. Both are ordinary sequence-numbered packets:
                        // the phone plays the first copy it sees and silently
                        // drops the redundant one, so a dropped datagram costs
                        // nothing audible instead of a concealed syllable.
                        if let Some(previous) = previous_datagram.take() {
                            let _ = sender.send(&previous);
                        }
                        let _ = sender.send(&packet);
                        previous_datagram = Some(packet.clone());
                    }
                    pending = None;
                    pacer.sent(now, CapturedFrame::DURATION);
                }
            }
        }
        let _ = sender.report();
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn pcm_should_cross_udp_as_four_lossless_mtu_safe_chunks_without_negotiation() {
        let phone = UdpSocket::bind("127.0.0.1:0").await.unwrap();
        let sender = UdpAudioSender::new(phone.local_addr().unwrap()).unwrap();
        let mut server = sender.socket.local_addr().unwrap();
        server.set_ip(std::net::Ipv4Addr::LOCALHOST.into());
        let base = sender.sequence_base;
        let (tx, rx) = broadcast::channel(16);
        let (stop, shutdown) = oneshot::channel();
        let task =
            tokio::spawn(sender.run_session(rx, None, AudioBitrate::Uncompressed, None, shutdown));
        let exchange = async {
            let ping = EchoPacket::build();
            phone.send_to(&ping, server).await.unwrap();
            let mut buffer = [0; 8192];
            let (len, _) = phone.recv_from(&mut buffer).await.unwrap();
            assert_eq!(&buffer[..len], &ping);
            // An expired capture is skipped but its position remains visible on the wire.
            let now = Instant::now();
            tx.send(Arc::new(CapturedFrame {
                samples: vec![0.25; 960],
                position: 4,
                ready_at: now - CapturedFrame::MAX_SEND_AGE,
            }))
            .unwrap();
            tx.send(Arc::new(CapturedFrame {
                samples: (0..960).map(|index| index as f32 / 960.0).collect(),
                position: 5,
                ready_at: now,
            }))
            .unwrap();
            let mut bytes = vec![0; 3840];
            let mut mask = 0;
            for index in 0..4 {
                let (len, _) = if index == 0 {
                    phone.recv_from(&mut buffer).await.unwrap()
                } else {
                    phone
                        .try_recv_from(&mut buffer)
                        .expect("PCM chunks must be sent in one frame batch")
                };
                assert_eq!(len, PcmDatagram::SIZE);
                let chunk = PcmDatagram::decode(&buffer[..len]).unwrap();
                assert_eq!(chunk.sequence, base + 5);
                mask |= 1 << chunk.index;
                let offset = chunk.index * PcmDatagram::PAYLOAD;
                bytes[offset..offset + PcmDatagram::PAYLOAD].copy_from_slice(chunk.payload);
            }
            assert_eq!(mask, 0b1111);
            for (index, sample) in bytes.chunks_exact(4).enumerate() {
                assert_eq!(
                    f32::from_ne_bytes(sample.try_into().unwrap()),
                    index as f32 / 960.0
                );
            }
        };
        let result = tokio::time::timeout(Duration::from_secs(3), exchange).await;
        let _ = stop.send(());
        task.await.unwrap().unwrap();
        result.expect("UDP PCM delivery timed out");
    }

    #[tokio::test]
    async fn silence_should_use_a_single_marker_instead_of_pcm_chunks() {
        let phone = UdpSocket::bind("127.0.0.1:0").await.unwrap();
        let sender = UdpAudioSender::new(phone.local_addr().unwrap()).unwrap();
        let (tx, rx) = broadcast::channel(16);
        let (stop, shutdown) = oneshot::channel();
        let task =
            tokio::spawn(sender.run_session(rx, None, AudioBitrate::Uncompressed, None, shutdown));
        tx.send(Arc::new(CapturedFrame {
            samples: vec![0.0; 960],
            position: 0,
            ready_at: Instant::now(),
        }))
        .unwrap();
        let mut bytes = [0; 4096];
        let result =
            tokio::time::timeout(Duration::from_secs(3), phone.recv_from(&mut bytes)).await;
        let _ = stop.send(());
        task.await.unwrap().unwrap();
        let (len, _) = result.unwrap().unwrap();
        assert_eq!(len, 9);
        assert_eq!(bytes[8], crate::audio::FORMAT_SILENCE);
    }
}
