use crate::domain::types::{AudioSource, DeviceId};
use std::net::SocketAddr;
use tokio::sync::oneshot;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct StreamSessionFailure {
    pub device_id: DeviceId,
    pub generation: u64,
}

#[cfg(test)]
pub(crate) type SessionInspection = (SocketAddr, AudioSource, Option<i32>);

/// Commands accepted by the streamer audio engine.
pub enum AudioStreamCommand {
    Subscribe {
        device_id: DeviceId,
        generation: u64,
        target_addr: SocketAddr,
        source: Option<AudioSource>,
        bitrate: Option<i32>,
        /// User's quality floor in bits/s; the adaptive encoder never drops below it.
        floor_bps: Option<i32>,
        reply: oneshot::Sender<Result<(), String>>,
    },
    Unsubscribe {
        device_id: DeviceId,
        reply: oneshot::Sender<Result<(), String>>,
    },
    ChangeSource {
        device_id: DeviceId,
        source: AudioSource,
        reply: oneshot::Sender<Result<(), String>>,
    },
    ChangeBitrate {
        device_id: DeviceId,
        bitrate: Option<i32>,
        /// User's quality floor in bits/s; the adaptive encoder never drops below it.
        floor_bps: Option<i32>,
        reply: oneshot::Sender<Result<(), String>>,
    },
    #[cfg(test)]
    InspectSession {
        device_id: DeviceId,
        reply: oneshot::Sender<Option<SessionInspection>>,
    },
    Shutdown {
        reply: oneshot::Sender<Result<(), String>>,
    },
}
