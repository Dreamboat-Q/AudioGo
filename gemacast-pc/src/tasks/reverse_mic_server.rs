//! Receives Android microphone PCM and renders it into the Windows virtual cable.
//!
//! The CABLE Input render stream is opened once and kept alive for the whole
//! server lifetime. When the phone yields the microphone to a local app and
//! closes its TCP connection, the render stream stays open and outputs silence;
//! when the phone reconnects, audio resumes into the same Windows endpoint
//! without any device change in the app that is using the virtual microphone.

use gemacast_core::adapters::reverse_mic_output::ReverseMicOutput;
use gemacast_core::control::SessionAuthorizer;
use std::sync::{
    Arc, Mutex,
    atomic::{AtomicU64, Ordering},
};
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::{mpsc, oneshot};
use tokio::task::{JoinHandle, JoinSet};

const LISTEN_ADDR: &str = "0.0.0.0:17878";
const SAMPLES_PER_FRAME: usize = 960; // 20 ms at 48 kHz
const FRAME_BYTES: usize = SAMPLES_PER_FRAME * 2;
const REOPEN_COOLDOWN_MS: u64 = 500;

/// Phone -> PC microphone authentication preamble:
/// `AGOMIC1\n` + 64 lowercase hex chars of the live control-session token + `\n`.
/// The PC answers `AGOOK1\n` before any PCM frame is accepted.
const AUTH_MAGIC: &[u8; 8] = b"AGOMIC1\n";
const AUTH_ACK: &[u8; 7] = b"AGOOK1\n";
const AUTH_TOKEN_HEX_LEN: usize = 64;
const AUTH_FRAME_BYTES: usize = AUTH_MAGIC.len() + AUTH_TOKEN_HEX_LEN + 1;
const AUTH_TIMEOUT: Duration = Duration::from_secs(3);

type SharedOutput = Arc<Mutex<Option<ReverseMicOutput>>>;
static LAST_OPEN_ATTEMPT_MS: AtomicU64 = AtomicU64::new(0);

pub fn spawn(set: &mut JoinSet<()>, authorizer: SessionAuthorizer) {
    set.spawn(async move {
        if let Err(error) = run(authorizer).await {
            tracing::error!("[ReverseMic] Server stopped: {error}");
        }
    });
}

async fn run(authorizer: SessionAuthorizer) -> Result<(), String> {
    let listener = TcpListener::bind(LISTEN_ADDR).await.map_err(|error| {
        format!("Could not bind reverse microphone port {LISTEN_ADDR}: {error}")
    })?;
    tracing::info!("[ReverseMic] Listening on {LISTEN_ADDR} (session-token authenticated)");

    // Keep the virtual-cable output stream alive across phone disconnects and
    // reconnects (for example while the phone yields to a call or voice input).
    let output: SharedOutput = Arc::new(Mutex::new(None));

    // A newly accepted, *authenticated* phone connection supersedes the previous
    // one, even when its old TCP socket is half-open after Wi-Fi loss. Failed
    // authentication never reaches this slot, so random LAN clients cannot kick
    // the phone off or open the virtual microphone.
    let mut active_client: Option<(oneshot::Sender<()>, JoinHandle<()>)> = None;
    let (auth_tx, mut auth_rx) = mpsc::channel::<(TcpStream, std::net::SocketAddr)>(8);

    loop {
        tokio::select! {
            accepted = listener.accept() => {
                let (socket, peer) = accepted
                    .map_err(|error| format!("Reverse microphone accept failed: {error}"))?;
                socket
                    .set_nodelay(true)
                    .map_err(|error| format!("Could not enable TCP_NODELAY: {error}"))?;
                let authorizer = authorizer.clone();
                let auth_tx = auth_tx.clone();
                tokio::spawn(async move {
                    match authenticate_client(socket, peer, &authorizer).await {
                        Ok(socket) => {
                            if auth_tx.send((socket, peer)).await.is_err() {
                                tracing::debug!("[ReverseMic] auth queue closed before {peer} was admitted");
                            }
                        }
                        Err(reason) => {
                            tracing::warn!("[ReverseMic] Rejected microphone connection from {peer}: {reason}");
                        }
                    }
                });
            }
            admitted = auth_rx.recv() => {
                let Some((socket, peer)) = admitted else {
                    continue;
                };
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
    }
}

/// Read the authentication preamble before a connection may touch the virtual
/// microphone. Rejects stale tokens after a PC restart or phone reconnect.
async fn authenticate_client(
    mut socket: TcpStream,
    peer: std::net::SocketAddr,
    authorizer: &SessionAuthorizer,
) -> Result<TcpStream, String> {
    let mut frame = [0_u8; AUTH_FRAME_BYTES];
    tokio::time::timeout(AUTH_TIMEOUT, socket.read_exact(&mut frame))
        .await
        .map_err(|_| "timed out waiting for authentication".to_string())?
        .map_err(|error| format!("authentication read failed: {error}"))?;
    let token =
        parse_auth_frame(&frame).ok_or_else(|| "malformed authentication frame".to_string())?;
    if authorizer.authenticate_token(token).is_none() {
        return Err("invalid or expired session token".to_string());
    }
    socket
        .write_all(AUTH_ACK)
        .await
        .map_err(|error| format!("authentication ack write failed: {error}"))?;
    socket
        .flush()
        .await
        .map_err(|error| format!("authentication ack flush failed: {error}"))?;
    tracing::info!("[ReverseMic] Authenticated microphone client: {peer}");
    Ok(socket)
}

fn parse_auth_frame(frame: &[u8]) -> Option<&str> {
    if frame.len() != AUTH_FRAME_BYTES
        || &frame[..AUTH_MAGIC.len()] != AUTH_MAGIC
        || frame[AUTH_FRAME_BYTES - 1] != b'\n'
    {
        return None;
    }
    let token = &frame[AUTH_MAGIC.len()..AUTH_MAGIC.len() + AUTH_TOKEN_HEX_LEN];
    if !token
        .iter()
        .all(|byte| byte.is_ascii_digit() || (b'a'..=b'f').contains(byte))
    {
        return None;
    }
    std::str::from_utf8(token).ok()
}

fn ensure_output(output: &SharedOutput) {
    let mut guard = output
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner());
    if let Some(stream) = guard.as_ref() {
        if stream.is_healthy() {
            return;
        }
        tracing::warn!("[ReverseMic] CABLE Input stream became unavailable; reopening");
        *guard = None;
    }
    let now_ms = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as u64;
    let last_ms = LAST_OPEN_ATTEMPT_MS.load(Ordering::Relaxed);
    if now_ms.saturating_sub(last_ms) < REOPEN_COOLDOWN_MS {
        return;
    }
    LAST_OPEN_ATTEMPT_MS.store(now_ms, Ordering::Relaxed);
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

        // Windows tears down the CABLE Input render stream if the audio
        // endpoint service restarts or the device refreshes. Check before each
        // frame so the next frame reopens it instead of dropping audio forever.
        ensure_output(&output);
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
            if dropped_frames == 1 || dropped_frames.is_multiple_of(100) {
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
    use gemacast_core::domain::types::DeviceId;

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

    #[test]
    fn parses_only_well_formed_authentication_frames() {
        let token = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        let frame = format!("AGOMIC1\n{token}\n");
        assert_eq!(parse_auth_frame(frame.as_bytes()), Some(token));
        assert_eq!(parse_auth_frame(b"AGOMIC1\nshort\n"), None);

        let uppercase = frame.to_uppercase();
        assert_eq!(parse_auth_frame(uppercase.as_bytes()), None);
    }

    async fn handshake_round_trip(token: &str, authorizer: SessionAuthorizer) -> (bool, Vec<u8>) {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let server = tokio::spawn(async move {
            let (socket, peer) = listener.accept().await.unwrap();
            authenticate_client(socket, peer, &authorizer).await.is_ok()
        });
        let mut client = TcpStream::connect(addr).await.unwrap();
        client
            .write_all(format!("AGOMIC1\n{token}\n").as_bytes())
            .await
            .unwrap();
        let mut ack = vec![0_u8; AUTH_ACK.len()];
        let read_ok = client.read_exact(&mut ack).await.is_ok();
        let authenticated = server.await.unwrap();
        (authenticated && read_ok, ack)
    }

    #[tokio::test]
    async fn accepts_the_live_session_token_and_acknowledges_it() {
        let authorizer = SessionAuthorizer::default();
        let (token, _) = authorizer
            .issue(DeviceId("phone-test".to_string()))
            .unwrap();
        let (ok, ack) = handshake_round_trip(&token, authorizer).await;
        assert!(ok);
        assert_eq!(ack, AUTH_ACK);
    }

    #[tokio::test]
    async fn rejects_an_unknown_session_token_without_acknowledging() {
        let authorizer = SessionAuthorizer::default();
        let (ok, ack) = handshake_round_trip(
            "0000000000000000000000000000000000000000000000000000000000000000",
            authorizer,
        )
        .await;
        assert!(!ok);
        assert_ne!(ack, AUTH_ACK);
    }
}
