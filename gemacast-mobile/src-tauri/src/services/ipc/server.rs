use std::sync::Arc;

use crate::traits::FrontendNotifier;
use tokio::sync::mpsc;

/// Runs the IPC service command listener loop.
///
/// This is an `async fn` — the caller is responsible for spawning it
/// on the appropriate runtime (e.g. `tauri::async_runtime::spawn`).
pub struct ServiceCommandListener {
    notifier: Arc<dyn FrontendNotifier>,
    cache_dir: Option<std::path::PathBuf>,
    route_restart_tx: mpsc::UnboundedSender<()>,
}

impl ServiceCommandListener {
    pub fn new(
        notifier: Arc<dyn FrontendNotifier>,
        cache_dir: Option<std::path::PathBuf>,
        route_restart_tx: mpsc::UnboundedSender<()>,
    ) -> Self {
        Self {
            notifier,
            cache_dir,
            route_restart_tx,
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

            // User-driven connect/disconnect/playback commands remain frontend-owned.
            // OUTPUT_ROUTE_CHANGED is handled directly by the Rust restart queue so
            // background playback recovery does not depend on an active WebView.
            dispatch_service_command(command, self.notifier.as_ref(), &self.route_restart_tx);
        }
    }
}

fn dispatch_service_command(
    command: &str,
    notifier: &dyn FrontendNotifier,
    route_restart_tx: &mpsc::UnboundedSender<()>,
) {
    if command == "OUTPUT_ROUTE_CHANGED" {
        if route_restart_tx.send(()).is_err() {
            tracing::warn!("[IPC] Output-route restart receiver is unavailable");
        }
    } else {
        notifier.emit_service_command(command.to_string());
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::testing::mocks::{FrontendEvent, MockFrontendNotifier};

    #[tokio::test]
    async fn output_route_change_is_dispatched_to_backend_not_webview() {
        let notifier = MockFrontendNotifier::new();
        let (sender, mut receiver) = mpsc::unbounded_channel();

        dispatch_service_command("OUTPUT_ROUTE_CHANGED", &notifier, &sender);

        assert!(receiver.try_recv().is_ok());
        assert!(notifier.take_events().is_empty());
    }

    #[tokio::test]
    async fn user_service_commands_still_reach_the_frontend() {
        let notifier = MockFrontendNotifier::new();
        let (sender, mut receiver) = mpsc::unbounded_channel();

        dispatch_service_command("RESUME", &notifier, &sender);

        assert!(receiver.try_recv().is_err());
        assert!(matches!(
            notifier.take_events().as_slice(),
            [FrontendEvent::ServiceCommand(command)] if command == "RESUME"
        ));
    }
}
