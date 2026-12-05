use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use std::time::Instant;

use crate::traits::FrontendNotifier;
use gemacast_core::domain::types::{DeviceId, DiscoveredDevice, TransportType};

/// Discovery accepts only peers reached over the Wi-Fi/LAN UDP path.
pub struct DispatchContext {
    pub streamer_last_seen: Arc<Mutex<HashMap<DeviceId, Instant>>>,
    pub notifier: Arc<dyn FrontendNotifier>,
}

impl Clone for DispatchContext {
    fn clone(&self) -> Self {
        Self {
            streamer_last_seen: self.streamer_last_seen.clone(),
            notifier: self.notifier.clone(),
        }
    }
}

impl DispatchContext {
    pub fn new(notifier: Arc<dyn FrontendNotifier>) -> Self {
        Self {
            streamer_last_seen: Arc::new(Mutex::new(HashMap::new())),
            notifier,
        }
    }

    pub fn dispatch(
        &self,
        message: gemacast_core::control::messages::ControlMessage,
        addr: std::net::SocketAddr,
    ) {
        if addr.ip().is_loopback() {
            return;
        }

        match message {
            gemacast_core::control::messages::ControlMessage::Presence {
                device_id,
                streamer_name,
                is_offline,
                transport,
            } => self.handle_presence(device_id, streamer_name, is_offline, transport, addr),
            gemacast_core::control::messages::ControlMessage::Disconnect { .. } => {
                self.notifier.emit_force_disconnect();
            }
            _ => {}
        }
    }

    fn handle_presence(
        &self,
        device_id: DeviceId,
        streamer_name: String,
        is_offline: bool,
        transport: Option<TransportType>,
        mut addr: std::net::SocketAddr,
    ) {
        if is_offline {
            self.streamer_last_seen.lock().unwrap().remove(&device_id);
        } else {
            self.streamer_last_seen
                .lock()
                .unwrap()
                .insert(device_id.clone(), Instant::now());
        }

        addr.set_port(gemacast_core::network::Ports::AUDIO_UDP);
        let device =
            DiscoveredDevice::from_presence(device_id, streamer_name, is_offline, addr, transport);
        self.notifier.emit_streamer_discovered(device);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::testing::mocks::*;

    fn make_ctx() -> (DispatchContext, Arc<MockFrontendNotifier>) {
        let notifier = Arc::new(MockFrontendNotifier::new());
        let ctx = DispatchContext::new(notifier.clone());
        (ctx, notifier)
    }

    #[test]
    fn wifi_mode_should_emit_lan_streamer() {
        let (ctx, notifier) = make_ctx();
        let msg = gemacast_core::control::messages::ControlMessage::Presence {
            device_id: DeviceId("pc1".into()),
            streamer_name: "PC".into(),
            is_offline: false,
            transport: None,
        };
        let addr: std::net::SocketAddr = "10.99.99.5:23555".parse().unwrap();
        ctx.dispatch(msg, addr);
        let events = notifier.take_events();
        assert_eq!(events.len(), 1);
        assert!(matches!(&events[0], FrontendEvent::StreamerDiscovered(_)));
    }

    #[test]
    fn legacy_loopback_transport_is_rejected() {
        let (ctx, notifier) = make_ctx();
        let msg = gemacast_core::control::messages::ControlMessage::Presence {
            device_id: DeviceId("pc1".into()),
            streamer_name: "PC".into(),
            is_offline: false,
            transport: None,
        };
        let addr: std::net::SocketAddr = "127.0.0.1:23555".parse().unwrap();
        ctx.dispatch(msg, addr);
        assert!(notifier.take_events().is_empty());
    }

    #[test]
    fn disconnect_message_should_emit_force_disconnect() {
        let (ctx, notifier) = make_ctx();
        let msg = gemacast_core::control::messages::ControlMessage::Disconnect {
            device_id: DeviceId("phone".into()),
        };
        let addr: std::net::SocketAddr = "10.99.99.5:23555".parse().unwrap();
        ctx.dispatch(msg, addr);
        let events = notifier.take_events();
        assert_eq!(events.len(), 1);
        assert!(matches!(&events[0], FrontendEvent::ForceDisconnect));
    }

    #[test]
    fn offline_presence_should_clean_heartbeat_tracker() {
        let (ctx, notifier) = make_ctx();
        ctx.streamer_last_seen
            .lock()
            .unwrap()
            .insert(DeviceId("pc1".into()), Instant::now());
        let msg = gemacast_core::control::messages::ControlMessage::Presence {
            device_id: DeviceId("pc1".into()),
            streamer_name: "PC".into(),
            is_offline: true,
            transport: None,
        };
        let addr: std::net::SocketAddr = "10.99.99.5:23555".parse().unwrap();
        ctx.dispatch(msg, addr);
        assert!(
            !ctx.streamer_last_seen
                .lock()
                .unwrap()
                .contains_key(&DeviceId("pc1".into()))
        );
        assert_eq!(notifier.take_events().len(), 1);
    }
}
