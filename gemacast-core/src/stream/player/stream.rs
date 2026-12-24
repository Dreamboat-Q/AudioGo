#[cfg(not(target_os = "android"))]
use crate::audio::{OPUS_CHANNELS, OPUS_FRAME_SAMPLES};
use crate::{
    audio::{OPUS_SAMPLE_RATE, create_opus_decoder},
    domain::error::{AudioError, CodecDirection, GemaCastError, StreamDirection},
    domain::types::{JitterConfig, NetworkLink},
    jitter::{JitterBufferManager, RawPacket},
};
use cpal::StreamError;
#[cfg(not(target_os = "android"))]
use cpal::traits::*;
#[cfg(target_os = "android")]
use oboe::{
    AudioOutputCallback, AudioOutputStreamSafe, AudioStream, AudioStreamBase, AudioStreamBuilder,
    AudioStreamSafe, DataCallbackResult, PerformanceMode, SharingMode,
};
use ringbuf::traits::*;
use std::sync::{
    Arc,
    atomic::{AtomicBool, AtomicU32, Ordering},
};
use tokio::sync::mpsc;

#[cfg(not(target_os = "android"))]
pub type PlaybackStream = cpal::Stream;

/// On Android the playback stream can be backed by either Oboe (preferred for
/// low latency) or cpal (fallback when Oboe fails to open a stream).
#[cfg(target_os = "android")]
pub enum PlaybackStream {
    Oboe(oboe::AudioStreamAsync<oboe::Output, OboeCallback>),
    OboeI16(oboe::AudioStreamAsync<oboe::Output, OboeCallbackI16>),
    Cpal(cpal::Stream),
}

/// Peak amplitude of the inaudible dither used to keep Xiaomi/HyperOS from
/// classifying a live all-zero output stream as "long time zero data".
///
/// HyperOS' AudioTrackImpl counts continuous zero samples; after 60 s it mutes
/// the track (`isLongTimeZeroData out of time 60S`), after which the Oboe
/// callback stops and the SPSC ring fills permanently. Keeping the output
/// non-zero during PC-side silence avoids the OEM mute and preserves instant
/// resume without pausing/flushing the stream. 3e-4 peak is about -70.5 dBFS
/// (~-75.5 dBFS RMS for uniform dither), inaudible after volume scaling and
/// still several LSBs at 16-bit even at 20% system volume.
#[cfg_attr(not(target_os = "android"), allow(dead_code))]
const SILENCE_DITHER_PEAK: f32 = 3.0e-4;
#[cfg_attr(not(target_os = "android"), allow(dead_code))]
const SILENCE_DITHER_THRESHOLD: f32 = 1.0e-6;

/// Process-wide hard gate for AudioGo's own playback samples.
///
/// Closing this gate makes every live or newly rebuilt output callback emit
/// pure zeros without touching system STREAM_MUSIC volume or other apps.
/// Used by the Android service during the post-microphone Bluetooth A2DP
/// disconnect/reconnect window: while the glasses profile is being reconnected,
/// MIUI may temporarily reroute our AudioTrack to the phone speaker. Silencing
/// the source guarantees the speaker stays quiet regardless of system routing.
static OUTPUT_FORCED_SILENCED: AtomicBool = AtomicBool::new(false);

pub fn set_output_silenced(silenced: bool) {
    OUTPUT_FORCED_SILENCED.store(silenced, Ordering::Release);
}

pub fn is_output_silenced() -> bool {
    OUTPUT_FORCED_SILENCED.load(Ordering::Acquire)
}

#[cfg_attr(not(target_os = "android"), allow(dead_code))]
fn add_silence_dither(out: &mut [f32], state: &mut u32) {
    let peak = out
        .iter()
        .fold(0.0f32, |max, &sample| max.max(sample.abs()));
    if peak >= SILENCE_DITHER_THRESHOLD {
        return;
    }
    let mut x = *state;
    for sample in out.iter_mut() {
        x ^= x << 13;
        x ^= x >> 17;
        x ^= x << 5;
        // Uniform [-1, 1) from the high 24 bits; keep the RNG branch-free.
        let unit = ((x >> 8) as f32) * (2.0 / 16_777_215.0) - 1.0;
        *sample = unit * SILENCE_DITHER_PEAK;
    }
    *state = x;
}

#[cfg(target_os = "android")]
const OBOE_SCRATCH_SAMPLES: usize = 16_384;

#[cfg(target_os = "android")]
struct OboeRenderer {
    jitter_manager: JitterBufferManager,
    packet_consumer: ringbuf::HeapCons<RawPacket>,
    volume: Arc<AtomicU32>,
    render_enabled: Arc<AtomicBool>,
    reset_requested: Arc<AtomicBool>,
    dither_state: u32,
    forced_silence_applied: bool,
}

#[cfg(target_os = "android")]
impl OboeRenderer {
    fn render(&mut self, out: &mut [f32]) {
        let vol = f32::from_bits(self.volume.load(Ordering::Relaxed));

        if self.reset_requested.swap(false, Ordering::AcqRel) {
            self.jitter_manager.reset();
            while self.packet_consumer.try_pop().is_some() {}
        }

        // This branch only covers callbacks already in flight while the control
        // thread is pausing the stream. A paused Oboe stream stops callbacks, so
        // it never feeds prolonged silence into OEM AudioTrack detectors.
        if !self.render_enabled.load(Ordering::Acquire) {
            while self.packet_consumer.try_pop().is_some() {}
            out.fill(0.0);
            return;
        }

        if is_output_silenced() {
            if !self.forced_silence_applied {
                self.forced_silence_applied = true;
                self.jitter_manager.reset();
            }
            while self.packet_consumer.try_pop().is_some() {}
            out.fill(0.0);
            return;
        }
        if self.forced_silence_applied {
            // Discard audio buffered while the gate was closed so reopening it
            // never replays stale speech in a burst.
            self.forced_silence_applied = false;
            self.jitter_manager.reset();
            while self.packet_consumer.try_pop().is_some() {}
        }

        self.jitter_manager
            .ingest_packets(&mut self.packet_consumer);
        self.jitter_manager.fill_output(out, vol);
        add_silence_dither(out, &mut self.dither_state);
    }
}

#[cfg(target_os = "android")]
pub struct OboeCallback {
    renderer: OboeRenderer,
    stream_error_tx: mpsc::Sender<StreamError>,
}

#[cfg(target_os = "android")]
impl AudioOutputCallback for OboeCallback {
    type FrameType = (f32, oboe::Stereo);

    fn on_audio_ready(
        &mut self,
        _stream: &mut dyn AudioOutputStreamSafe,
        audio_data: &mut [(f32, f32)],
    ) -> DataCallbackResult {
        let out = unsafe {
            std::slice::from_raw_parts_mut(
                audio_data.as_mut_ptr() as *mut f32,
                audio_data.len() * 2,
            )
        };
        self.renderer.render(out);
        DataCallbackResult::Continue
    }

    fn on_error_after_close(
        &mut self,
        _stream: &mut dyn AudioOutputStreamSafe,
        error: oboe::Error,
    ) {
        tracing::warn!(%error, "[Oboe] Playback route disconnected; reporting stream failure");
        let _ = self
            .stream_error_tx
            .try_send(StreamError::DeviceNotAvailable);
    }
}

/// Exclusive playback path. An MMAP NOIRQ endpoint is commonly PCM_16_BIT only,
/// and Oboe will not convert float for us — `QuirksManager::isConversionNeeded`
/// gates float→i16 output behind `shouldConvertFloatToI16ForOutputStreams()`, a
/// pre-L/Vivo device quirk. So the stream is opened as i16 and converted here.
#[cfg(target_os = "android")]
pub struct OboeCallbackI16 {
    renderer: OboeRenderer,
    scratch: Vec<f32>,
    stream_error_tx: mpsc::Sender<StreamError>,
}

#[cfg(target_os = "android")]
impl AudioOutputCallback for OboeCallbackI16 {
    type FrameType = (i16, oboe::Stereo);

    fn on_audio_ready(
        &mut self,
        _stream: &mut dyn AudioOutputStreamSafe,
        audio_data: &mut [(i16, i16)],
    ) -> DataCallbackResult {
        let out = unsafe {
            std::slice::from_raw_parts_mut(
                audio_data.as_mut_ptr() as *mut i16,
                audio_data.len() * 2,
            )
        };

        // One chunk in every realistic case; the loop only exists so an
        // oversized callback cannot allocate on the audio thread.
        let capacity = self.scratch.len();
        for chunk in out.chunks_mut(capacity) {
            let staging = &mut self.scratch[..chunk.len()];
            self.renderer.render(staging);
            for (dst, src) in chunk.iter_mut().zip(staging.iter()) {
                *dst = (src.clamp(-1.0, 1.0) * i16::MAX as f32) as i16;
            }
        }

        DataCallbackResult::Continue
    }

    fn on_error_after_close(
        &mut self,
        _stream: &mut dyn AudioOutputStreamSafe,
        error: oboe::Error,
    ) {
        tracing::warn!(%error, "[Oboe] Playback route disconnected; reporting stream failure");
        let _ = self
            .stream_error_tx
            .try_send(StreamError::DeviceNotAvailable);
    }
}

#[cfg(target_os = "android")]
fn log_opened_stream<S: AudioStreamBase>(stream: &S) {
    // Log the GRANTED stream params (not the requested ones). If the granted
    // sample rate is not 48000, Oboe is resampling internally — the prime suspect
    // for the reconnect-dependent buzz.
    tracing::info!(
        "[Oboe] Stream opened: granted_rate={}Hz, sharing={:?}, perf={:?}, \
         conv_quality={:?}, frames_per_callback={}, channels={:?}, format={:?}, requested_rate={}Hz",
        stream.get_sample_rate(),
        stream.get_sharing_mode(),
        stream.get_performance_mode(),
        stream.get_sample_rate_conversion_quality(),
        stream.get_frames_per_callback(),
        stream.get_channel_count(),
        stream.get_format(),
        OPUS_SAMPLE_RATE,
    );
}

/// Owns output-stream construction, lifecycle, and capability probing.
pub struct PlaybackOutput;

impl PlaybackOutput {
    #[cfg(not(target_os = "android"))]
    #[allow(clippy::too_many_arguments)] // session-scoped wiring: shared handles + network_link
    pub fn build(
        mut packet_consumer: ringbuf::HeapCons<RawPacket>,
        config_ref: Arc<std::sync::RwLock<JitterConfig>>,
        network_link: NetworkLink,
        render_enabled: Arc<AtomicBool>,
        reset_requested: Arc<AtomicBool>,
        volume: Arc<AtomicU32>,
        latency_metric: Arc<AtomicU32>,
        jitter_metric: Arc<AtomicU32>,
        target_metric: Arc<AtomicU32>,
        stream_error_tx: mpsc::Sender<StreamError>,
    ) -> Result<PlaybackStream, GemaCastError> {
        let decoder = create_opus_decoder().map_err(|e| AudioError::OpusInitFailed {
            direction: CodecDirection::Decoder,
            source: e,
        })?;
        let host = cpal::default_host();
        let device = host
            .default_output_device()
            .ok_or(AudioError::NoOutputDevice)?;

        if let Ok(desc) = device.description() {
            tracing::info!("[Playback] Output device: {}", desc.name());
        }

        let mut buffer_size = cpal::BufferSize::Default;

        if let Ok(mut supported_configs) = device.supported_output_configs()
            && let Some(config) = supported_configs.find(|c| {
                c.channels() == OPUS_CHANNELS
                    && c.min_sample_rate() <= OPUS_SAMPLE_RATE
                    && c.max_sample_rate() >= OPUS_SAMPLE_RATE
            })
        {
            match config.buffer_size() {
                cpal::SupportedBufferSize::Range { min, max } => {
                    let desired = OPUS_FRAME_SAMPLES as u32;
                    let clamped = desired.clamp(*min, *max);
                    tracing::info!(
                        "[Playback] Buffer size: requested={}, negotiated={} (range={}..{})",
                        desired,
                        clamped,
                        min,
                        max,
                    );
                    buffer_size = cpal::BufferSize::Fixed(clamped);
                }
                cpal::SupportedBufferSize::Unknown => {
                    tracing::info!("[Playback] Buffer size: using driver default (unknown range)");
                }
            }
        }

        let stream_config = cpal::StreamConfig {
            channels: OPUS_CHANNELS,
            sample_rate: OPUS_SAMPLE_RATE,
            buffer_size,
        };

        let mut jitter_manager = JitterBufferManager::new(
            decoder,
            latency_metric,
            jitter_metric,
            target_metric,
            config_ref,
            network_link,
        );
        device
            .build_output_stream(
                &stream_config,
                move |data: &mut [f32], _: &_| {
                    let vol = f32::from_bits(volume.load(Ordering::Relaxed));

                    if reset_requested.swap(false, Ordering::AcqRel) {
                        jitter_manager.reset();
                        while packet_consumer.try_pop().is_some() {}
                    }

                    if !render_enabled.load(Ordering::Acquire) {
                        while packet_consumer.try_pop().is_some() {}
                        data.fill(0.0);
                        return;
                    }

                    jitter_manager.ingest_packets(&mut packet_consumer);
                    jitter_manager.fill_output(data, vol);
                },
                move |e| {
                    let _ = stream_error_tx.blocking_send(e);
                },
                None,
            )
            .map_err(|e| {
                AudioError::BuildStreamFailed {
                    direction: StreamDirection::Output,
                    source: e,
                }
                .into()
            })
    }

    /// Build a cpal-based playback stream on Android as a fallback when Oboe fails.
    #[cfg(target_os = "android")]
    #[allow(clippy::too_many_arguments)] // session-scoped wiring: shared handles + network_link
    pub fn build_cpal_fallback(
        mut packet_consumer: ringbuf::HeapCons<RawPacket>,
        config_ref: Arc<std::sync::RwLock<JitterConfig>>,
        network_link: NetworkLink,
        render_enabled: Arc<AtomicBool>,
        reset_requested: Arc<AtomicBool>,
        volume: Arc<AtomicU32>,
        latency_metric: Arc<AtomicU32>,
        jitter_metric: Arc<AtomicU32>,
        target_metric: Arc<AtomicU32>,
        stream_error_tx: mpsc::Sender<StreamError>,
    ) -> Result<PlaybackStream, GemaCastError> {
        use cpal::traits::*;

        let decoder = create_opus_decoder().map_err(|e| AudioError::OpusInitFailed {
            direction: CodecDirection::Decoder,
            source: e,
        })?;

        let host = cpal::default_host();
        let device = host
            .default_output_device()
            .ok_or(AudioError::NoOutputDevice)?;

        let stream_config = cpal::StreamConfig {
            channels: 2,
            sample_rate: OPUS_SAMPLE_RATE,
            buffer_size: cpal::BufferSize::Default,
        };

        let mut jitter_manager = JitterBufferManager::new(
            decoder,
            latency_metric,
            jitter_metric,
            target_metric,
            config_ref,
            network_link,
        );
        let stream = {
            let mut dither_state = 0x9E37_79B9u32;
            let mut forced_silence_applied = false;
            device
                .build_output_stream(
                    &stream_config,
                    move |data: &mut [f32], _: &_| {
                        let vol = f32::from_bits(volume.load(Ordering::Relaxed));

                        if reset_requested.swap(false, Ordering::AcqRel) {
                            jitter_manager.reset();
                            while packet_consumer.try_pop().is_some() {}
                        }

                        if !render_enabled.load(Ordering::Acquire) {
                            while packet_consumer.try_pop().is_some() {}
                            data.fill(0.0);
                            return;
                        }
                        if is_output_silenced() {
                            if !forced_silence_applied {
                                forced_silence_applied = true;
                                jitter_manager.reset();
                            }
                            while packet_consumer.try_pop().is_some() {}
                            data.fill(0.0);
                            return;
                        }
                        if forced_silence_applied {
                            forced_silence_applied = false;
                            jitter_manager.reset();
                            while packet_consumer.try_pop().is_some() {}
                        }

                        jitter_manager.ingest_packets(&mut packet_consumer);
                        jitter_manager.fill_output(data, vol);
                        add_silence_dither(data, &mut dither_state);
                    },
                    move |e| {
                        tracing::warn!("cpal fallback playback stream error: {}", e);
                        let _ = stream_error_tx.blocking_send(e);
                    },
                    None,
                )
                .map_err(|e| AudioError::BuildStreamFailed {
                    direction: StreamDirection::Output,
                    source: e,
                })?
        };

        Ok(PlaybackStream::Cpal(stream))
    }

    /// Build a playback stream on Android. Tries Oboe first for lowest latency;
    /// if Oboe fails to open the stream, automatically falls back to cpal.
    #[cfg(target_os = "android")]
    #[allow(clippy::too_many_arguments)]
    pub fn build(
        packet_consumer: ringbuf::HeapCons<RawPacket>,
        config_ref: Arc<std::sync::RwLock<JitterConfig>>,
        network_link: NetworkLink,
        render_enabled: Arc<AtomicBool>,
        reset_requested: Arc<AtomicBool>,
        volume: Arc<AtomicU32>,
        latency_metric: Arc<AtomicU32>,
        jitter_metric: Arc<AtomicU32>,
        target_metric: Arc<AtomicU32>,
        exclusive_mode: bool,
        stream_error_tx: mpsc::Sender<StreamError>,
    ) -> Result<(PlaybackStream, bool), GemaCastError> {
        let decoder = create_opus_decoder().map_err(|e| AudioError::OpusInitFailed {
            direction: CodecDirection::Decoder,
            source: e,
        })?;

        let renderer = OboeRenderer {
            jitter_manager: JitterBufferManager::new(
                decoder,
                latency_metric.clone(),
                jitter_metric,
                target_metric,
                config_ref.clone(),
                network_link,
            ),
            packet_consumer,
            volume: volume.clone(),
            render_enabled: render_enabled.clone(),
            reset_requested: reset_requested.clone(),
            dither_state: 0x9E37_79B9,
            forced_silence_applied: false,
        };

        let base = AudioStreamBuilder::default()
            .set_direction::<oboe::Output>()
            .set_performance_mode(PerformanceMode::LowLatency);

        // Exclusive asks for an exact MMAP match: i16, stereo, 48 kHz, no conversion.
        // Any conversion request makes Oboe open a child stream and wrap it in a
        // FilterAudioStream, whose sharing mode reports what we asked for rather than
        // what the child was granted.
        let result = if exclusive_mode {
            base.set_sharing_mode(SharingMode::Exclusive)
                .set_format::<i16>()
                .set_channel_count::<oboe::Stereo>()
                .set_sample_rate(OPUS_SAMPLE_RATE as i32)
                .set_callback(OboeCallbackI16 {
                    renderer,
                    scratch: vec![0.0; OBOE_SCRATCH_SAMPLES],
                    stream_error_tx: stream_error_tx.clone(),
                })
                .open_stream()
                .map(|stream| {
                    log_opened_stream(&stream);
                    let granted = stream.get_sharing_mode() == SharingMode::Exclusive;
                    (PlaybackStream::OboeI16(stream), granted)
                })
        } else {
            base.set_sharing_mode(SharingMode::Shared)
                .set_format::<f32>()
                .set_channel_count::<oboe::Stereo>()
                .set_channel_conversion_allowed(true)
                .set_format_conversion_allowed(true)
                .set_sample_rate(OPUS_SAMPLE_RATE as i32)
                .set_sample_rate_conversion_quality(oboe::SampleRateConversionQuality::Fastest)
                .set_callback(OboeCallback {
                    renderer,
                    stream_error_tx,
                })
                .open_stream()
                .map(|stream| {
                    log_opened_stream(&stream);
                    let granted = stream.get_sharing_mode() == SharingMode::Exclusive;
                    (PlaybackStream::Oboe(stream), granted)
                })
        };

        result.map_err(|oboe_err| {
            tracing::warn!(
                "Oboe failed to open stream ({}), falling back to cpal",
                oboe_err
            );

            // The packet_consumer was moved into the callback (now dropped), so the
            // caller has to retry with a fresh ring buffer.
            AudioError::OboeStreamBuildFailed {
                direction: StreamDirection::Output,
                message: format!("{}", oboe_err),
            }
            .into()
        })
    }

    /// Frames the output stream requests per callback ("burst").
    ///
    /// Android Oboe only; `None` for the cpal paths (desktop, or the Android
    /// fallback) where the notion does not apply. A fast-path AAudio stream on
    /// a 48 kHz device reports 192 frames (4 ms); a stream that lost the fast
    /// path after pause→start reports 960 (20 ms) — see `PlaybackWorker`.
    pub fn frames_per_burst(stream: &mut PlaybackStream) -> Option<i32> {
        #[cfg(target_os = "android")]
        {
            match stream {
                PlaybackStream::Oboe(stream) => Some(stream.get_frames_per_burst()),
                PlaybackStream::OboeI16(stream) => Some(stream.get_frames_per_burst()),
                PlaybackStream::Cpal(_) => None,
            }
        }
        #[cfg(not(target_os = "android"))]
        {
            let _ = stream;
            None
        }
    }

    pub fn start(stream: &mut PlaybackStream) -> Result<(), GemaCastError> {
        #[cfg(not(target_os = "android"))]
        stream
            .play()
            .map_err(|source| AudioError::PlayStreamFailed {
                direction: StreamDirection::Output,
                source,
            })?;

        #[cfg(target_os = "android")]
        {
            macro_rules! start_oboe {
                ($stream:expr) => {{
                    let burst = $stream.get_frames_per_burst();
                    // Two bursts of capacity is the smallest size that still
                    // absorbs a scheduling hiccup without an underrun. With an
                    // MMAP/exclusive stream the capacity is fixed by hardware and
                    // this call is refused — logging the *granted* value is the
                    // only way to know which of the two happened.
                    let requested = burst * 2;
                    let applied = $stream.set_buffer_size_in_frames(requested);
                    let (set_ok, applied_frames) = match applied {
                        Ok(frames) => (true, frames),
                        Err(_) => (false, -1),
                    };
                    let granted = $stream.get_buffer_size_in_frames();
                    let rate = $stream.get_sample_rate().max(1) as f64;
                    let callback = $stream.get_frames_per_callback();
                    tracing::info!(
                        "[Oboe] Output buffer: burst={} frames ({}ms), requested={}, \
                         set_ok={}, applied={}, granted={} frames (~{}ms), \
                         frames_per_callback={}, latency_estimate={}ms",
                        burst,
                        burst as f64 * 1000.0 / rate,
                        requested,
                        set_ok,
                        applied_frames,
                        granted,
                        granted as f64 * 1000.0 / rate,
                        callback,
                        (granted as f64 + callback as f64) * 1000.0 / rate,
                    );
                    $stream
                        .start()
                        .map_err(|e| AudioError::OboeStreamStartFailed {
                            direction: StreamDirection::Output,
                            message: format!("{}", e),
                        })?;
                }};
            }

            match stream {
                PlaybackStream::Oboe(stream) => start_oboe!(stream),
                PlaybackStream::OboeI16(stream) => start_oboe!(stream),
                PlaybackStream::Cpal(stream) => {
                    use cpal::traits::StreamTrait;
                    stream
                        .play()
                        .map_err(|source| AudioError::PlayStreamFailed {
                            direction: StreamDirection::Output,
                            source,
                        })?;
                }
            }
        }

        Ok(())
    }

    pub fn pause(stream: &mut PlaybackStream) -> Result<(), GemaCastError> {
        #[cfg(not(target_os = "android"))]
        stream
            .pause()
            .map_err(|source| AudioError::PauseStreamFailed {
                direction: StreamDirection::Output,
                source,
            })?;

        #[cfg(target_os = "android")]
        {
            use oboe::AudioOutputStream;

            macro_rules! pause_and_flush_oboe {
                ($stream:expr) => {{
                    $stream
                        .pause()
                        .map_err(|e| AudioError::OboeStreamControlFailed {
                            action: "pause",
                            direction: StreamDirection::Output,
                            message: format!("{}", e),
                        })?;
                    $stream
                        .flush()
                        .map_err(|e| AudioError::OboeStreamControlFailed {
                            action: "flush",
                            direction: StreamDirection::Output,
                            message: format!("{}", e),
                        })?;
                }};
            }

            match stream {
                PlaybackStream::Oboe(stream) => pause_and_flush_oboe!(stream),
                PlaybackStream::OboeI16(stream) => pause_and_flush_oboe!(stream),
                PlaybackStream::Cpal(stream) => {
                    use cpal::traits::StreamTrait;
                    stream
                        .pause()
                        .map_err(|source| AudioError::PauseStreamFailed {
                            direction: StreamDirection::Output,
                            source,
                        })?;
                }
            }
        }

        Ok(())
    }

    /// Return the granted Android output queue depth in milliseconds.
    ///
    /// This is the Oboe stream's configured queue, not the final DAC or Bluetooth
    /// latency. CPAL fallback does not expose a comparable granted queue here.
    #[cfg(target_os = "android")]
    pub fn output_buffer_ms(stream: &PlaybackStream) -> Option<f32> {
        let (frames, sample_rate) = match stream {
            PlaybackStream::Oboe(stream) => {
                (stream.get_buffer_size_in_frames(), stream.get_sample_rate())
            }
            PlaybackStream::OboeI16(stream) => {
                (stream.get_buffer_size_in_frames(), stream.get_sample_rate())
            }
            PlaybackStream::Cpal(_) => return None,
        };

        if frames <= 0 || sample_rate <= 0 {
            return None;
        }

        Some(frames as f32 * 1_000.0 / sample_rate as f32)
    }

    /// Probe whether the device supports Oboe exclusive audio mode by opening a
    /// throwaway stream. Returns `true` if the granted sharing mode is Exclusive.
    #[cfg(target_os = "android")]
    pub fn supports_exclusive_mode() -> bool {
        use oboe::{
            AudioOutputCallback, AudioOutputStreamSafe, AudioStreamBase, AudioStreamBuilder,
            DataCallbackResult, PerformanceMode, SharingMode,
        };

        struct SilentProbe;
        impl AudioOutputCallback for SilentProbe {
            type FrameType = (i16, oboe::Stereo);
            fn on_audio_ready(
                &mut self,
                _stream: &mut dyn AudioOutputStreamSafe,
                data: &mut [(i16, i16)],
            ) -> DataCallbackResult {
                data.fill((0, 0));
                DataCallbackResult::Stop
            }
        }

        // Must request exactly what the exclusive path in `PlaybackOutput::build`
        // requests. A failed exclusive open is silently retried as shared, so any
        // mismatch here reads back as "the device does not support it".
        let builder = AudioStreamBuilder::default()
            .set_direction::<oboe::Output>()
            .set_performance_mode(PerformanceMode::LowLatency)
            .set_sharing_mode(SharingMode::Exclusive)
            .set_format::<i16>()
            .set_channel_count::<oboe::Stereo>()
            .set_sample_rate(OPUS_SAMPLE_RATE as i32)
            .set_callback(SilentProbe);

        let granted = match builder.open_stream() {
            Ok(stream) => {
                let granted = stream.get_sharing_mode() == SharingMode::Exclusive;
                tracing::info!(
                    "[Oboe] exclusive probe: granted={}, sharing={:?}, format={:?}, rate={}Hz",
                    granted,
                    stream.get_sharing_mode(),
                    stream.get_format(),
                    stream.get_sample_rate(),
                );
                granted
            }
            Err(e) => {
                tracing::warn!("[Oboe] exclusive probe failed: {}", e);
                false
            }
        };

        // The probe stream above is dropped (closed) before this one opens.
        // Android's own low-latency checklist asks apps to declare
        // AAUDIO_USAGE_GAME; some OEM audio policies gate their ultra-low-
        // latency route on attributes, so record whether declaring Game usage
        // alone changes the grant. Diagnostic only — the answer goes to the
        // log, the return value stays the default-usage result.
        let game_builder = AudioStreamBuilder::default()
            .set_direction::<oboe::Output>()
            .set_performance_mode(PerformanceMode::LowLatency)
            .set_sharing_mode(SharingMode::Exclusive)
            .set_usage(oboe::Usage::Game)
            .set_format::<i16>()
            .set_channel_count::<oboe::Stereo>()
            .set_sample_rate(OPUS_SAMPLE_RATE as i32)
            .set_callback(SilentProbe);
        match game_builder.open_stream() {
            Ok(stream) => {
                tracing::info!(
                    "[Oboe] exclusive probe (usage=Game): granted={}, sharing={:?}, format={:?}, rate={}Hz",
                    stream.get_sharing_mode() == SharingMode::Exclusive,
                    stream.get_sharing_mode(),
                    stream.get_format(),
                    stream.get_sample_rate(),
                );
            }
            Err(e) => tracing::warn!("[Oboe] exclusive probe (usage=Game) failed: {}", e),
        }
        granted
    }

    #[cfg(not(target_os = "android"))]
    pub fn supports_exclusive_mode() -> bool {
        false
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn silence_dither_keeps_pc_silence_non_zero_and_inaudible() {
        let mut state = 0x9E37_79B9u32;
        let mut out = vec![0.0f32; 384];
        add_silence_dither(&mut out, &mut state);
        let peak = out.iter().fold(0.0f32, |m, &s| m.max(s.abs()));
        assert!(
            peak > 0.0,
            "dither must prevent HyperOS zero-data detection"
        );
        assert!(
            peak <= SILENCE_DITHER_PEAK,
            "dither must stay inaudibly low"
        );
        assert!(out.iter().any(|&s| s > 0.0) && out.iter().any(|&s| s < 0.0));
    }

    #[test]
    fn silence_dither_leaves_real_audio_untouched() {
        let mut state = 0x9E37_79B9u32;
        let mut out = vec![0.0f32; 384];
        out[7] = 0.01;
        let original = out.clone();
        add_silence_dither(&mut out, &mut state);
        assert_eq!(out, original);
    }
}
