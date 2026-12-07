use crate::traits::{InterfaceInfo, NetworkInfoProvider};
use std::net::IpAddr;
use gemacast_core::network::NetworkInterfaces;

/// Network info from the real OS via `netdev` and `gemacast_core::network`.
pub struct NativeNetworkInfoProvider;

impl NetworkInfoProvider for NativeNetworkInfoProvider {
    fn get_local_ip(&self) -> Result<IpAddr, String> {
        #[cfg(target_os = "android")]
        {
            NetworkInterfaces::wifi_primary_ip().map_err(|e| e.to_string())
        }
        #[cfg(not(target_os = "android"))]
        {
            NetworkInterfaces::primary_ip().map_err(|e| e.to_string())
        }
    }

    fn get_default_interface(&self) -> Result<InterfaceInfo, String> {
        #[cfg(target_os = "android")]
        let iface = netdev::get_interfaces()
            .into_iter()
            .find(|iface| {
                gemacast_core::network::InterfaceClassifier::classify(iface).supports_wifi()
                    && !iface.ipv4.is_empty()
            })
            .or_else(|| netdev::get_default_interface().ok())
            .ok_or_else(|| "No active network interface found".to_string())?;

        #[cfg(not(target_os = "android"))]
        let iface = netdev::get_default_interface().map_err(|e| e.to_string())?;

        Ok(to_interface_info(&iface))
    }

    fn get_interfaces(&self) -> Vec<InterfaceInfo> {
        netdev::get_interfaces()
            .iter()
            .map(to_interface_info)
            .collect()
    }
}

fn to_interface_info(iface: &netdev::Interface) -> InterfaceInfo {
    let capabilities = gemacast_core::network::InterfaceClassifier::classify(iface);
    InterfaceInfo {
        name: iface.name.clone(),
        mac_addr: iface.mac_addr.map(|m| m.to_string()),
        ipv4: iface.ipv4.iter().map(|net| net.addr()).collect(),
        ipv6: iface.ipv6.iter().map(|net| net.addr()).collect(),
        is_wifi: capabilities.supports_wifi(),
    }
}
