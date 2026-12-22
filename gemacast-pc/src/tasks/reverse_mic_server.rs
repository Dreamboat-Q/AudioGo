//! Receives Android microphone PCM and renders it into the Windows virtual cable.
//!
//! The CABLE Input render stream is opened once and kept alive for the whole
//! server lifetime. When the phone yields the microphone to a local app and
//! closes its TCP connection, the render stream stays open and outputs silence;
//! when the phone reconnects, audio resumes into the same Windows endpoint
//! without any device change in the app that is using the virtual microphone.

use gemacast_core::adapters::reverse_mic_output::ReverseMicOutput;
use std::sync::{Arc, Mutex};
use tokio::io::AsyncReadExt;
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::oneshot;
use tokio::task::{JoinHandle, JoinSet};

const LISTEN_ADDR: &str = "0.0.0.0:17878";
const SAMPLES_PER_FRAME: usize = 960; // 20 ms at 48 kHz
const FRAME_BYTES: usize = SAMPLES_PER_FRAME * 2;

type SharedOutput = Arc<Mutex<Option<ReverseMicOutput>>>;

pub fn spawn(set: &mut JoinSet<()>) {
    set.spawn(async {
        if let Err(error) = run().await {
            tracing::error!("[ReverseMic] Server stopped: {error}");
        }
    });
}

async fn run() -> Result<(), String> {
    let listener = TcpListener::bind(LISTEN_ADDR).await.map_err(|error| {
        format!("Could not bind reverse microphone port {LISTEN_ADDR}: {error}")
    })?;
    tracing::info!("[ReverseMic] Listening on {LISTEN_ADDR}");

    // Keep the virtual-cable output stream alive across phone disconnects and
    // reconnects (for example while the phone yields to a call or voice input).
    let output: SharedOutput = Arc::new(Mutex::new(None));

    // A newly accepted phone connection supersedes the previous one, even when
    // its old TCP socket is half-open after Wi-Fi loss and read_exact() would
    // otherwise never return.
    let mut active_client: Option<(oneshot::Sender<()>, JoinHandle<()>)> = None;

    loop {
        let (socket, peer) = listener
            .accept()
            .await
            .map_err(|error| format!("Reverse microphone accept failed: {error}"))?;
        socket
            .set_nodelay(true)
            .map_err(|error| format!("Could not enable TCP_NODELAY: {error}"))?;

        if let Some((cancel, mut task)) = active_client.take() {
            let _ = cancel.send(());
            let _ = (&mut task).await;
        }

        ensure_output(&output);
        tracing::info!("[ReverseMic] Android microphone connected: {peer}");
        let (cancel_tx, cancel_rx) = oneshot::channel();
        let shared_output = Arc::clone(&output);
        active_client = Some((
            cancel_tx,
            tokio::spawn(async move {
                handle_client(socket, peer, cancel_rx, shared_output).await;
            }),
        ));
    }
}

fn ensure_output(output: &SharedOutput) {
    let mut guard = output
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner());
    if guard.is_some() {
        return;
    }
    match ReverseMicOutput::start() {
        Ok(stream) => *guard = Some(stream),
        Err(error) => {
            tracing::warn!("[ReverseMic] Cannot open virtual microphone output: {error}");
        }
    }
}

async fn handle_client(
    mut socket: TcpStream,
    peer: std::net::SocketAddr,
    mut cancel: oneshot::Receiver<()>,
    output: SharedOutput,
) {
    let mut bytes = [0_u8; FRAME_BYTES];
    let mut pcm = [0_i16; SAMPLES_PER_FRAME];
    let mut dropped_frames = 0_u64;

    loop {
        let read_result = tokio::select! {
            _ = &mut cancel => {
                tracing::info!("[ReverseMic] Replacing previous microphone connection ({peer})");
                break;
            }
            result = socket.read_exact(&mut bytes) => result,
        };

        if let Err(error) = read_result {
            tracing::info!(
                "[ReverseMic] Android microphone disconnected ({peer}): {error}; virtual microphone stays open with silence"
            );
            break;
        }

        if !decode_pcm16_le(&bytes, &mut pcm) {
            tracing::warn!("[ReverseMic] Received a malformed PCM frame");
            continue;
        }

        let push_result = {
            let mut guard = output
                .lock()
                .unwrap_or_else(|poisoned| poisoned.into_inner());
            match guard.as_mut() {
                Some(stream) => stream.push_mono_pcm16(&pcm),
                None => false,
            }
        };
        if !push_result {
            dropped_frames += 1;
            if dropped_frames == 1 || dropped_frames % 100 == 0 {
                tracing::warn!(
                    dropped_frames,
                    "[ReverseMic] Virtual microphone queue full or unavailable; dropping newest frame"
                );
            }
        }
    }
}

fn decode_pcm16_le(bytes: &[u8], samples: &mut [i16]) -> bool {
    if bytes.len() != samples.len() * 2 {
        return false;
    }
    for (sample, pair) in samples.iter_mut().zip(bytes.chunks_exact(2)) {
        *sample = i16::from_le_bytes([pair[0], pair[1]]);
    }
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn decodes_signed_pcm16_little_endian_samples() {
        let bytes = [0x00, 0x80, 0x00, 0x00, 0xff, 0x7f];
        let mut samples = [0_i16; 3];
        assert!(decode_pcm16_le(&bytes, &mut samples));
        assert_eq!(samples, [i16::MIN, 0, i16::MAX]);
    }

    #[test]
    fn rejects_frames_with_a_wrong_byte_count() {
        let mut samples = [0_i16; 2];
        assert!(!decode_pcm16_le(&[0, 1, 2], &mut samples));
    }
}