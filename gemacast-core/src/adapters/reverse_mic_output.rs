//! Windows playback bridge for Android microphone audio.
//!
//! Audio is rendered to the VB-Audio Virtual Cable playback endpoint. Windows
//! applications can then select the matching "CABLE Output" recording endpoint
//! as their microphone input.

use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
use ringbuf::traits::*;
use ringbuf::{HeapProd, HeapRb};
use std::sync::{
    Arc,
    atomic::{AtomicBool, Ordering},
};

const SAMPLE_RATE: u32 = 48_000;
const CHANNELS: u16 = 2;
const RING_CAPACITY: usize = SAMPLE_RATE as usize * CHANNELS as usize * 60 / 1_000;

pub struct ReverseMicOutput {
    _stream: cpal::Stream,
    producer: HeapProd<f32>,
    failed: Arc<AtomicBool>,
}

impl ReverseMicOutput {
    pub fn start() -> Result<Self, String> {
        let host = cpal::default_host();
        let device = host
            .output_devices()
            .map_err(|error| format!("Could not enumerate audio output devices: {error}"))?
            .find(|device| {
                device
                    .description()
                    .map(|description| {
                        description
                            .name()
                            .to_ascii_lowercase()
                            .contains("cable input")
                    })
                    .unwrap_or(false)
            })
            .ok_or_else(|| {
                "VB-Audio Virtual Cable is not installed or its CABLE Input endpoint is unavailable"
                    .to_string()
            })?;

        let supported = device
            .default_output_config()
            .map_err(|error| format!("Could not query CABLE Input format: {error}"))?;
        if supported.sample_rate() != SAMPLE_RATE || supported.channels() != CHANNELS {
            return Err(format!(
                "CABLE Input must be configured for 48 kHz stereo (current: {} Hz, {} channels)",
                supported.sample_rate(),
                supported.channels()
            ));
        }

        let config: cpal::StreamConfig = supported.clone().into();
        let ring = HeapRb::<f32>::new(RING_CAPACITY);
        let (producer, mut consumer) = ring.split();
        let failed = Arc::new(AtomicBool::new(false));
        let failed_cb = Arc::clone(&failed);
        let on_error = move |error| {
            failed_cb.store(true, Ordering::Release);
            tracing::warn!("[ReverseMic] CABLE Input stream error: {error}");
        };

        let stream = match supported.sample_format() {
            cpal::SampleFormat::F32 => device.build_output_stream(
                &config,
                move |output: &mut [f32], _| {
                    let read = consumer.pop_slice(output);
                    output[read..].fill(0.0);
                },
                on_error,
                None,
            ),
            cpal::SampleFormat::I16 => device.build_output_stream(
                &config,
                move |output: &mut [i16], _| {
                    for sample in output.iter_mut() {
                        *sample = consumer
                            .try_pop()
                            .map(|value| (value.clamp(-1.0, 1.0) * i16::MAX as f32) as i16)
                            .unwrap_or(0);
                    }
                },
                on_error,
                None,
            ),
            cpal::SampleFormat::U16 => device.build_output_stream(
                &config,
                move |output: &mut [u16], _| {
                    for sample in output.iter_mut() {
                        *sample = consumer
                            .try_pop()
                            .map(|value| {
                                ((value.clamp(-1.0, 1.0) * 0.5 + 0.5) * u16::MAX as f32) as u16
                            })
                            .unwrap_or(u16::MAX / 2);
                    }
                },
                on_error,
                None,
            ),
            format => {
                return Err(format!("Unsupported CABLE Input sample format: {format:?}"));
            }
        }
        .map_err(|error| format!("Could not open CABLE Input render stream: {error}"))?;

        stream
            .play()
            .map_err(|error| format!("Could not start CABLE Input render stream: {error}"))?;

        tracing::info!(
            sample_rate = SAMPLE_RATE,
            channels = CHANNELS,
            "Android microphone output connected to VB-Audio Virtual Cable"
        );

        Ok(Self {
            _stream: stream,
            producer,
            failed,
        })
    }

    /// False once Windows has torn down the CABLE Input stream (for example
    /// after the audio endpoint service restarts or the device is refreshed).
    pub fn is_healthy(&self) -> bool {
        !self.failed.load(Ordering::Acquire)
    }

    /// Push one mono PCM16 frame, duplicating it to the virtual cable's stereo input.
    /// Returns false when the bounded queue is full; old audio is never allowed to
    /// accumulate without limit.
    pub fn push_mono_pcm16(&mut self, samples: &[i16]) -> bool {
        if samples.len() > SAMPLE_RATE as usize / 25 {
            return false;
        }

        let mut interleaved = [0.0_f32; (SAMPLE_RATE as usize / 25) * 2];
        let output = &mut interleaved[..samples.len() * 2];
        for (index, sample) in samples.iter().enumerate() {
            let value = *sample as f32 / 32768.0;
            output[index * 2] = value;
            output[index * 2 + 1] = value;
        }

        if self.producer.vacant_len() < output.len() {
            return false;
        }
        self.producer.push_slice(output) == output.len()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ring_buffer_holds_sixty_ms_of_stereo_audio() {
        assert_eq!(RING_CAPACITY, 48_000 / 1_000 * 60 * 2);
    }

    #[test]
    #[ignore = "requires VB-Audio Virtual Cable installed on the test machine"]
    fn vb_cable_endpoint_accepts_a_20ms_frame() {
        let mut output = ReverseMicOutput::start().expect("CABLE Input endpoint must open");
        let frame = [0_i16; 960];
        assert!(output.push_mono_pcm16(&frame));
        std::thread::sleep(std::time::Duration::from_millis(80));
        assert!(output.push_mono_pcm16(&frame));
    }
}
