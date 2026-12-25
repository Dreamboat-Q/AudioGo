use std::net::SocketAddr;
use std::sync::Arc;

use crate::services::audio::AudioService;
use crate::traits::FrontendNotifier;
use gemacast_core::stream::player::set_output_silenced;
use tauri::{AppHandle, Emitter, Manager};
use tokio::sync::mpsc;

/// Where a native (Java → Rust) service command should be executed.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CommandRoute {
    /// Handled by the Rust restart queue, no UI involved.
    RouteRestart,
    /// Forwarded to the WebView, which owns the connect/pause/resume flows.
    Frontend,
    /// Executed here, because no WebView exists to do it.
    Backend,
}

/// Service commands that the backend can execute on its own.
///
/// They are pure audio-session transitions, so they do not need the UI — and
/// after Android reclaims the Activity there is no UI to ask. Without this
/// fallback the glasses' play key was delivered to a dead WebView and silently
/// dropped, which is exactly the "can pause but never resume" symptom.
fn is_backend_executable(command: &str) -> bool {
    matches!(command, "RESUME" | "STOP_STREAM" | "DISCONNECT")
}

/// Native-only playback sample gate commands. They are handled directly in
/// this backend loop and never reach the WebView. `Some(true)` closes the gate
/// (render pure zeros), `Some(false)` opens it again.
pub fn output_gate_command(command: &str) -> Option<bool> {
    match command {
        "OUTPUT_SILENCE_FOR_MIC" => Some(true),
        "OUTPUT_UNMUTE_AFTER_MIC" => Some(false),
        _ => None,
    }
}

pub fn route_command(command: &str, webview_present: bool) -> CommandRoute {
    if command == "OUTPUT_ROUTE_CHANGED" {
        CommandRoute::RouteRestart
    } else if !webview_present && is_backend_executable(command) {
        CommandRoute::Backend
    } else {
        CommandRoute::Frontend
    }
}

/// RESUME may carry a native epoch suffix (`RESUME #7`) so the Android service
/// can match a backend failure back to the optimistic PLAYING state that
/// caused it. Other commands remain plain strings.
fn parse_service_command(raw: &str) -> (&str, Option<u64>) {
    if let Some(seq) = raw
        .strip_prefix("RESUME #")
        .and_then(|suffix| suffix.trim().parse::<u64>().ok())
    {
        ("RESUME", Some(seq))
    } else {
        (raw, None)
    }
}

fn format_resume_result(seq: u64, outcome: &str) -> String {
    format!("RESUME_RESULT #{seq} {outcome}")
}

struct BackendJob {
    command: String,
    resume_seq: Option<u64>,
    reply_to: SocketAddr,
}

#[derive(Clone, serde::Serialize)]
struct BackendPlaybackState {
    playing: bool,
}

/// Runs the IPC service command listener loop.
///
/// This is an `async fn` — the caller is responsible for spawning it
/// on the appropriate runtime (e.g. `tauri::async_runtime::spawn`).
pub struct ServiceCommandListener {
    notifier: Arc<dyn FrontendNotifier>,
    cache_dir: Option<std::path::PathBuf>,
    route_restart_tx: mpsc::UnboundedSender<()>,
    app: AppHandle,
    audio: Arc<AudioService>,
}

impl ServiceCommandListener {
    pub fn new(
        notifier: Arc<dyn FrontendNotifier>,
        cache_dir: Option<std::path::PathBuf>,
        route_restart_tx: mpsc::UnboundedSender<()>,
        app: AppHandle,
        audio: Arc<AudioService>,
    ) -> Self {
        Self {
            notifier,
            cache_dir,
            route_restart_tx,
            app,
            audio,
        }
    }

    pub async fn run(self) {
        let ServiceCommandListener {
            notifier,
            cache_dir,
            route_restart_tx,
            app,
            audio,
        } = self;
        let addr = std::net::SocketAddrV4::new(std::net::Ipv4Addr::new(127, 0, 0, 1), 0);
        let Ok(socket) = tokio::net::UdpSocket::bind(addr).await else {
            return;
        };
        let socket = Arc::new(socket);

        if let Ok(local_addr) = socket.local_addr()
            && let Some(dir) = &cache_dir
        {
            let _ = std::fs::create_dir_all(dir);
            let _ = std::fs::write(dir.join(".ipc_port"), local_addr.port().to_string());
        }

        // Backend commands run on one sequential worker. Spawning a task per
        // datagram let a rapid STOP_STREAM / RESUME pair race in the runtime,
        // so the audio could end up in the opposite state from the last key.
        // The receive loop itself stays free to apply time-sensitive output
        // gate commands immediately.
        let (backend_tx, mut backend_rx) = mpsc::unbounded_channel::<BackendJob>();
        let worker_socket = socket.clone();
        let worker_app = app.clone();
        tauri::async_runtime::spawn(async move {
            while let Some(job) = backend_rx.recv().await {
                let playing =
                    execute_in_backend(&job.command, audio.clone(), worker_app.clone()).await;
                if let Some(seq) = job.resume_seq {
                    let outcome = if playing == Some(true) { "OK" } else { "FAIL" };
                    let reply = format_resume_result(seq, outcome);
                    if let Err(error) = worker_socket.send_to(reply.as_bytes(), job.reply_to).await
                    {
                        tracing::warn!("[IPC] failed to return RESUME result #{seq}: {error}");
                    }
                }
            }
        });

        let mut buf = vec![0u8; 1024];
        while let Ok((len, src_addr)) = socket.recv_from(&mut buf).await {
            let Ok(raw) = std::str::from_utf8(&buf[..len]) else {
                continue;
            };
            let raw = raw.trim();

            // The native service can hard-gate our own AudioTrack samples while
            // it reconnects Bluetooth A2DP after microphone use. Do this before
            // any UI/route handling and even when the WebView exists.
            if let Some(silenced) = output_gate_command(raw) {
                set_output_silenced(silenced);
                tracing::info!(
                    "[IPC] AudioGo output gate {} (command={raw})",
                    if silenced { "CLOSED" } else { "OPEN" }
                );
                continue;
            }

            let (command, resume_seq) = parse_service_command(raw);
            // A live WebView owns these flows; a reclaimed one does not exist,
            // and then the backend must act or the key press is lost.
            let webview_present = !app.webview_windows().is_empty();
            match route_command(command, webview_present) {
                CommandRoute::RouteRestart => {
                    if route_restart_tx.send(()).is_err() {
                        tracing::warn!("[IPC] Output-route restart receiver is unavailable");
                    }
                }
                CommandRoute::Frontend => {
                    notifier.emit_service_command(command.to_string());
                    if let Some(seq) = resume_seq {
                        // Close the native reply socket promptly; the WebView
                        // owns the result and reports a failure back as SYNC_PAUSED.
                        let reply = format_resume_result(seq, "FORWARDED");
                        let _ = socket.send_to(reply.as_bytes(), src_addr).await;
                    }
                }
                CommandRoute::Backend => {
                    tracing::info!("[IPC] {command} queued in backend (no WebView)");
                    if let Some(seq) = resume_seq {
                        // Acknowledge immediately so the Android service can
                        // distinguish a new backend (which will follow up with
                        // OK/FAIL) from a legacy PC backend that only accepts
                        // the plain RESUME string.
                        let ack = format_resume_result(seq, "ACCEPTED");
                        if let Err(error) = socket.send_to(ack.as_bytes(), src_addr).await {
                            tracing::warn!("[IPC] failed to acknowledge RESUME #{seq}: {error}");
                        }
                    }
                    if backend_tx
                        .send(BackendJob {
                            command: command.to_string(),
                            resume_seq,
                            reply_to: src_addr,
                        })
                        .is_err()
                    {
                        tracing::warn!("[IPC] backend command worker is unavailable");
                    }
                }
            }
        }
    }
}

/// Returns `Some(playing)` for a known backend command; `None` ignores unknown
/// commands without touching the emitted playback state.
async fn execute_in_backend(
    command: &str,
    audio: Arc<AudioService>,
    app: AppHandle,
) -> Option<bool> {
    let playing = match command {
        "RESUME" => {
            if let Err(error) = audio.start_audio_playback(None).await {
                tracing::warn!("[IPC] backend RESUME failed: {error}");
                false
            } else {
                true
            }
        }
        "STOP_STREAM" => {
            if let Err(error) = audio.stop_audio_playback(None, None).await {
                tracing::warn!("[IPC] backend STOP_STREAM failed: {error}");
            }
            false
        }
        "DISCONNECT" => {
            if let Err(error) = audio.user_disconnect().await {
                tracing::warn!("[IPC] backend DISCONNECT failed: {error}");
            }
            false
        }
        _ => return None,
    };

    // Tell a WebView that reappears later what actually happened, so the
    // in-app status does not disagree with the notification.
    let _ = app.emit("backend-playback-state", BackendPlaybackState { playing });
    Some(playing)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn output_gate_commands_are_native_only() {
        assert_eq!(output_gate_command("OUTPUT_SILENCE_FOR_MIC"), Some(true));
        assert_eq!(output_gate_command("OUTPUT_UNMUTE_AFTER_MIC"), Some(false));
        assert_eq!(output_gate_command("OUTPUT_ROUTE_CHANGED"), None);
    }

    #[test]
    fn output_route_change_never_touches_the_webview() {
        assert_eq!(
            route_command("OUTPUT_ROUTE_CHANGED", true),
            CommandRoute::RouteRestart
        );
        assert_eq!(
            route_command("OUTPUT_ROUTE_CHANGED", false),
            CommandRoute::RouteRestart
        );
    }

    #[test]
    fn user_commands_prefer_the_webview_when_it_exists() {
        for command in ["RESUME", "STOP_STREAM", "DISCONNECT"] {
            assert_eq!(route_command(command, true), CommandRoute::Frontend);
        }
        assert_eq!(route_command("USER_UNKNOWN", true), CommandRoute::Frontend);
    }

    #[test]
    fn audio_session_commands_fall_back_to_the_backend_without_a_webview() {
        for command in ["RESUME", "STOP_STREAM", "DISCONNECT"] {
            assert_eq!(route_command(command, false), CommandRoute::Backend);
        }
    }

    #[test]
    fn unknown_commands_are_still_forwarded_even_without_a_webview() {
        // Forwarding is a no-op without a window; silently swallowing an
        // unknown command in the backend would be worse than not knowing it.
        assert_eq!(
            route_command("SOMETHING_NEW", false),
            CommandRoute::Frontend
        );
    }

    #[test]
    fn resume_epoch_suffix_parses_to_the_resume_command() {
        assert_eq!(parse_service_command("RESUME #42"), ("RESUME", Some(42)));
        assert_eq!(parse_service_command("RESUME"), ("RESUME", None));
        assert_eq!(parse_service_command("STOP_STREAM"), ("STOP_STREAM", None));
        assert_eq!(
            parse_service_command("RESUME #not-a-number"),
            ("RESUME #not-a-number", None)
        );
    }

    #[test]
    fn resume_results_use_the_reply_format_the_android_service_expects() {
        assert_eq!(format_resume_result(7, "FAIL"), "RESUME_RESULT #7 FAIL");
        assert_eq!(format_resume_result(7, "OK"), "RESUME_RESULT #7 OK");
        assert_eq!(
            format_resume_result(9, "ACCEPTED"),
            "RESUME_RESULT #9 ACCEPTED"
        );
        assert_eq!(
            format_resume_result(8, "FORWARDED"),
            "RESUME_RESULT #8 FORWARDED"
        );
    }
}
