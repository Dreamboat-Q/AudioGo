use gemacast_core::domain::types::DeviceId;
use gemacast_core::network::{NetworkInterfaces, Ports};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use tokio::net::UdpSocket;

pub struct SubnetProbe;

impl SubnetProbe {
    pub async fn run(socket: Arc<UdpSocket>, device_id: DeviceId, is_streaming: Arc<AtomicBool>) {
        let mut interval = tokio::time::interval(tokio::time::Duration::from_millis(5000));
        let payload = gemacast_core::control::messages::ControlMessage::Probe {
            device_id: Some(device_id),
        };

        let Ok(json_bytes) = serde_json::to_vec(&payload) else {
            return;
        };

        loop {
            interval.tick().await;

            // Skip subnet scan while streaming: the phone already knows the
            // streamer's IP, and the 254-packet burst floods the 2.4 GHz channel
            // causing 200ms+ jitter spikes on audio packets.
            if is_streaming.load(Ordering::Relaxed) {
                continue;
            }

            let subnets = Self::collect_local_subnets();
            for (b0, b1, b2) in subnets {
                for host in 1..=254u8 {
                    let target = std::net::SocketAddrV4::new(
                        std::net::Ipv4Addr::new(b0, b1, b2, host),
                        Ports::DISCOVERY,
                    );
                    let _ = socket.send_to(&json_bytes, target).await;
                }
            }
        }
    }

    /// Collects /24 subnets from Wi-Fi station and Android SoftAP interfaces only.
    fn collect_local_subnets() -> Vec<(u8, u8, u8)> {
        let mut subnets = Vec::new();
        for network in NetworkInterfaces::wifi_ipv4_networks() {
            let ip = network.addr();
            if ip.is_loopback() || ip.is_unspecified() {
                continue;
            }
            let octets = ip.octets();
            let subnet = (octets[0], octets[1], octets[2]);
            if !subnets.contains(&subnet) {
                subnets.push(subnet);
            }
        }
        subnets
    }
}
