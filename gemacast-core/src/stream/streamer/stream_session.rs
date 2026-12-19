use crate::domain::types::{AudioSource, TargetId};
use std::net::SocketAddr;

/// Describes one player's active capture subscription.
#[derive(Clone)]
pub(crate) struct StreamSession {
    pub(crate) target_addr: SocketAddr,
    pub(crate) source: AudioSource,
    pub(crate) bitrate: Option<i32>,
    /// User's quality floor in bits/s for this player, if any.
    pub(crate) floor_bps: Option<i32>,
}

impl StreamSession {
    pub(crate) fn new(
        target_addr: SocketAddr,
        source: AudioSource,
        bitrate: Option<i32>,
        floor_bps: Option<i32>,
    ) -> Self {
        Self {
            target_addr,
            source,
            bitrate,
            floor_bps,
        }
    }

    pub(crate) fn target(&self) -> TargetId {
        TargetId::Udp(self.target_addr)
    }

    #[cfg(test)]
    pub(crate) fn inspection(&self) -> (SocketAddr, AudioSource, Option<i32>) {
        (self.target_addr, self.source.clone(), self.bitrate)
    }
}
