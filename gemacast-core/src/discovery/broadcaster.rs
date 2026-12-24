use crate::control::messages::ControlMessage;
use crate::domain::error::{GemaCastError, NetworkError};
use crate::network::Ports;
use std::net::{Ipv4Addr, SocketAddrV4};
use std::time::Duration;
use tokio::net::UdpSocket;
use tokio::sync::oneshot;
use tokio::time::sleep;

/// Every host address of one local subnet, used as a unicast presence fallback.
///
/// Many Wi-Fi bridges and mesh nodes silently drop broadcast and multicast
/// towards wireless clients while unicast still flows. Measured on this LAN:
/// the identical presence datagram appeared on the phone instantly when sent
/// unicast, and never arrived when sent to 192.168.0.255 or 255.255.255.255.
/// Without this sweep the phone sits on "scanning for computers" forever even
/// though both ends are healthy.
fn sweep_addresses(network: netdev::ipnet::Ipv4Net) -> Vec<SocketAddrV4> {
    let own = network.addr();
    if own.is_loopback() || own.is_unspecified() || network.prefix_len() < 24 {
        return Vec::new();
    }
    network
        .hosts()
        .take(254)
        .filter(|host| *host != own)
        .map(|host| SocketAddrV4::new(host, Ports::DISCOVERY))
        .collect()
}

fn local_sweep_addresses() -> Vec<SocketAddrV4> {
    let mut addresses: Vec<SocketAddrV4> = Vec::new();
    for interface in crate::network::NetworkInterfaces::all() {
        for network in interface.ipv4.iter() {
            for address in sweep_addresses(*network) {
                if !addresses.contains(&address) {
                    addresses.push(address);
                }
            }
        }
    }
    addresses
}

pub struct PresenceBroadcaster {
    socket: UdpSocket,
    shutdown_rx: oneshot::Receiver<()>,
}

impl PresenceBroadcaster {
    pub async fn new(shutdown_rx: oneshot::Receiver<()>) -> Result<Self, GemaCastError> {
        tracing::info!("Initializing PresenceBroadcaster");
        let addr = SocketAddrV4::new(Ipv4Addr::UNSPECIFIED, 0);

        let socket = socket2::Socket::new(
            socket2::Domain::IPV4,
            socket2::Type::DGRAM,
            Some(socket2::Protocol::UDP),
        )
        .map_err(|e| NetworkError::SocketBindFailed {
            addr: addr.to_string(),
            source: e,
        })?;

        socket
            .bind(&addr.into())
            .map_err(|e| NetworkError::SocketBindFailed {
                addr: addr.to_string(),
                source: e,
            })?;

        socket
            .set_broadcast(true)
            .map_err(NetworkError::EnableBroadcastFailed)?;
        socket.set_multicast_ttl_v4(255).ok();

        socket.set_nonblocking(true).ok();
        let socket =
            UdpSocket::from_std(socket.into()).map_err(|e| NetworkError::SocketBindFailed {
                addr: addr.to_string(),
                source: e,
            })?;

        Ok(Self {
            socket,
            shutdown_rx,
        })
    }

    pub async fn run_broadcast_loop<F, T>(
        mut self,
        mut presence_payload_factory: F,
        mut known_player_addresses: T,
    ) -> Result<(), NetworkError>
    where
        F: FnMut() -> ControlMessage + Send,
        T: FnMut() -> Vec<SocketAddrV4> + Send,
    {
        tracing::info!("Starting UDP presence broadcast loop");
        let mut sweep_tick: u32 = 0;
        loop {
            let broadcast_addrs: Vec<SocketAddrV4> =
                crate::network::NetworkInterfaces::broadcast_addresses()
                    .into_iter()
                    .map(|ip| SocketAddrV4::new(ip, Ports::DISCOVERY))
                    .collect();
            let unicast_addrs = known_player_addresses();
            let broadcast_addr_global =
                SocketAddrV4::new(Ipv4Addr::new(255, 255, 255, 255), Ports::DISCOVERY);
            let multicast_addr = SocketAddrV4::new(Ipv4Addr::new(224, 0, 0, 124), Ports::DISCOVERY);

            let mut payload = presence_payload_factory();
            let json_bytes = serde_json::to_vec(&payload)?;

            // Adaptive rate: when a player is connected, reduce broadcast
            // frequency to avoid flooding 2.4 GHz channels with presence
            // packets that compete with audio for airtime.
            let has_players = !unicast_addrs.is_empty();
            let retry_count = if has_players { 1 } else { 3 };
            let remainder_sleep_ms = if has_players { 4900 } else { 950 };

            sweep_tick = sweep_tick.wrapping_add(1);
            // Idle discovery runs about once a second, so every fifth pass keeps
            // the unicast fallback near 5 s without flooding the LAN.
            let sweep = !has_players && sweep_tick.is_multiple_of(5);

            for _ in 0..retry_count {
                for addr in &broadcast_addrs {
                    let _ = self.socket.send_to(&json_bytes, *addr).await;
                }
                for addr in &unicast_addrs {
                    let _ = self.socket.send_to(&json_bytes, *addr).await;
                }
                let _ = self
                    .socket
                    .send_to(&json_bytes, broadcast_addr_global)
                    .await;
                let _ = self.socket.send_to(&json_bytes, multicast_addr).await;

                if !has_players {
                    tokio::time::sleep(Duration::from_millis(25)).await;
                }
            }

            if sweep {
                for addr in &local_sweep_addresses() {
                    let _ = self.socket.send_to(&json_bytes, *addr).await;
                }
            }

            tokio::select! {
                _ = sleep(Duration::from_millis(remainder_sleep_ms)) => {}
                _ = &mut self.shutdown_rx => {
                    tracing::info!("PresenceBroadcaster shutting down");
                    if let ControlMessage::Presence { ref mut is_offline, .. } = payload {
                        *is_offline = true;
                    }
                    if let Ok(offline_bytes) = serde_json::to_vec(&payload) {
                        for _ in 0..3 {
                            for addr in &broadcast_addrs {
                                let _ = self.socket.send_to(&offline_bytes, *addr).await;
                            }
                            for addr in &unicast_addrs {
                                let _ = self.socket.send_to(&offline_bytes, *addr).await;
                            }
                            let _ = self.socket.send_to(&offline_bytes, broadcast_addr_global).await;
                            let _ = self.socket.send_to(&offline_bytes, multicast_addr).await;
                        }
                    }
                    break;
                }
            }
        }

        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::sweep_addresses;
    use netdev::ipnet::Ipv4Net;
    use std::net::Ipv4Addr;

    #[test]
    fn sweep_covers_the_subnet_except_our_own_address() {
        let network = Ipv4Net::new(Ipv4Addr::new(192, 168, 0, 29), 24).unwrap();
        let addresses = sweep_addresses(network);
        assert_eq!(addresses.len(), 253);
        assert!(
            !addresses
                .iter()
                .any(|address| *address.ip() == Ipv4Addr::new(192, 168, 0, 29))
        );
        assert!(
            addresses
                .iter()
                .any(|address| *address.ip() == Ipv4Addr::new(192, 168, 0, 28))
        );
    }

    #[test]
    fn sweep_ignores_wide_and_loopback_networks() {
        assert!(sweep_addresses(Ipv4Net::new(Ipv4Addr::new(10, 0, 0, 1), 16).unwrap()).is_empty());
        assert!(sweep_addresses(Ipv4Net::new(Ipv4Addr::new(127, 0, 0, 1), 24).unwrap()).is_empty());
    }
}
