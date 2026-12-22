//! Receives presence and probe messages on the UDP discovery port.
//!
//! Spawns two tasks:
//! 1. The [`PresenceListener`] receive loop (forwards raw messages to a channel).
//! 2. A relay that copies messages into the shared inbound control channel
//!    (merging inbound UDP control messages into one stream).

use std::net::SocketAddr;
use std::sync::Arc;

use gemacast_core::control::messages::ControlMessage;
use gemacast_core::network::PresenceListener;
use tokio::sync::mpsc;
use tokio::task::JoinSet;

use std::net::IpAddr;

use crate::state::PhoneEndpointTracker;
use crate::traits::TrayNotifier;

/// Spawn the UDP presence listener and a relay into the inbound control channel.
pub fn spawn_udp_listener(
    set: &mut JoinSet<()>,
    listener: PresenceListener,
    mut presence_rx: mpsc::Receiver<(ControlMessage, SocketAddr)>,
    inbound_control_tx: mpsc::Sender<(ControlMessage, SocketAddr)>,
    phone_endpoints: PhoneEndpointTracker,
    tray: Arc<dyn TrayNotifier>,
) {
    set.spawn(async move {
        if let Err(e) = listener.run_receive_loop().await {
            tracing::error!("UDP listener failed: {}", e);
            tray.notify_fatal_error(e.to_string());
        }
    });

    set.spawn(async move {
        while let Some((msg, addr)) = presence_rx.recv().await {
            if let ControlMessage::Probe {
                device_id: Some(device_id),
            } = &msg
                && let IpAddr::V4(ip) = addr.ip()
                && !ip.is_loopback()
                && let Ok(mut tracker) = phone_endpoints.lock()
            {
                tracker.insert(device_id.clone(), ip);
            }
            let _ = inbound_control_tx.send((msg, addr)).await;
        }
    });
}
