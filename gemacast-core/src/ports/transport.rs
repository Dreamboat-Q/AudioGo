//! Port: Audio packet transport abstraction.
//!
//! Defines the [`AudioPacketTransport`] trait that decouples the player's
//! packet receive loop from the Wi-Fi/LAN UDP socket implementation.
//!
//! Production currently has one implementation: UDP over Wi-Fi/LAN. Mock
//! transports are used only by tests. There is no TCP, USB or ADB transport.

use std::net::SocketAddr;

/// Receives audio packets from the network.
///
/// Called ~4800 times/sec at 5ms frame intervals on the player's
/// dedicated network thread. This is the **hottest I/O path** in the system —
/// static dispatch (via generics or enum dispatch) is critical here.
///
/// # Contract
///
/// - Implementations MUST be blocking with a reasonable timeout (100ms–2s).
/// - `buffer` is pre-allocated by the caller; implementations write into it.
/// - Returns `(bytes_read, streamer_address)` on success.
/// - Returns `ErrorKind::WouldBlock` / `ErrorKind::TimedOut` on timeout (not fatal).
/// - Returns `ErrorKind::UnexpectedEof` / `ErrorKind::ConnectionReset` on disconnect (fatal).
pub trait AudioPacketTransport: Send {
    fn receive_audio_packet(&mut self, buffer: &mut [u8]) -> std::io::Result<(usize, SocketAddr)>;
}
