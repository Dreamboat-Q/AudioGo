pub struct InterfaceClassifier;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct InterfaceCapabilities {
    wifi: bool,
}

impl InterfaceCapabilities {
    pub fn supports_wifi(self) -> bool {
        self.wifi
    }
}

impl InterfaceClassifier {
    pub fn classify(interface: &netdev::Interface) -> InterfaceCapabilities {
        let interface_type = interface.if_type;
        let name = interface.name.to_lowercase();

        let cellular = interface_type == netdev::prelude::InterfaceType::Wwanpp
            || interface_type == netdev::prelude::InterfaceType::Wwanpp2
            || ["rmnet", "ccmni", "ppp", "pdp", "wwan", "gnss", "rmnet_data"]
                .iter()
                .any(|marker| name.contains(marker));

        InterfaceCapabilities {
            wifi: !cellular && Self::is_wifi(interface, &name),
        }
    }

    fn is_wifi(interface: &netdev::Interface, name: &str) -> bool {
        interface.if_type == netdev::prelude::InterfaceType::Wireless80211
            || name.contains("wlan")
            || name.contains("wifi")
            || interface
                .ipv4
                .iter()
                .any(|network| Self::is_soft_ap_address(&network.addr()))
            || name.starts_with("ap")
            || ["softap", "swlan", "p2p"]
                .iter()
                .any(|marker| name.contains(marker))
    }

    fn is_soft_ap_address(ip: &std::net::Ipv4Addr) -> bool {
        let octets = ip.octets();
        octets[0] == 192 && octets[1] == 168 && octets[2] == 43
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn interface(
        name: &str,
        interface_type: netdev::prelude::InterfaceType,
        description: Option<&str>,
        friendly_name: Option<&str>,
    ) -> netdev::Interface {
        let mut interface = netdev::Interface::dummy();
        interface.name = name.to_string();
        interface.if_type = interface_type;
        interface.description = description.map(str::to_string);
        interface.friendly_name = friendly_name.map(str::to_string);
        interface
    }

    fn interface_with_ipv4(
        name: &str,
        interface_type: netdev::prelude::InterfaceType,
        address: &str,
    ) -> netdev::Interface {
        let mut interface = interface(name, interface_type, None, None);
        let address = address.parse().unwrap();
        interface.ipv4 = vec![netdev::ipnet::Ipv4Net::new(address, 24).unwrap()];
        interface
    }

    #[test]
    fn native_wireless_interface_is_wifi() {
        let interface = interface(
            "{WIFI-UUID}",
            netdev::prelude::InterfaceType::Wireless80211,
            Some("Intel Wi-Fi 6 AX200"),
            Some("Wi-Fi"),
        );
        assert!(InterfaceClassifier::classify(&interface).supports_wifi());
    }

    #[test]
    fn wlan_name_is_wifi() {
        let interface = interface(
            "wlan0",
            netdev::prelude::InterfaceType::Ethernet,
            None,
            None,
        );
        assert!(InterfaceClassifier::classify(&interface).supports_wifi());
    }

    #[test]
    fn cellular_interface_is_not_wifi() {
        let interface = interface(
            "{WWAN-UUID}",
            netdev::prelude::InterfaceType::Wwanpp,
            Some("Generic Mobile Broadband Adapter"),
            Some("Cellular"),
        );
        assert!(!InterfaceClassifier::classify(&interface).supports_wifi());
    }

    #[test]
    fn standard_ethernet_interface_is_not_wifi() {
        let interface = interface(
            "{ETH-UUID}",
            netdev::prelude::InterfaceType::Ethernet,
            Some("Realtek PCIe GbE Family Controller"),
            Some("Ethernet"),
        );
        assert!(!InterfaceClassifier::classify(&interface).supports_wifi());
    }

    #[test]
    fn usb_and_rndis_interfaces_are_not_wifi_even_on_the_soft_ap_subnet() {
        for name in ["rndis0", "usb0", "eth0"] {
            let interface = interface_with_ipv4(
                name,
                netdev::prelude::InterfaceType::Ethernet,
                "192.168.43.1",
            );
            assert!(
                !InterfaceClassifier::classify(&interface).supports_wifi(),
                "{name} must not be classified as Wi-Fi"
            );
        }
    }

    #[test]
    fn soft_ap_interface_is_wifi() {
        let interface = interface_with_ipv4(
            "ap0",
            netdev::prelude::InterfaceType::Ethernet,
            "192.168.43.1",
        );
        assert!(InterfaceClassifier::classify(&interface).supports_wifi());
    }
}
