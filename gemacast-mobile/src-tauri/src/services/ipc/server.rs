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
        let addr = std::net::SocketAddrV4::new(std::net::Ipv4Addr::new(127, 0, 0, 1), 0);
        let Ok(socket) = tokio::net::UdpSocket::bind(addr).await else {
            return;
        };

        if let Ok(local_addr) = socket.local_addr()
            && let Some(dir) = &self.cache_dir
        {
            let _ = std::fs::create_dir_all(dir);
            let _ = std::fs::write(dir.join(".ipc_port"), local_addr.port().to_string());
        }

        let mut buf = vec![0u8; 1024];
        while let Ok((len, _)) = socket.recv_from(&mut buf).await {
            let Ok(command) = std::str::from_utf8(&buf[..len]) else {
                continue;
            };

            // The native service can hard-gate our own AudioTrack samples while
            // it reconnects Bluetooth A2DP after microphone use. Do this before
            // any UI/route handling and even when the WebView exists.
            if let Some(silenced) = output_gate_command(command) {
                set_output_silenced(silenced);
                tracing::info!(
                    "[IPC] AudioGo output gate {} (command={command})",
                    if silenced { "CLOSED" } else { "OPEN" }
                );
                continue;
            }

            // A live WebView owns these flows; a reclaimed one does not exist,
            // and then the backend must act or the key press is lost.
            let webview_present = !self.app.webview_windows().is_empty();
            match route_command(command, webview_present) {
                CommandRoute::RouteRestart => {
                    if self.route_restart_tx.send(()).is_err() {
                        tracing::warn!("[IPC] Output-route restart receiver is unavailable");
                    }
                }
                CommandRoute::Frontend => {
                    self.notifier.emit_service_command(command.to_string());
                }
                CommandRoute::Backend => {
                    tracing::info!("[IPC] {command} executed in backend (no WebView)");
                    execute_in_backend(command, self.audio.clone(), self.app.clone());
                }
            }
        }
    }
}

fn execute_in_backend(command: &str, audio: Arc<AudioService>, app: AppHandle) {
    let command = command.to_string();
    tauri::async_runtime::spawn(async move {
        let playing = match command.as_str() {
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
            _ => return,
        };

        // Tell a WebView that reappears later what actually happened, so the
        // in-app status does not disagree with the notification.
        let _ = app.emit("backend-playback-state", BackendPlaybackState { playing });
    });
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
}
