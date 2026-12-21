use std::sync::Arc;
use std::sync::atomic::AtomicBool;
use std::time::Duration;
use tokio::task::JoinHandle;

use crate::HEARTBEAT_CHECK_INTERVAL_SECS;
use crate::STREAMER_HEARTBEAT_TIMEOUT_SECS;
use crate::traits::FrontendNotifier;

use gemacast_core::domain::types::DeviceId;

use super::dispatch::DispatchContext;

pub struct DiscoveryListener;

impl DiscoveryListener {
    pub fn spawn(
        listener: gemacast_core::network::PresenceListener,
        mut presence_message_rx: tokio::sync::mpsc::Receiver<(
            gemacast_core::control::messages::ControlMessage,
            std::net::SocketAddr,
        )>,
        mdns_message_tx: tokio::sync::mpsc::Sender<(
            gemacast_core::control::messages::ControlMessage,
            std::net::SocketAddr,
        )>,
        notifier: Arc<dyn FrontendNotifier>,
        device_id: DeviceId,
        is_streaming: Arc<AtomicBool>,
        audio: Arc<crate::services::audio::AudioService>,
    ) -> JoinHandle<()> {
        tokio::spawn(async move {
            // Own every discovery child task in this JoinSet. Aborting/restarting
            // the outer discovery task drops the set and aborts mDNS, UDP receive,
            // heartbeat and subnet-probe workers together.
            let mut set = tokio::task::JoinSet::new();
            let ctx = DispatchContext::with_audio(notifier.clone(), audio);

            // Start mDNS only after the UDP listener has bound successfully, and
            // supervise it with the rest of discovery so it cannot leak on stop/restart.
            set.spawn(async move {
                if let Err(e) = gemacast_core::discovery::MdnsListener::run(mdns_message_tx).await {
                    tracing::warn!("mDNS listener failed or not available: {}", e);
                }
            });

            let socket = listener.socket.clone();
            set.spawn(async move {
                if let Err(e) = listener.run_receive_loop().await {
                    tracing::error!("Discovery listener failed: {}", e);
                    std::process::exit(1);
                }
            });

            // Heartbeat watchdog — delegates tick logic to heartbeat::evict_stale_streamers
            let streamer_heartbeat_tracker = ctx.streamer_last_seen.clone();
            let notifier_for_watchdog = notifier.clone();
            set.spawn(async move {
                let mut interval = tokio::time::interval(tokio::time::Duration::from_secs(
                    HEARTBEAT_CHECK_INTERVAL_SECS,
                ));
                loop {
                    interval.tick().await;
                    super::heartbeat::HeartbeatMonitor::evict_stale_streamers(
                        notifier_for_watchdog.as_ref(),
                        &streamer_heartbeat_tracker,
                        Duration::from_secs(STREAMER_HEARTBEAT_TIMEOUT_SECS),
                    );
                }
            });

            set.spawn(super::probe::SubnetProbe::run(
                socket,
                device_id.clone(),
                is_streaming,
            ));

            while let Some((message, addr)) = presence_message_rx.recv().await {
                ctx.dispatch(message, addr);
            }
        })
    }
}
