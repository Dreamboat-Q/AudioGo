use std::net::{IpAddr, Ipv4Addr, SocketAddr};
use std::sync::Mutex;
use std::time::Instant;

use crate::domain::error::NetworkError;

fn unique_multicast_ipv4_addresses(addresses: impl IntoIterator<Item = Ipv4Addr>) -> Vec<Ipv4Addr> {
    let mut unique = Vec::new();
    for address in addresses {
        if !address.is_loopback() && !address.is_unspecified() && !unique.contains(&address) {
            unique.push(address);
        }
    }
    unique
}

const CACHE_TTL_SECONDS: u64 = 5;

static INTERFACE_CACHE: Mutex<Option<CachedNetworkInterfaces>> = Mutex::new(None);

struct CachedNetworkInterfaces {
    interfaces: Vec<netdev::Interface>,
    refreshed_at: Instant,
}

pub struct NetworkInterfaces;

impl NetworkInterfaces {
    pub fn primary_ip() -> Result<IpAddr, NetworkError> {
        let interfaces = Self::all();

        interfaces
            .iter()
            .flat_map(|interface| interface.ipv4.iter())
            .map(|network| IpAddr::V4(network.addr()))
            .find(|address| !address.is_loopback())
            .or_else(|| {
                interfaces
                    .iter()
                    .flat_map(|interface| interface.ipv6.iter())
                    .map(|network| IpAddr::V6(network.addr()))
                    .find(|address| !address.is_loopback())
            })
            .ok_or(NetworkError::LocalAddressUnavailable)
    }

    pub fn broadcast_addresses() -> Vec<Ipv4Addr> {
        let mut addresses = Vec::new();

        for interface in Self::all() {
            for network in interface.ipv4 {
                let address = network.addr();
                if !address.is_loopback() {
                    Self::add_class_c_broadcast(&mut addresses, address);
                }
            }
        }

        if let Some(address) = Self::default_route_ipv4() {
            Self::add_class_c_broadcast(&mut addresses, address);
        }

        if addresses.is_empty() {
            addresses.push(Ipv4Addr::BROADCAST);
        }

        addresses
    }

    /// IPv4 addresses on every non-loopback interface, used to join LAN discovery
    /// multicast on all active routes instead of only the startup default route.
    pub fn multicast_ipv4_addresses() -> Vec<Ipv4Addr> {
        unique_multicast_ipv4_addresses(
            Self::all()
                .into_iter()
                .flat_map(|interface| interface.ipv4.into_iter().map(|network| network.addr())),
        )
    }

    pub(crate) fn all() -> Vec<netdev::Interface> {
        let mut cache = INTERFACE_CACHE
            .lock()
            .unwrap_or_else(|error| error.into_inner());
        let now = Instant::now();

        if let Some(snapshot) = cache.as_ref()
            && now.duration_since(snapshot.refreshed_at).as_secs() < CACHE_TTL_SECONDS
        {
            return snapshot.interfaces.clone();
        }

        let interfaces = netdev::get_interfaces();
        *cache = Some(CachedNetworkInterfaces {
            interfaces: interfaces.clone(),
            refreshed_at: now,
        });
        interfaces
    }

    pub(crate) fn shares_class_c_subnet(left: Ipv4Addr, right: Ipv4Addr) -> bool {
        let left = left.octets();
        let right = right.octets();
        left[..3] == right[..3]
    }

    fn add_class_c_broadcast(addresses: &mut Vec<Ipv4Addr>, address: Ipv4Addr) {
        let octets = address.octets();
        let broadcast = Ipv4Addr::new(octets[0], octets[1], octets[2], 255);
        if !addresses.contains(&broadcast) {
            addresses.push(broadcast);
        }
    }

    fn default_route_ipv4() -> Option<Ipv4Addr> {
        let socket = std::net::UdpSocket::bind("0.0.0.0:0").ok()?;
        socket.connect("8.8.8.8:80").ok()?;

        match socket.local_addr().ok()? {
            SocketAddr::V4(address) if !address.ip().is_loopback() => Some(*address.ip()),
            _ => None,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn multicast_addresses_exclude_loopback_and_unspecified_and_deduplicate() {
        let addresses = unique_multicast_ipv4_addresses([
            Ipv4Addr::LOCALHOST,
            Ipv4Addr::UNSPECIFIED,
            Ipv4Addr::new(192, 168, 1, 20),
            Ipv4Addr::new(192, 168, 1, 20),
            Ipv4Addr::new(169, 254, 8, 4),
        ]);

        assert_eq!(
            addresses,
            vec![
                Ipv4Addr::new(192, 168, 1, 20),
                Ipv4Addr::new(169, 254, 8, 4),
            ]
        );
    }

    #[test]
    fn class_c_subnet_comparison_requires_the_first_three_octets_to_match() {
        assert!(NetworkInterfaces::shares_class_c_subnet(
            Ipv4Addr::new(192, 168, 42, 1),
            Ipv4Addr::new(192, 168, 42, 254),
        ));
        assert!(!NetworkInterfaces::shares_class_c_subnet(
            Ipv4Addr::new(192, 168, 42, 1),
            Ipv4Addr::new(192, 168, 43, 1),
        ));
    }
}
