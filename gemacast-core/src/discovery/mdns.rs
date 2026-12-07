use mdns_sd::{ServiceDaemon, ServiceEvent, ServiceInfo};
use std::collections::HashMap;

use crate::control::messages::ControlMessage;
use crate::domain::error::GemaCastError;
use crate::domain::types::{DeviceId, TransportType};

fn select_ipv4_address(
    addresses: impl IntoIterator<Item = std::net::Ipv4Addr>,
) -> Option<std::net::Ipv4Addr> {
    let mut candidates: Vec<_> = addresses
        .into_iter()
        .filter(|ip| !ip.is_loopback() && !ip.is_unspecified())
        .collect();
    candidates.sort_by_key(|ip| !ip.is_private());
    candidates.into_iter().next()
}

fn build_service_info(
    device_id: &DeviceId,
    device_name: String,
    port: u16,
) -> Result<ServiceInfo, mdns_sd::Error> {
    let service_type = "_gemacast._tcp.local.";
    let instance_name = device_id.0.clone();
    let hostname = format!("{}.local.", instance_name);

    let mut properties = HashMap::new();
    properties.insert("device_id".to_string(), device_id.0.clone());
    properties.insert("device_name".to_string(), device_name);

    // An empty address set plus enable_addr_auto() lets mdns-sd publish and
    // refresh the current host-interface addresses when DHCP changes them.
    ServiceInfo::new(
        service_type,
        &instance_name,
        &hostname,
        "",
        port,
        Some(properties),
    )
    .map(|info| info.enable_addr_auto())
}

pub struct MdnsBroadcaster {
    _daemon: ServiceDaemon,
}

impl MdnsBroadcaster {
    pub fn new(device_id: DeviceId, device_name: String, port: u16) -> Result<Self, GemaCastError> {
        let daemon = ServiceDaemon::new().map_err(|e| {
            GemaCastError::Network(crate::domain::error::NetworkError::MdnsRegisterFailed(e))
        })?;

        let service_info = build_service_info(&device_id, device_name, port).map_err(|e| {
            GemaCastError::Network(crate::domain::error::NetworkError::MdnsRegisterFailed(e))
        })?;

        daemon.register(service_info).map_err(|e| {
            GemaCastError::Network(crate::domain::error::NetworkError::MdnsRegisterFailed(e))
        })?;

        Ok(Self { _daemon: daemon })
    }
}

pub struct MdnsListener;

impl MdnsListener {
    pub async fn run(
        incoming_message_tx: tokio::sync::mpsc::Sender<(ControlMessage, std::net::SocketAddr)>,
    ) -> Result<(), GemaCastError> {
        let daemon = ServiceDaemon::new().map_err(|e| {
            GemaCastError::Network(crate::domain::error::NetworkError::MdnsRegisterFailed(e))
        })?;
        let receiver = daemon.browse("_gemacast._tcp.local.").map_err(|e| {
            GemaCastError::Network(crate::domain::error::NetworkError::MdnsRegisterFailed(e))
        })?;

        while let Ok(event) = receiver.recv_async().await {
            match event {
                ServiceEvent::ServiceResolved(info) => {
                    let props = info.get_properties();
                    let device_id_str = props
                        .get_property_val_str("device_id")
                        .unwrap_or_default()
                        .to_string();
                    let device_name = props
                        .get_property_val_str("device_name")
                        .unwrap_or_default()
                        .to_string();

                    if device_id_str.is_empty() || device_name.is_empty() {
                        continue;
                    }

                    // The downstream connection path uses IPv4 addresses. Ignore
                    // loopback/unspecified addresses and prefer RFC1918 LAN addresses.
                    if let Some(addr_ip) = select_ipv4_address(info.get_addresses_v4()) {
                        let addr = std::net::SocketAddr::new(
                            std::net::IpAddr::V4(addr_ip),
                            info.get_port(),
                        );
                        let msg = ControlMessage::Presence {
                            device_id: DeviceId(device_id_str),
                            streamer_name: device_name,
                            is_offline: false,
                            transport: Some(TransportType::Wifi),
                        };

                        // Propagate it into the existing listener pipeline
                        let _ = incoming_message_tx.send((msg, addr)).await;
                    }
                }
                ServiceEvent::ServiceRemoved(service_type, fullname) => {
                    // Extract instance name (e.g. `device_id._gemacast._tcp.local.`)
                    let device_id_str = fullname
                        .strip_suffix(&format!(".{}", service_type))
                        .unwrap_or(&fullname)
                        .to_string();

                    // We don't have the IP address anymore, so we construct a dummy one for the channel
                    // The frontend only cares about device_id for offline updates anyway
                    let dummy_addr = std::net::SocketAddr::new(
                        std::net::IpAddr::V4(std::net::Ipv4Addr::new(0, 0, 0, 0)),
                        0,
                    );

                    let msg = ControlMessage::Presence {
                        device_id: DeviceId(device_id_str),
                        streamer_name: "Offline".to_string(), // Frontend doesn't care
                        is_offline: true,
                        transport: Some(TransportType::Wifi),
                    };

                    let _ = incoming_message_tx.send((msg, dummy_addr)).await;
                }
                _ => {}
            }
        }

        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn mdns_listener_prefers_private_ipv4_and_ignores_invalid_addresses() {
        let selected = select_ipv4_address([
            std::net::Ipv4Addr::LOCALHOST,
            std::net::Ipv4Addr::UNSPECIFIED,
            std::net::Ipv4Addr::new(8, 8, 8, 8),
            std::net::Ipv4Addr::new(192, 168, 0, 86),
        ]);

        assert_eq!(selected, Some(std::net::Ipv4Addr::new(192, 168, 0, 86)));
    }

    #[test]
    fn mdns_listener_ignores_loopback_and_unspecified_only() {
        let selected = select_ipv4_address([
            std::net::Ipv4Addr::LOCALHOST,
            std::net::Ipv4Addr::UNSPECIFIED,
        ]);

        assert_eq!(selected, None);
    }

    #[test]
    fn mdns_service_info_tracks_dynamic_interface_addresses() {
        let info = build_service_info(
            &DeviceId("pc-stable-id".to_string()),
            "Desk PC".to_string(),
            23555,
        )
        .expect("valid mDNS service info");

        assert!(info.is_addr_auto());
        assert!(info.get_addresses().is_empty());
        assert_eq!(info.get_port(), 23555);
    }
}
