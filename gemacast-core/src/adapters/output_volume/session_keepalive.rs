//! Windows render-session keepalive.
//!
//! A CPAL output stream that emits near-silence keeps a real render session
//! associated with the Audio-Go process. This makes Audio-Go visible in the
//! Windows Volume Mixer and gives the app a per-process session whose volume can
//! be observed separately from the system endpoint volume. The stream is
//! recreated when the default output device changes or the backend errors.
//!
//! The filler is deliberately **not** digital zero. Windows, the audio engine
//! and third-party APOs are all free to detect an all-zero stream and take the
//! low-power path for that endpoint; once that happens WASAPI loopback stops
//! delivering packets, the capture task falls back to its own injected silence,
//! and the first real sound after a quiet stretch loses its attack while the
//! endpoint wakes up. A ±1 LSB dither is inaudible (−120 dBFS on float, −90 dBFS
//! on 16-bit) but is unambiguously a signal, so the endpoint never idles. This is
//! the same job the standalone `AudioKeepAlive` helper did, done inside the app.

use std::{
    sync::mpsc::{self, Receiver, RecvTimeoutError, Sender},
    thread::{self, JoinHandle},
    time::Duration,
};

use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};

const RETRY_INTERVAL: Duration = Duration::from_secs(2);

enum KeepaliveEvent {
    Shutdown,
    StreamError,
}

/// Maintains a low-level render session in a dedicated worker for the app lifetime.
pub struct SessionKeepalive {
    events: Sender<KeepaliveEvent>,
    worker: Option<JoinHandle<()>>,
}

impl SessionKeepalive {
    /// Start the worker. Missing devices and stream failures are retried silently;
    /// they never prevent the main application from starting.
    pub fn start() -> Result<Self, String> {
        let (events, receiver) = mpsc::channel();
        let worker_events = events.clone();
        let worker = thread::Builder::new()
            .name("Audio-Go render-session keepalive".to_string())
            .spawn(move || run_keepalive_worker(receiver, worker_events))
            .map_err(|error| format!("Could not start render-session keepalive worker: {error}"))?;

        Ok(Self {
            events,
            worker: Some(worker),
        })
    }
}

impl Drop for SessionKeepalive {
    fn drop(&mut self) {
        let _ = self.events.send(KeepaliveEvent::Shutdown);
        if let Some(worker) = self.worker.take()
            && worker.join().is_err()
        {
            tracing::warn!("Audio-Go render-session keepalive worker panicked");
        }
    }
}

fn run_keepalive_worker(receiver: Receiver<KeepaliveEvent>, events: Sender<KeepaliveEvent>) {
    let host = cpal::default_host();
    let mut active: Option<(cpal::DeviceId, cpal::Stream)> = None;

    loop {
        let default_device = host.default_output_device();
        // Use CPAL's stable endpoint identity rather than the friendly name. Two
        // physical endpoints may have the same display name but still need distinct
        // render sessions when Windows changes the default output.
        let default_device_id = default_device.as_ref().and_then(|device| device.id().ok());
        let device_changed = default_output_device_changed(
            active.as_ref().map(|(device_id, _)| device_id),
            default_device_id.as_ref(),
        );

        if device_changed {
            // Drop the old stream before opening the new default endpoint.
            active = None;
        }

        if active.is_none()
            && let (Some(device), Some(device_id)) = (default_device, default_device_id)
        {
            let name = device
                .description()
                .ok()
                .map(|description| description.name().to_owned())
                .unwrap_or_else(|| "default output".to_owned());

            match build_keepalive_stream(&device, events.clone()) {
                Ok(stream) => match stream.play() {
                    Ok(()) => {
                        tracing::info!(device = %name, "Started inaudible Audio-Go render-session keepalive");
                        active = Some((device_id, stream));
                    }
                    Err(error) => {
                        tracing::debug!(%error, device = %name, "Could not start render-session keepalive; retrying");
                    }
                },
                Err(error) => {
                    tracing::debug!(%error, device = %name, "Could not create render-session keepalive; retrying");
                }
            }
        }

        match receiver.recv_timeout(RETRY_INTERVAL) {
            Ok(KeepaliveEvent::Shutdown) | Err(RecvTimeoutError::Disconnected) => break,
            Ok(KeepaliveEvent::StreamError) => {
                tracing::debug!("Audio-Go render-session stream failed; recreating it");
                active = None;
            }
            Err(RecvTimeoutError::Timeout) => {}
        }
    }
}

fn default_output_device_changed<T: PartialEq>(
    active_id: Option<&T>,
    default_id: Option<&T>,
) -> bool {
    match (active_id, default_id) {
        (Some(active_id), Some(default_id)) => active_id != default_id,
        (Some(_), None) => true,
        (None, Some(_)) => true,
        (None, None) => false,
    }
}

/// ±1 LSB of a 24-bit mantissa in f32 terms: −144 dBFS through the float path,
/// i.e. far below the noise floor of any converter, but non-zero.
const F32_DITHER_STEP: f32 = 1.0 / 16_777_216.0;

/// xorshift32 producing the sign of the dither sample. Deterministic and cheap,
/// because this runs on the render callback.
struct Dither {
    state: u32,
}

impl Dither {
    fn new() -> Self {
        // Any non-zero seed works; the constant keeps runs reproducible.
        Self { state: 0x9E37_79B9 }
    }

    /// −1 or +1.
    fn next_sign(&mut self) -> i32 {
        self.state ^= self.state << 13;
        self.state ^= self.state >> 17;
        self.state ^= self.state << 5;
        if self.state & 1 == 0 { -1 } else { 1 }
    }
}

fn build_keepalive_stream(
    device: &cpal::Device,
    events: Sender<KeepaliveEvent>,
) -> Result<cpal::Stream, String> {
    let supported = device
        .default_output_config()
        .map_err(|error| format!("Could not query default render format: {error}"))?;
    let config: cpal::StreamConfig = supported.clone().into();

    let stream_error = move |error| {
        tracing::warn!("[AudioSession] Render stream error: {error}");
        let _ = events.send(KeepaliveEvent::StreamError);
    };

    macro_rules! build_zero_stream {
        ($sample:ty) => {
            device.build_output_stream(
                &config,
                move |output: &mut [$sample], _| fill_silence(output),
                stream_error,
                Some(Duration::from_millis(100)),
            )
        };
    }
    macro_rules! build_f32_dither_stream {
        () => {{
            let mut dither = Dither::new();
            device.build_output_stream(
                &config,
                move |output: &mut [f32], _| fill_f32_dither(output, &mut dither),
                stream_error,
                Some(Duration::from_millis(100)),
            )
        }};
    }
    macro_rules! build_i16_dither_stream {
        () => {{
            let mut dither = Dither::new();
            device.build_output_stream(
                &config,
                move |output: &mut [i16], _| fill_i16_dither(output, &mut dither),
                stream_error,
                Some(Duration::from_millis(100)),
            )
        }};
    }
    macro_rules! build_unsigned_silence_stream {
        ($sample:ty, $midpoint:expr) => {{
            let midpoint: $sample = $midpoint;
            device.build_output_stream(
                &config,
                move |output: &mut [$sample], _| fill_unsigned_silence(output, midpoint),
                stream_error,
                Some(Duration::from_millis(100)),
            )
        }};
    }

    let stream = match supported.sample_format() {
        // The two formats that actually carry Windows mix output get the dither
        // that keeps the endpoint awake; everything else keeps the plain zero.
        cpal::SampleFormat::F32 => build_f32_dither_stream!(),
        cpal::SampleFormat::I16 => build_i16_dither_stream!(),
        cpal::SampleFormat::F64 => build_zero_stream!(f64),
        cpal::SampleFormat::I8 => build_zero_stream!(i8),
        cpal::SampleFormat::I24 => build_zero_stream!(cpal::I24),
        cpal::SampleFormat::I32 => build_zero_stream!(i32),
        cpal::SampleFormat::I64 => build_zero_stream!(i64),
        cpal::SampleFormat::U8 => build_unsigned_silence_stream!(u8, 1u8 << 7),
        cpal::SampleFormat::U16 => build_unsigned_silence_stream!(u16, 1u16 << 15),
        cpal::SampleFormat::U24 => {
            build_unsigned_silence_stream!(
                cpal::U24,
                cpal::U24::new(1_i32 << 23).expect("midpoint is a valid U24 sample")
            )
        }
        cpal::SampleFormat::U32 => build_unsigned_silence_stream!(u32, 1u32 << 31),
        cpal::SampleFormat::U64 => build_unsigned_silence_stream!(u64, 1u64 << 63),
        format => {
            return Err(format!(
                "Unsupported default render sample format: {format:?}"
            ));
        }
    }
    .map_err(|error| format!("Could not create Audio-Go render session: {error}"))?;

    Ok(stream)
}

fn fill_silence<T: Copy + Default>(output: &mut [T]) {
    output.fill(T::default());
}

/// ±1 LSB, never zero: keeps the endpoint out of its silent/low-power state.
fn fill_f32_dither(output: &mut [f32], dither: &mut Dither) {
    for sample in output.iter_mut() {
        *sample = dither.next_sign() as f32 * F32_DITHER_STEP;
    }
}

fn fill_i16_dither(output: &mut [i16], dither: &mut Dither) {
    for sample in output.iter_mut() {
        *sample = dither.next_sign() as i16;
    }
}

fn fill_unsigned_silence<T: Copy>(output: &mut [T], midpoint: T) {
    output.fill(midpoint);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn f32_keepalive_dither_is_never_digital_zero_and_stays_at_one_lsb() {
        let mut output = vec![0.0_f32; 512];
        let mut dither = Dither::new();
        fill_f32_dither(&mut output, &mut dither);
        // Never zero: an all-zero buffer is exactly what lets the endpoint idle.
        assert!(output.iter().all(|sample| *sample != 0.0));
        assert!(output.iter().all(|sample| sample.abs() <= F32_DITHER_STEP));
        // Alternating sign, not a DC offset.
        assert!(output.iter().any(|sample| *sample > 0.0));
        assert!(output.iter().any(|sample| *sample < 0.0));
    }

    #[test]
    fn i16_keepalive_dither_stays_within_one_lsb() {
        let mut output = vec![0_i16; 512];
        let mut dither = Dither::new();
        fill_i16_dither(&mut output, &mut dither);
        assert!(output.iter().all(|sample| *sample == 1 || *sample == -1));
        assert!(output.contains(&1));
        assert!(output.contains(&-1));
    }

    #[test]
    fn signed_integer_and_float_keepalive_formats_write_digital_zero() {
        let mut f32_samples = vec![1.0_f32; 16];
        let mut f64_samples = vec![1.0_f64; 16];
        let mut i8_samples = vec![i8::MAX; 16];
        let mut i16_samples = vec![i16::MAX; 16];
        let mut i24_samples = vec![cpal::I24::new(1).unwrap(); 16];
        let mut i32_samples = vec![i32::MAX; 16];
        let mut i64_samples = vec![i64::MAX; 16];

        fill_silence(&mut f32_samples);
        fill_silence(&mut f64_samples);
        fill_silence(&mut i8_samples);
        fill_silence(&mut i16_samples);
        fill_silence(&mut i24_samples);
        fill_silence(&mut i32_samples);
        fill_silence(&mut i64_samples);

        assert!(f32_samples.iter().all(|sample| *sample == 0.0));
        assert!(f64_samples.iter().all(|sample| *sample == 0.0));
        assert!(i8_samples.iter().all(|sample| *sample == 0));
        assert!(i16_samples.iter().all(|sample| *sample == 0));
        assert!(i24_samples.iter().all(|sample| sample.inner() == 0));
        assert!(i32_samples.iter().all(|sample| *sample == 0));
        assert!(i64_samples.iter().all(|sample| *sample == 0));
    }

    #[test]
    fn unsigned_integer_keepalive_formats_write_their_exact_midpoint_silence() {
        let mut u8_samples = vec![u8::MAX; 16];
        let mut u16_samples = vec![u16::MAX; 16];
        let mut u24_samples = vec![cpal::U24::new(1).unwrap(); 16];
        let mut u32_samples = vec![u32::MAX; 16];
        let mut u64_samples = vec![u64::MAX; 16];

        fill_unsigned_silence(&mut u8_samples, 1u8 << 7);
        fill_unsigned_silence(&mut u16_samples, 1u16 << 15);
        fill_unsigned_silence(
            &mut u24_samples,
            cpal::U24::new(1_i32 << 23).expect("midpoint is a valid U24 sample"),
        );
        fill_unsigned_silence(&mut u32_samples, 1u32 << 31);
        fill_unsigned_silence(&mut u64_samples, 1u64 << 63);

        assert!(u8_samples.iter().all(|sample| *sample == 128));
        assert!(u16_samples.iter().all(|sample| *sample == 32_768));
        assert!(u24_samples.iter().all(|sample| sample.inner() == 1 << 23));
        assert!(u32_samples.iter().all(|sample| *sample == 1u32 << 31));
        assert!(u64_samples.iter().all(|sample| *sample == 1u64 << 63));
    }

    #[test]
    fn keepalive_rebuilds_when_default_endpoint_id_changes() {
        let active_id = "wasapi:endpoint-a";
        let replacement_id = "wasapi:endpoint-b";
        assert!(default_output_device_changed(
            Some(&active_id),
            Some(&replacement_id)
        ));
    }

    #[test]
    fn keepalive_does_not_rebuild_for_the_same_default_endpoint_id() {
        let active_id = "wasapi:endpoint-a";
        let default_id = "wasapi:endpoint-a";
        assert!(!default_output_device_changed(
            Some(&active_id),
            Some(&default_id)
        ));
    }

    #[test]
    fn keepalive_rebuilds_when_default_endpoint_identity_is_unavailable() {
        let active_id = "wasapi:endpoint-a";
        assert!(default_output_device_changed(Some(&active_id), None));
    }
}
