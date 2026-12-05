//! Windows render-session keepalive.
//!
//! A CPAL output stream that emits only format-correct digital silence keeps a
//! real render session associated with the Audio-Go process. This makes Audio-Go
//! visible in the Windows Volume Mixer and gives the app a per-process session
//! whose volume can be observed separately from the system endpoint volume. The
//! stream is recreated when the default output device changes or the backend errors.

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

    let stream = match supported.sample_format() {
        cpal::SampleFormat::F32 => device.build_output_stream(
            &config,
            move |output: &mut [f32], _| fill_silence(output),
            stream_error,
            Some(Duration::from_millis(100)),
        ),
        cpal::SampleFormat::I16 => device.build_output_stream(
            &config,
            move |output: &mut [i16], _| fill_silence_i16(output),
            stream_error,
            Some(Duration::from_millis(100)),
        ),
        cpal::SampleFormat::U16 => device.build_output_stream(
            &config,
            move |output: &mut [u16], _| fill_silence_u16(output),
            stream_error,
            Some(Duration::from_millis(100)),
        ),
        format => {
            return Err(format!(
                "Unsupported default render sample format: {format:?}"
            ));
        }
    }
    .map_err(|error| format!("Could not create Audio-Go render session: {error}"))?;

    Ok(stream)
}

fn fill_silence(output: &mut [f32]) {
    output.fill(0.0);
}

fn fill_silence_i16(output: &mut [i16]) {
    output.fill(0);
}

fn fill_silence_u16(output: &mut [u16]) {
    output.fill(1u16 << 15);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn f32_keepalive_writes_digital_silence() {
        let mut samples = vec![1.0; 960];
        fill_silence(&mut samples);
        assert!(samples.iter().all(|sample| *sample == 0.0));
    }

    #[test]
    fn i16_keepalive_writes_digital_silence() {
        let mut samples = vec![i16::MAX; 960];
        fill_silence_i16(&mut samples);
        assert!(samples.iter().all(|sample| *sample == 0));
    }

    #[test]
    fn u16_keepalive_writes_exact_digital_silence() {
        let mut samples = vec![u16::MAX; 960];
        fill_silence_u16(&mut samples);
        assert!(samples.iter().all(|sample| *sample == 32_768));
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
