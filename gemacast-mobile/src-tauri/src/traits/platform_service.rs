use gemacast_core::domain::types::DeviceId;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PlaybackState {
    Playing,
    Paused,
    /// Stream is still connected and inside its session, but the PC source is
    /// silent so the output stream is suspended. Keeps playback locks and only
    /// mirrors PAUSED to the MediaSession so glasses double-tap stays a PLAY.
    SourceIdle,
    /// PC link dropped while Wi-Fi is still up (e.g. the PC rebooted). Keep
    /// the foreground service, wake/Wi-Fi/multicast locks and a PLAYING
    /// MediaSession alive so the phone does not auto-pause and the returning
    /// PC's Presence immediately rebuilds playback, including with the screen
    /// off.
    Reconnecting,
    Stopped,
}

/// Platform-specific operations (Android JNI, foreground service, file I/O).
///
/// **Production**: [`crate::adapters::NativePlatformService`]
/// **Tests**: [`crate::testing::mocks::MockPlatformService`]
pub trait PlatformService: Send + Sync {
    /// Get the active transport type string (e.g. `"WIFI|ADB_ON"`).
    ///
    /// Returns `Err` on non-Android platforms or if JNI fails.
    fn get_transport_type(&self) -> Result<String, String>;

    /// Return the Android Keystore-backed P-256 public key.
    fn device_public_key(&self) -> Result<String, String>;

    /// Sign one device-authentication transcript without exporting the key.
    fn sign_device_auth(&self, transcript: &[u8]) -> Result<String, String>;

    /// Return the app-private certificate pin for a previously approved PC.
    fn trusted_pc_fingerprint(&self, pc_id: &DeviceId) -> Result<Option<String>, String>;

    /// Return the IDs of all PCs with a locally stored certificate pin.
    fn paired_pc_ids(&self) -> Result<Vec<DeviceId>, String>;

    /// Ask the phone user to compare the PC's pairing code.
    fn confirm_pc_identity(
        &self,
        pc_id: &DeviceId,
        pc_name: &str,
        fingerprint: &str,
        pairing_code: &str,
        requires_approval: bool,
    ) -> Result<bool, String>;

    /// Persist the staged PC certificate pin after pairing and stream startup.
    fn remember_pc_identity(&self, pc_id: &DeviceId, fingerprint: &str) -> Result<(), String>;

    /// Remove one PC certificate pin so the next connection requires phone
    /// confirmation again.
    fn forget_pc_identity(&self, pc_id: &DeviceId) -> Result<(), String>;

    /// Synchronize the Android foreground service state.
    fn sync_service(&self, state: PlaybackState, is_exclusive: bool);

    /// Set or clear the streaming-active flag file in the app cache directory.
    fn set_streaming_flag(&self, active: bool);

    /// Persist the live control-session token used to authenticate the
    /// phone -> PC microphone TCP handshake. Default no-op for mocks/desktop.
    fn set_microphone_session_token(&self, _pc_id: &DeviceId, _host: &str, _token: &str) {}
}
