use gemacast_core::domain::types::{DeviceId, JitterConfig, NetworkLink};
use std::net::IpAddr;

/// Parameters for starting a new audio playback session.
#[derive(Debug, Clone)]
pub struct SessionParams {
    pub jitter_config: JitterConfig,
    pub exclusive_mode: bool,
    pub target_ip: Option<IpAddr>,
    pub device_id: String,
    pub bitrate: Option<i32>,
    /// Gain applied before the Android output stream is activated.
    pub initial_volume: f32,
    /// Effective network link for the session, used for runtime link-aware
    /// jitter policy (e.g. reorder tolerance). Derived from the connect-time
    /// [`LinkPair`]'s `effective_link()`.
    pub network_link: NetworkLink,
}

/// Snapshot of an active session's metadata.
#[derive(Debug, Clone)]
pub struct SessionInfo {
    pub exclusive_mode: bool,
    pub exclusive_granted: bool,
    pub is_playing: bool,
    pub bitrate: Option<i32>,
    pub jitter_config: JitterConfig,
    pub target_ip: Option<IpAddr>,
    pub device_id: String,
    pub network_link: NetworkLink,
}

/// Simplified network interface info, decoupled from `netdev::Interface`.
#[derive(Debug, Clone)]
pub struct InterfaceInfo {
    pub name: String,
    pub mac_addr: Option<String>,
    pub ipv4: Vec<std::net::Ipv4Addr>,
    pub ipv6: Vec<std::net::Ipv6Addr>,
    pub is_wifi: bool,
}

/// Parameters for connecting to a streamer.
#[derive(Debug, Clone)]
pub struct ConnectParams {
    pub ip: String,
    pub device_id: DeviceId,
    pub device_name: String,
    /// Paired PC identity from LAN discovery. Allows the background service to
    /// recognise the same PC after a DHCP address change and rebind the active
    /// session without waiting for the WebView to come back to the foreground.
    pub streamer_device_id: Option<String>,
    pub streamer_device_name: Option<String>,
    pub exclusive_mode: bool,
    pub jitter_config: JitterConfig,
    pub bitrate: Option<i32>,
    /// Pre-detected phone network link (from discovery service).
    pub phone_network_link: Option<NetworkLink>,
}

/// Parameters for resuming audio playback after an HTTPS reconnect.
#[derive(Debug, Clone)]
pub struct ResumeParams {
    pub ip: IpAddr,
    pub device_id: DeviceId,
    pub device_name: String,
}
