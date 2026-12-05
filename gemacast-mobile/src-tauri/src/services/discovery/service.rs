//! Pure service functions for discovery, decoupled from Tauri.
//!
//! These functions take trait references as parameters, making the
//! transport classification and network identity logic fully testable.

use crate::traits::{NetworkInfoProvider, PlatformService};
use gemacast_core::domain::types::{DeviceId, NetworkLink};

/// Network state returned to the frontend.
#[derive(serde::Serialize)]
#[serde(rename_all = "camelCase")]
pub struct NetworkState {
    pub local_ip: String,
    pub network_id: String,
    pub wifi_available: bool,
}

pub struct DiscoveryService<'a> {
    network: &'a dyn NetworkInfoProvider,
    platform: &'a dyn PlatformService,
}

impl<'a> DiscoveryService<'a> {
    pub fn new(network: &'a dyn NetworkInfoProvider, platform: &'a dyn PlatformService) -> Self {
        Self { network, platform }
    }

    pub fn local_ip(&self) -> Result<String, String> {
        get_local_ip(self.network)
    }

    pub fn network_identifier(&self) -> Result<String, String> {
        get_network_identifier(self.network, self.platform)
    }

    pub fn connection_status(&self) -> Result<bool, String> {
        get_connection_status(self.network, self.platform)
    }

    pub fn network_state(&self) -> Result<NetworkState, String> {
        get_network_state(self.network, self.platform)
    }

    pub fn forget_pc_identity(&self, pc_id: &DeviceId) -> Result<(), String> {
        forget_pc_identity(self.platform, pc_id)
    }

    pub fn paired_pc_ids(&self) -> Result<Vec<DeviceId>, String> {
        paired_pc_ids(self.platform)
    }

    pub fn phone_link(&self) -> NetworkLink {
        detect_phone_link(self.network, self.platform)
    }
}

/// Get the local IP address as a string.
fn get_local_ip(network: &dyn NetworkInfoProvider) -> Result<String, String> {
    network.get_local_ip().map(|ip| ip.to_string())
}

/// Build a network identifier from the default interface and Android active-network handle.
///
/// The handle changes when Android switches active networks, even if DHCP assigns
/// the same local IP and the phone keeps the same Wi-Fi interface and MAC address.
fn get_network_identifier(
    network: &dyn NetworkInfoProvider,
    platform: &dyn PlatformService,
) -> Result<String, String> {
    let iface = network.get_default_interface()?;
    let mac = iface
        .mac_addr
        .unwrap_or_else(|| "00:00:00:00:00:00".to_string());
    let ip = if let Some(ip) = iface.ipv4.first() {
        std::net::IpAddr::V4(*ip).to_string()
    } else if let Some(ip) = iface.ipv6.first() {
        std::net::IpAddr::V6(*ip).to_string()
    } else {
        "no-ip".to_string()
    };
    let network_handle = platform
        .get_transport_type()
        .ok()
        .and_then(|transport| transport.split('|').nth(3).map(str::to_owned))
        .unwrap_or_else(|| "NET_UNKNOWN".to_string());
    Ok(format!("{}_{}_{}_{}", iface.name, mac, ip, network_handle))
}

/// Tethering state reported by the Android layer, third field of the transport
/// The Android active network may be the hotspot host's upstream (often cellular),
/// so the Wi-Fi hotspot itself is detected from its SoftAP interface.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum WifiHotspotState {
    Hotspot,
    None,
}

/// Parse the tether field out of a transport string. Absent field → `None`, so
/// an older Kotlin layer that does not send it still behaves as before.
impl WifiHotspotState {
    pub fn from_transport(transport: &str) -> Self {
        match transport.split('|').nth(2).unwrap_or("") {
            "HOTSPOT" => Self::Hotspot,
            _ => Self::None,
        }
    }
}

/// Determine whether a wireless Wi-Fi/LAN path is available.
fn get_connection_status(
    network: &dyn NetworkInfoProvider,
    platform: &dyn PlatformService,
) -> Result<bool, String> {
    let mut wifi_available = false;

    // Platform-specific transport detection (Android JNI)
    if let Ok(transport_str) = platform.get_transport_type() {
        wifi_available = false;
        // Wi-Fi/LAN is the only supported phone-to-PC transport.
        let network_type = transport_str.split('|').next().unwrap_or("");
        for transport in network_type.split(',') {
            if transport == "WIFI" || transport.starts_with("WIFI:") {
                wifi_available = true;
            }
        }

        // A phone-hosted Wi-Fi hotspot is also a supported wireless LAN path.
        match WifiHotspotState::from_transport(&transport_str) {
            WifiHotspotState::Hotspot => wifi_available = true,
            WifiHotspotState::None => {}
        }
    }

    // Enrich with interface classification
    let interfaces = network.get_interfaces();
    for iface in interfaces {
        if iface.is_wifi && !iface.ipv4.is_empty() {
            wifi_available = true;
        }
    }

    Ok(wifi_available)
}

/// Get a combined network state snapshot.
fn get_network_state(
    network: &dyn NetworkInfoProvider,
    platform: &dyn PlatformService,
) -> Result<NetworkState, String> {
    let local_ip = network
        .get_local_ip()
        .map(|ip| ip.to_string())
        .unwrap_or_else(|_| "127.0.0.1".to_string());

    let network_id = get_network_identifier(network, platform).unwrap_or_else(|_| local_ip.clone());

    let wifi_available = get_connection_status(network, platform).unwrap_or(true);

    Ok(NetworkState {
        local_ip,
        network_id,
        wifi_available,
    })
}

/// Remove one locally stored PC certificate pin.
fn forget_pc_identity(platform: &dyn PlatformService, pc_id: &DeviceId) -> Result<(), String> {
    platform.forget_pc_identity(pc_id)
}

/// Return the locally stored PC identities used by the paired-PC settings UI.
fn paired_pc_ids(platform: &dyn PlatformService) -> Result<Vec<DeviceId>, String> {
    platform.paired_pc_ids()
}

/// Detect the phone's network link type from platform transport info.
///
/// Uses the Android Wi-Fi frequency and SoftAP interface to describe the phone's
/// wireless LAN link quality.
fn detect_phone_link(
    network: &dyn NetworkInfoProvider,
    platform: &dyn PlatformService,
) -> NetworkLink {
    let transport_str = platform.get_transport_type().unwrap_or_default();
    tracing::info!(
        transport = %transport_str,
        "Detecting phone network link"
    );

    // Wi-Fi/LAN is the only supported phone-to-PC connection mode.
    if !transport_str.is_empty() {
        // A hotspot answers before the STA frequency is read, because those two
        // radios are not the same link. In Wi-Fi+hotspot concurrent mode
        // `WifiInfo.getFrequency()` reports the *upstream* channel this phone is
        // a client of, which says nothing about the AP the PC is attached to.
        //
        // We report `WifiUnknown` rather than assuming a band, and that is what
        // makes the band knowable at all: the PC *is* a client of this AP, so it
        // measures the real channel (`netsh wlan show interfaces` and friends)
        // and `LinkPair::effective_link()` resolves the pair in the PC's favour —
        // its rule 3 returns `Wifi5Ghz` when the other side is `WifiUnknown`.
        // Asserting `Wifi2_4Ghz` here would instead hit rule 2 and let a guess
        // override that measurement, costing latency on a clean 5 GHz hotspot.
        if WifiHotspotState::from_transport(&transport_str) == WifiHotspotState::Hotspot {
            tracing::info!(
                link = ?NetworkLink::WifiUnknown,
                "Phone link detected (Wi-Fi hotspot; band is measured by the PC side)"
            );
            return NetworkLink::WifiUnknown;
        }

        let parts: Vec<&str> = transport_str.split('|').collect();
        let network_type = parts.first().unwrap_or(&"");

        let mut best_wifi: Option<(NetworkLink, u32)> = None;

        for transport in network_type.split(',') {
            // "WIFI:5180" → parse frequency in MHz
            if let Some(freq_str) = transport.strip_prefix("WIFI:") {
                if let Ok(freq) = freq_str.parse::<u32>() {
                    let link = if freq >= 4000 {
                        NetworkLink::Wifi5Ghz
                    } else {
                        NetworkLink::Wifi2_4Ghz
                    };
                    best_wifi = Some((link, freq));
                } else if best_wifi.is_none() {
                    best_wifi = Some((NetworkLink::WifiUnknown, 0));
                }
            } else if transport == "WIFI" && best_wifi.is_none() {
                best_wifi = Some((NetworkLink::WifiUnknown, 0));
            }
        }

        if let Some((link, freq)) = best_wifi {
            if freq > 0 {
                tracing::info!(
                    ?link,
                    freq_mhz = freq,
                    "Phone link detected (WiFi frequency)"
                );
            } else {
                tracing::info!(?link, "Phone link detected (WiFi, no freq)");
            }
            return link;
        }
    }

    // Fallback: check Wi-Fi interfaces only.
    let interfaces = network.get_interfaces();
    for iface in interfaces {
        if iface.is_wifi && !iface.ipv4.is_empty() {
            tracing::info!(link = ?NetworkLink::WifiUnknown, iface = %iface.name, "Phone link detected (interface)");
            return NetworkLink::WifiUnknown;
        }
    }

    tracing::warn!("Could not detect phone network link, falling back to Unknown");
    NetworkLink::Unknown
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::testing::mocks::*;
    use crate::traits::InterfaceInfo;

    #[test]
    fn get_network_identifier_formats_correctly() {
        let network = MockNetworkInfoProvider::new().with_default_interface(InterfaceInfo {
            name: "wlan0".to_string(),
            mac_addr: Some("AA:BB:CC:DD:EE:FF".to_string()),
            ipv4: vec!["192.168.1.100".parse().unwrap()],
            ipv6: vec![],
            is_wifi: true,
        });

        let platform = MockPlatformService::new().with_transport_type("WIFI:5180||NONE|NET:1001");
        let result = get_network_identifier(&network, &platform).unwrap();
        assert_eq!(result, "wlan0_AA:BB:CC:DD:EE:FF_192.168.1.100_NET:1001");
    }

    #[test]
    fn get_network_identifier_uses_default_mac_when_missing() {
        let network = MockNetworkInfoProvider::new().with_default_interface(InterfaceInfo {
            name: "eth0".to_string(),
            mac_addr: None,
            ipv4: vec!["10.0.0.1".parse().unwrap()],
            ipv6: vec![],
            is_wifi: false,
        });

        let platform = MockPlatformService::new();
        let result = get_network_identifier(&network, &platform).unwrap();
        assert!(result.contains("00:00:00:00:00:00"));
        assert!(result.ends_with("NET_UNKNOWN"));
    }

    #[test]
    fn network_identifier_changes_when_android_active_network_changes_with_the_same_ip() {
        let network = MockNetworkInfoProvider::new().with_default_interface(InterfaceInfo {
            name: "wlan0".to_string(),
            mac_addr: Some("AA:BB:CC:DD:EE:FF".to_string()),
            ipv4: vec!["192.168.1.100".parse().unwrap()],
            ipv6: vec![],
            is_wifi: true,
        });
        let first_network =
            MockPlatformService::new().with_transport_type("WIFI:5180||NONE|NET:1001");
        let second_network =
            MockPlatformService::new().with_transport_type("WIFI:5180||NONE|NET:1002");

        assert_ne!(
            get_network_identifier(&network, &first_network).unwrap(),
            get_network_identifier(&network, &second_network).unwrap(),
            "An Android active-network switch must trigger discovery rebinding even when IP/MAC stay unchanged"
        );
    }

    #[test]
    fn get_connection_status_parses_wifi_transport() {
        let network = MockNetworkInfoProvider::new();
        let platform = MockPlatformService::new().with_transport_type("WIFI|||NET:1");

        let wifi_available = get_connection_status(&network, &platform).unwrap();
        assert!(wifi_available);
    }

    #[test]
    fn forget_pc_identity_delegates_to_platform() {
        let platform = MockPlatformService::new();
        let pc_id = DeviceId("pc-1".into());
        forget_pc_identity(&platform, &pc_id).unwrap();
        assert!(platform.calls.lock().unwrap().iter().any(|call| {
            matches!(call, PlatformCall::ForgetPcIdentity { pc_id: observed } if observed == &pc_id)
        }));
    }

    #[test]
    fn paired_pc_ids_delegates_to_platform() {
        let expected = vec![DeviceId("pc-1".into()), DeviceId("pc-2".into())];
        let platform = MockPlatformService::new().with_paired_pc_ids(expected.clone());

        assert_eq!(paired_pc_ids(&platform).unwrap(), expected);
        assert!(
            platform
                .calls
                .lock()
                .unwrap()
                .iter()
                .any(|call| matches!(call, PlatformCall::PairedPcIds))
        );
    }

    #[test]
    fn get_connection_status_recognises_wifi_transport() {
        let network = MockNetworkInfoProvider::new();
        let platform = MockPlatformService::new().with_transport_type("WIFI||");

        let wifi_available = get_connection_status(&network, &platform).unwrap();
        assert!(wifi_available);
    }

    #[test]
    fn get_connection_status_does_not_accept_ethernet_as_phone_transport() {
        let network = MockNetworkInfoProvider::new();
        let platform = MockPlatformService::new().with_transport_type("ETHERNET||");

        let wifi_available = get_connection_status(&network, &platform).unwrap();
        assert!(!wifi_available);
    }

    #[test]
    fn get_connection_status_enriches_from_interfaces() {
        let network = MockNetworkInfoProvider::new().with_interfaces(vec![InterfaceInfo {
            name: "wlan0".to_string(),
            mac_addr: None,
            ipv4: vec!["192.168.1.100".parse().unwrap()],
            ipv6: vec![],
            is_wifi: true,
        }]);
        let platform = MockPlatformService::new(); // get_transport_type returns Err

        let wifi_available = get_connection_status(&network, &platform).unwrap();
        assert!(wifi_available);
    }

    #[test]
    fn get_connection_status_parses_combined_transports() {
        let network = MockNetworkInfoProvider::new();
        let platform = MockPlatformService::new().with_transport_type("WIFI,ETHERNET||");

        let wifi_available = get_connection_status(&network, &platform).unwrap();
        assert!(wifi_available);
    }

    #[test]
    fn get_connection_status_handles_wifi_with_frequency() {
        let network = MockNetworkInfoProvider::new();
        let platform = MockPlatformService::new().with_transport_type("WIFI:5180||");

        let wifi_available = get_connection_status(&network, &platform).unwrap();
        assert!(wifi_available, "WIFI:5180 should still enable Wi-Fi/LAN");
    }

    // ---------------------------------------------------------------
    // Wi-Fi hotspot classification
    // ---------------------------------------------------------------

    #[test]
    fn parse_wifi_hotspot_state_reads_the_hotspot_field() {
        assert_eq!(
            WifiHotspotState::from_transport("NONE||HOTSPOT|NET:1"),
            WifiHotspotState::Hotspot
        );
        assert_eq!(
            WifiHotspotState::from_transport("WIFI||"),
            WifiHotspotState::None
        );
        assert_eq!(WifiHotspotState::from_transport(""), WifiHotspotState::None);
    }

    #[test]
    fn a_hotspot_enables_wifi_mode() {
        // The reported bug. A phone's hotspot upstream network is its cellular
        // upstream, so neither WIFI nor ETHERNET is reported and `wifi` used to
        // remain false because Wi-Fi/LAN is the only supported connection.
        let network = MockNetworkInfoProvider::new();
        let platform = MockPlatformService::new().with_transport_type("NONE||HOTSPOT");

        let wifi_available = get_connection_status(&network, &platform).unwrap();
        assert!(wifi_available, "A Wi-Fi hotspot must enable Wi-Fi/LAN");
    }

    #[test]
    fn detect_phone_link_reports_unknown_band_for_a_hotspot_so_the_pc_measurement_wins() {
        // In Wi-Fi+hotspot concurrent mode the STA frequency describes the
        // *upstream* link, not the AP the PC is attached to. Claiming a band here
        // would beat the PC's real channel measurement in `effective_link`.
        let network = MockNetworkInfoProvider::new();
        let platform = MockPlatformService::new().with_transport_type("WIFI:5180||HOTSPOT");

        let link = detect_phone_link(&network, &platform);
        assert_eq!(
            link,
            NetworkLink::WifiUnknown,
            "A hotspot must not assert the upstream STA band as its own"
        );
    }

    #[test]
    fn detect_phone_link_still_reads_the_band_without_a_hotspot() {
        // The guard must be scoped to hotspots only: an ordinary Wi-Fi client
        // still gets its band from the JNI frequency.
        let network = MockNetworkInfoProvider::new();
        let platform = MockPlatformService::new().with_transport_type("WIFI:5180||");

        let link = detect_phone_link(&network, &platform);
        assert_eq!(link, NetworkLink::Wifi5Ghz);
    }

    #[test]
    fn a_hotspot_pair_resolves_to_the_band_the_pc_measured() {
        // End to end over the two crates: phone cannot know the band, PC can,
        // and the pair must land on the PC's measurement rather than a fallback.
        use gemacast_core::domain::types::LinkPair;

        let pair_5 = LinkPair {
            phone: NetworkLink::WifiUnknown,
            pc: NetworkLink::Wifi5Ghz,
        };
        assert_eq!(pair_5.effective_link(), NetworkLink::Wifi5Ghz);

        let pair_24 = LinkPair {
            phone: NetworkLink::WifiUnknown,
            pc: NetworkLink::Wifi2_4Ghz,
        };
        assert_eq!(pair_24.effective_link(), NetworkLink::Wifi2_4Ghz);

        // Neither side could measure: falls back to the conservative Wi-Fi
        // profile, never to the 100 ms-capped cable profile.
        let pair_unknown = LinkPair {
            phone: NetworkLink::WifiUnknown,
            pc: NetworkLink::WifiUnknown,
        };
        assert_eq!(pair_unknown.effective_link(), NetworkLink::WifiUnknown);
    }

    // ---------------------------------------------------------------
    // detect_phone_link
    // ---------------------------------------------------------------

    #[test]
    fn detect_phone_link_uses_wifi_transport() {
        let network = MockNetworkInfoProvider::new();
        let platform = MockPlatformService::new();

        let link = detect_phone_link(&network, &platform);
        assert_eq!(link, NetworkLink::Unknown);
    }

    #[test]
    fn detect_phone_link_wifi_5ghz_frequency() {
        let network = MockNetworkInfoProvider::new();
        let platform = MockPlatformService::new().with_transport_type("WIFI:5180||");

        let link = detect_phone_link(&network, &platform);
        assert_eq!(link, NetworkLink::Wifi5Ghz);
    }

    #[test]
    fn detect_phone_link_wifi_2_4ghz_frequency() {
        let network = MockNetworkInfoProvider::new();
        let platform = MockPlatformService::new().with_transport_type("WIFI:2412||");

        let link = detect_phone_link(&network, &platform);
        assert_eq!(link, NetworkLink::Wifi2_4Ghz);
    }

    #[test]
    fn detect_phone_link_wifi_6ghz_treated_as_5ghz() {
        let network = MockNetworkInfoProvider::new();
        // 6 GHz channel, e.g., 5955 MHz
        let platform = MockPlatformService::new().with_transport_type("WIFI:5955||");

        let link = detect_phone_link(&network, &platform);
        assert_eq!(link, NetworkLink::Wifi5Ghz);
    }

    #[test]
    fn detect_phone_link_wifi_no_frequency() {
        let network = MockNetworkInfoProvider::new();
        let platform = MockPlatformService::new().with_transport_type("WIFI||");

        let link = detect_phone_link(&network, &platform);
        assert_eq!(link, NetworkLink::WifiUnknown);
    }

    #[test]
    fn detect_phone_link_does_not_classify_ethernet_as_a_phone_transport() {
        let network = MockNetworkInfoProvider::new();
        let platform = MockPlatformService::new().with_transport_type("ETHERNET||");

        let link = detect_phone_link(&network, &platform);
        assert_eq!(link, NetworkLink::Unknown);
    }

    #[test]
    fn detect_phone_link_ignores_non_wifi_transport() {
        let network = MockNetworkInfoProvider::new();
        let platform = MockPlatformService::new(); // get_transport_type returns Err

        let link = detect_phone_link(&network, &platform);
        assert_eq!(link, NetworkLink::Unknown);
    }

    #[test]
    fn detect_phone_link_fallback_to_interfaces() {
        let network = MockNetworkInfoProvider::new().with_interfaces(vec![InterfaceInfo {
            name: "wlan0".to_string(),
            mac_addr: None,
            ipv4: vec!["192.168.1.100".parse().unwrap()],
            ipv6: vec![],
            is_wifi: true,
        }]);
        let platform = MockPlatformService::new(); // get_transport_type returns Err

        let link = detect_phone_link(&network, &platform);
        assert_eq!(link, NetworkLink::WifiUnknown);
    }

    #[test]
    fn detect_phone_link_no_info_returns_unknown() {
        let network = MockNetworkInfoProvider::new();
        let platform = MockPlatformService::new(); // get_transport_type returns Err

        let link = detect_phone_link(&network, &platform);
        assert_eq!(link, NetworkLink::Unknown);
    }
}
