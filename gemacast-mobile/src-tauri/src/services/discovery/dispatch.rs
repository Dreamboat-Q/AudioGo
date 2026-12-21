use std::collections::HashMap;
use std::net::IpAddr;
use std::sync::{Arc, Mutex};
use std::time::Instant;

use crate::traits::FrontendNotifier;
use gemacast_core::domain::types::{DeviceId, DiscoveredDevice, TransportType};
use gemacast_core::network::NetworkInterfaces;

/// Discovery accepts only peers reached over the Wi-Fi/LAN UDP path.
pub struct DispatchContext {
    pub streamer_last_seen: Arc<Mutex<HashMap<DeviceId, Instant>>>,
    pub notifier: Arc<dyn FrontendNotifier>,
    audio: Option<Arc<crate::services::audio::AudioService>>,
    #[cfg(test)]
    wifi_networks_override: Option<Vec<netdev::ipnet::Ipv4Net>>,
}

impl Clone for DispatchContext {
    fn clone(&self) -> Self {
        Self {
            streamer_last_seen: self.streamer_last_seen.clone(),
            notifier: self.notifier.clone(),
            audio: self.audio.clone(),
            #[cfg(test)]
            wifi_networks_override: self.wifi_networks_override.clone(),
        }
    }
}

impl DispatchContext {
    pub fn new(notifier: Arc<dyn FrontendNotifier>) -> Self {
        Self {
            streamer_last_seen: Arc::new(Mutex::new(HashMap::new())),
            notifier,
            audio: None,
            #[cfg(test)]
            wifi_networks_override: None,
        }
    }

    pub fn with_audio(
        notifier: Arc<dyn FrontendNotifier>,
        audio: Arc<crate::services::audio::AudioService>,
    ) -> Self {
        Self {
            streamer_last_seen: Arc::new(Mutex::new(HashMap::new())),
            notifier,
            audio: Some(audio),
            #[cfg(test)]
            wifi_networks_override: None,
        }
    }

    fn wifi_networks(&self) -> Vec<netdev::ipnet::Ipv4Net> {
        #[cfg(test)]
        if let Some(networks) = &self.wifi_networks_override {
            return networks.clone();
        }
        NetworkInterfaces::wifi_ipv4_networks()
    }

    #[cfg(test)]
    fn with_wifi_networks(
        notifier: Arc<dyn FrontendNotifier>,
        networks: Vec<netdev::ipnet::Ipv4Net>,
    ) -> Self {
        Self {
            streamer_last_seen: Arc::new(Mutex::new(HashMap::new())),
            notifier,
            audio: None,
            wifi_networks_override: Some(networks),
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
        let peer_ip = match addr.ip() {
            IpAddr::V4(ip) => ip,
            IpAddr::V6(_) => return,
        };
        if !self
            .wifi_networks()
            .iter()
            .any(|network| network.contains(&peer_ip))
        {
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
        let peer_ip = addr.ip();
        let device = DiscoveredDevice::from_presence(
            device_id.clone(),
            streamer_name.clone(),
            is_offline,
            addr,
            transport,
        );
        self.notifier.emit_streamer_discovered(device);

        if !is_offline {
            if let Some(audio) = &self.audio {
                audio.on_peer_presence(&device_id, peer_ip, &streamer_name);
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::testing::mocks::*;

    fn make_ctx() -> (DispatchContext, Arc<MockFrontendNotifier>) {
        let notifier = Arc::new(MockFrontendNotifier::new());
        let wifi_network = netdev::ipnet::Ipv4Net::new("10.99.99.1".parse().unwrap(), 24).unwrap();
        let ctx = DispatchContext::with_wifi_networks(notifier.clone(), vec![wifi_network]);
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
    fn rndis_subnet_presence_is_rejected() {
        let (ctx, notifier) = make_ctx();
        let msg = gemacast_core::control::messages::ControlMessage::Presence {
            device_id: DeviceId("pc-usb".into()),
            streamer_name: "USB-tethered PC".into(),
            is_offline: false,
            transport: None,
        };
        let addr: std::net::SocketAddr = "192.168.42.2:23555".parse().unwrap();
        ctx.dispatch(msg, addr);
        assert!(notifier.take_events().is_empty());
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
