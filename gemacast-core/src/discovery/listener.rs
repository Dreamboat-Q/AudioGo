fn multicast_membership_delta(
    joined: &HashSet<Ipv4Addr>,
    desired: &HashSet<Ipv4Addr>,
) -> (Vec<Ipv4Addr>, Vec<Ipv4Addr>) {
    let added = desired.difference(joined).copied().collect();
    let removed = joined.difference(desired).copied().collect();
    (added, removed)
}

use crate::control::messages::ControlMessage;
use crate::domain::error::{GemaCastError, NetworkError};
use crate::network::{NetworkInterfaces, Ports};
use std::collections::HashSet;
use std::net::{Ipv4Addr, SocketAddrV4};
use std::sync::Arc;
use std::time::Duration;
use tokio::net::UdpSocket;
use tokio::sync::mpsc;
use tokio::time::{MissedTickBehavior, interval};

const MULTICAST_REFRESH_INTERVAL: Duration = Duration::from_secs(3);
const DISCOVERY_MULTICAST: Ipv4Addr = Ipv4Addr::new(224, 0, 0, 124);

pub struct PresenceListener {
    pub socket: Arc<UdpSocket>,
    incoming_message_tx: mpsc::Sender<(ControlMessage, std::net::SocketAddr)>,
    wifi_only: bool,
}

impl PresenceListener {
    pub async fn new(
        incoming_message_tx: mpsc::Sender<(ControlMessage, std::net::SocketAddr)>,
    ) -> Result<Self, GemaCastError> {
        Self::new_with_interface_policy(incoming_message_tx, false).await
    }

    pub async fn new_wifi_only(
        incoming_message_tx: mpsc::Sender<(ControlMessage, std::net::SocketAddr)>,
    ) -> Result<Self, GemaCastError> {
        Self::new_with_interface_policy(incoming_message_tx, true).await
    }

    async fn new_with_interface_policy(
        incoming_message_tx: mpsc::Sender<(ControlMessage, std::net::SocketAddr)>,
        wifi_only: bool,
    ) -> Result<Self, GemaCastError> {
        tracing::info!("Initializing PresenceListener");
        let addr = SocketAddrV4::new(Ipv4Addr::UNSPECIFIED, Ports::DISCOVERY);
        let socket = socket2::Socket::new(
            socket2::Domain::IPV4,
            socket2::Type::DGRAM,
            Some(socket2::Protocol::UDP),
        )
        .map_err(|e| NetworkError::SocketBindFailed {
            addr: addr.to_string(),
            source: e,
        })?;

        socket.set_reuse_address(true).ok();
        #[cfg(not(windows))]
        socket.set_reuse_port(true).ok();

        socket
            .bind(&addr.into())
            .map_err(|e| NetworkError::SocketBindFailed {
                addr: addr.to_string(),
                source: e,
            })?;

        socket.set_nonblocking(true).ok();
        let socket =
            UdpSocket::from_std(socket.into()).map_err(|e| NetworkError::SocketBindFailed {
                addr: addr.to_string(),
                source: e,
            })?;

        // Membership is refreshed in the receive loop so Wi-Fi and hotspot route changes
        // do not leave multicast bound only to the interface active at startup.

        Ok(Self {
            incoming_message_tx,
            socket: Arc::new(socket),
            wifi_only,
        })
    }

    pub async fn run_receive_loop(&self) -> Result<(), GemaCastError> {
        tracing::info!("Starting UDP presence receive loop");
        let mut buff = vec![0u8; 2048];
        let mut joined_interfaces = HashSet::new();
        let mut refresh = interval(MULTICAST_REFRESH_INTERVAL);
        refresh.set_missed_tick_behavior(MissedTickBehavior::Skip);

        loop {
            tokio::select! {
                _ = refresh.tick() => {
                    self.refresh_multicast_memberships(&mut joined_interfaces);
                }
                result = self.socket.recv_from(&mut buff) => {
                    let (len, remote_addr) = match result {
                        Ok(result) => result,
                        Err(_error) => continue,
                    };
                    match serde_json::from_slice::<ControlMessage>(&buff[..len]) {
                        Ok(message) => {
                            if self.incoming_message_tx.send((message, remote_addr)).await.is_err() {
                                break;
                            }
                        }
                        Err(_error) => continue,
                    }
                }
            }
        }

        Ok(())
    }

    fn refresh_multicast_memberships(&self, joined: &mut HashSet<Ipv4Addr>) {
        let addresses = if self.wifi_only {
            NetworkInterfaces::wifi_multicast_ipv4_addresses()
        } else {
            NetworkInterfaces::multicast_ipv4_addresses()
        };
        let desired: HashSet<_> = addresses.into_iter().collect();

        let (added, stale) = multicast_membership_delta(joined, &desired);
        for interface in stale {
            if let Err(error) = self
                .socket
                .leave_multicast_v4(DISCOVERY_MULTICAST, interface)
            {
                tracing::debug!(%interface, %error, "Could not leave stale discovery multicast interface");
            }
            joined.remove(&interface);
        }

        for interface in added {
            match self
                .socket
                .join_multicast_v4(DISCOVERY_MULTICAST, interface)
            {
                Ok(()) => {
                    joined.insert(interface);
                    tracing::debug!(%interface, "Joined discovery multicast on network interface");
                }
                Err(error) => {
                    // Retry next refresh: a newly detected adapter may not be fully
                    // configured yet, especially during Wi-Fi and hotspot transitions.
                    tracing::debug!(%interface, %error, "Could not join discovery multicast interface; will retry");
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn membership_delta_only_changes_interfaces_that_differ() {
        let current: HashSet<_> = [
            Ipv4Addr::new(192, 168, 1, 10),
            Ipv4Addr::new(192, 168, 42, 1),
        ]
        .into_iter()
        .collect();
        let desired: HashSet<_> = [Ipv4Addr::new(192, 168, 1, 10), Ipv4Addr::new(10, 0, 0, 4)]
            .into_iter()
            .collect();

        let (added, removed) = multicast_membership_delta(&current, &desired);
        assert_eq!(added, vec![Ipv4Addr::new(10, 0, 0, 4)]);
        assert_eq!(removed, vec![Ipv4Addr::new(192, 168, 42, 1)]);

        let (added, removed) = multicast_membership_delta(&current, &current);
        assert!(added.is_empty());
        assert!(removed.is_empty());
    }

    #[test]
    fn discovery_multicast_group_is_link_local_scope() {
        assert_eq!(DISCOVERY_MULTICAST, Ipv4Addr::new(224, 0, 0, 124));
        assert_eq!(MULTICAST_REFRESH_INTERVAL, Duration::from_secs(3));
    }

    #[test]
    fn membership_refresh_tracks_additions_and_removals() {
        let initial = [
            Ipv4Addr::new(192, 168, 1, 10),
            Ipv4Addr::new(192, 168, 42, 1),
        ];
        let current: HashSet<_> = initial.into_iter().collect();
        let desired: HashSet<_> = [Ipv4Addr::new(192, 168, 1, 10), Ipv4Addr::new(10, 0, 0, 4)]
            .into_iter()
            .collect();
        let added: HashSet<_> = desired.difference(&current).copied().collect();
        let removed: HashSet<_> = current.difference(&desired).copied().collect();
        assert_eq!(added, [Ipv4Addr::new(10, 0, 0, 4)].into_iter().collect());
        assert_eq!(
            removed,
            [Ipv4Addr::new(192, 168, 42, 1)].into_iter().collect()
        );
    }
}
