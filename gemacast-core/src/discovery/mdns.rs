use mdns_sd::{ServiceDaemon, ServiceEvent, ServiceInfo};
use std::collections::HashMap;
use std::time::Duration;

use crate::control::messages::ControlMessage;
use crate::domain::error::GemaCastError;
use crate::domain::types::{DeviceId, TransportType};

const SERVICE_TYPE: &str = "_gemacast._tcp.local.";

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

/// RFC 1035 caps one DNS label at 63 bytes. The PC identity is
/// `PC_` + a 64 character SHA-256 fingerprint, i.e. 67 bytes, which is not a
/// legal label at all: mdns-sd 0.19 panicked on it while building the announce
/// packet (`assertion failed: s.len() < 64`) and newer releases simply refuse
/// to publish. Keep a stable short prefix for the label — the full identifier
/// still travels in the TXT record, which is what listeners read.
fn instance_label(device_id: &str) -> String {
    if device_id.len() <= 63 {
        return device_id.to_string();
    }
    device_id.chars().take(32).collect()
}

fn build_service_info(
    device_id: &DeviceId,
    device_name: String,
    port: u16,
) -> Result<ServiceInfo, mdns_sd::Error> {
    let instance_name = instance_label(&device_id.0);
    let hostname = format!("{}.local.", instance_name);

    let mut properties = HashMap::new();
    properties.insert("device_id".to_string(), device_id.0.clone());
    properties.insert("device_name".to_string(), device_name);

    // An empty address set plus enable_addr_auto() lets mdns-sd publish and
    // refresh the current host-interface addresses when DHCP changes them.
    ServiceInfo::new(
        SERVICE_TYPE,
        &instance_name,
        &hostname,
        "",
        port,
        Some(properties),
    )
    .map(|info| info.enable_addr_auto())
}

/// Creates a daemon and publishes our service on it.
fn start_broadcaster(
    device_id: &DeviceId,
    device_name: &str,
    port: u16,
) -> Result<ServiceDaemon, GemaCastError> {
    let daemon = ServiceDaemon::new().map_err(|e| {
        GemaCastError::Network(crate::domain::error::NetworkError::MdnsRegisterFailed(e))
    })?;

    let service_info =
        build_service_info(device_id, device_name.to_string(), port).map_err(|e| {
            GemaCastError::Network(crate::domain::error::NetworkError::MdnsRegisterFailed(e))
        })?;

    daemon.register(service_info).map_err(|e| {
        GemaCastError::Network(crate::domain::error::NetworkError::MdnsRegisterFailed(e))
    })?;

    Ok(daemon)
}

pub struct MdnsBroadcaster {
    /// Keeps the self-healing supervisor alive for as long as the broadcaster.
    _supervisor: std::thread::JoinHandle<()>,
}

impl MdnsBroadcaster {
    pub fn new(device_id: DeviceId, device_name: String, port: u16) -> Result<Self, GemaCastError> {
        // Start once synchronously so genuine configuration errors still reach
        // the caller instead of being swallowed by the supervisor.
        let first = start_broadcaster(&device_id, &device_name, port)?;

        let _supervisor = std::thread::spawn(move || {
            let mut daemon = Some(first);
            loop {
                std::thread::sleep(Duration::from_secs(15));

                // get_ip_check_interval() is a side-effect free round trip: it
                // fails as soon as the library's internal thread is gone.
                let healthy = daemon
                    .as_ref()
                    .map(|d| d.get_ip_check_interval().is_ok())
                    .unwrap_or(false);
                if healthy {
                    continue;
                }

                // mdns-sd runs its own thread, and older releases could panic
                // while building a packet (assertion `s.len() < 64` in
                // dns_parser when a neighbour announces an over-long name).
                // When that thread dies the daemon silently stops answering
                // queries, so telephones can no longer find this PC. Rebuild
                // it instead of staying invisible.
                tracing::warn!("mDNS broadcaster thread died; restarting");
                daemon = None;
                for attempt in 1..=3u32 {
                    match start_broadcaster(&device_id, &device_name, port) {
                        Ok(fresh) => {
                            tracing::info!("mDNS broadcaster restarted (attempt {attempt})");
                            daemon = Some(fresh);
                            break;
                        }
                        Err(error) => {
                            tracing::warn!("mDNS broadcaster restart failed: {error}");
                            std::thread::sleep(Duration::from_secs(5));
                        }
                    }
                }
            }
        });

        Ok(Self { _supervisor })
    }
}

pub struct MdnsListener;

impl MdnsListener {
    pub async fn run(
        incoming_message_tx: tokio::sync::mpsc::Sender<(ControlMessage, std::net::SocketAddr)>,
    ) -> Result<(), GemaCastError> {
        // A browse stream ends when the library daemon thread dies. Recreate it
        // and keep discovering instead of going deaf until the app restarts.
        // The instance label is shortened for DNS, so remember which fullname
        // belongs to which device id to report removals correctly.
        let mut resolved_names: HashMap<String, String> = HashMap::new();
        loop {
            let daemon = match ServiceDaemon::new() {
                Ok(daemon) => daemon,
                Err(error) => {
                    tracing::warn!("mDNS listener daemon failed: {error}; retrying in 5s");
                    tokio::time::sleep(Duration::from_secs(5)).await;
                    continue;
                }
            };

            let receiver = match daemon.browse(SERVICE_TYPE) {
                Ok(receiver) => receiver,
                Err(error) => {
                    tracing::warn!("mDNS browse failed: {error}; retrying in 5s");
                    tokio::time::sleep(Duration::from_secs(5)).await;
                    continue;
                }
            };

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
                            resolved_names.insert(
                                info.get_fullname().to_string(),
                                device_id_str.clone(),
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
                        // Prefer the id we learnt when the service was resolved;
                        // the instance label alone is truncated for DNS.
                        let device_id_str = resolved_names
                            .remove(&fullname)
                            .unwrap_or_else(|| {
                                // Extract instance name (e.g. `device_id._gemacast._tcp.local.`)
                                fullname
                                    .strip_suffix(&format!(".{}", service_type))
                                    .unwrap_or(&fullname)
                                    .to_string()
                            });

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

            // Stream closed: the daemon thread is gone. Drop the handle, wait a
            // moment and rebuild so discovery comes back on its own.
            tracing::warn!("mDNS browse stream closed; restarting listener");
            drop(daemon);
            tokio::time::sleep(Duration::from_secs(3)).await;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn mdns_instance_label_never_exceeds_a_dns_label() {
        let pc_style = format!("PC_{}", "a".repeat(64));
        let label = instance_label(&pc_style);
        assert_eq!(label.len(), 32);
        assert!(label.len() <= 63);
        assert_eq!(instance_label("short-id"), "short-id");
    }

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
