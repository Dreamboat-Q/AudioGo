use async_trait::async_trait;
use gemacast_core::domain::types::DeviceId;
use std::net::SocketAddr;

/// Notifies a connected device through its authenticated WebSocket control channel.
///
/// **Production**: [`crate::adapters::MultiTransportDeviceNotifier`].
/// **Tests**: [`crate::testing::mocks::MockDeviceNotifier`] that records calls.
#[async_trait]
pub trait DeviceNotifier: Send + Sync {
    /// Notify a device to disconnect through the authenticated WebSocket channel.
    async fn notify_disconnect(&self, device_id: &DeviceId, addr: Option<SocketAddr>);
}
