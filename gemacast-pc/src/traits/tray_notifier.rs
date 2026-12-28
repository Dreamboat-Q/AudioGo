use async_trait::async_trait;
use gemacast_core::domain::types::{DeviceId, TransportType};
use std::net::SocketAddr;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ConnectionApprovalRequest {
    pub request_id: String,
    pub device_id: DeviceId,
    pub name: String,
    pub addr: SocketAddr,
    pub key_fingerprint: String,
    pub pairing_code: String,
    pub replaces_existing_identity: bool,
}

/// Sends UI events to the tray event loop.
///
/// **Production**: [`crate::adapters::EventLoopTrayNotifier`] wrapping `EventLoopProxy<TrayEvent>`.
/// **Tests**: [`crate::testing::mocks::MockTrayNotifier`] that records calls.
#[async_trait]
pub trait TrayNotifier: Send + Sync {
    /// Ask the PC user to approve a first-time LAN player.
    async fn request_connection_approval(&self, request: ConnectionApprovalRequest) -> bool;

    /// A new device connected (or reconnected at a new address).
    fn notify_device_discovered(
        &self,
        device_id: DeviceId,
        name: String,
        addr: SocketAddr,
        transport: Option<TransportType>,
    );

    /// A device disconnected or was evicted.
    fn notify_device_lost(&self, device_id: DeviceId, addr: SocketAddr);

    /// An unrecoverable background error occurred.
    fn notify_fatal_error(&self, message: String);

    /// The background engine has finished shutting down.
    fn notify_shutdown_complete(&self);
}
