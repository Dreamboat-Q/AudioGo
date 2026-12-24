use gemacast_core::domain::types::{DeviceId, DiscoveredDevice};

pub trait FrontendNotifier: Send + Sync {
    fn emit_streamer_discovered(&self, device: DiscoveredDevice);

    fn emit_streamer_timeout(&self, streamer_id: &DeviceId);

    fn emit_force_disconnect(&self);

    fn emit_link_lost(&self);

    fn emit_link_recovered(&self, device_registered: Option<bool>);

    fn emit_link_recovery_gave_up(&self);

    fn emit_streamer_connected(&self, ip: String);

    fn emit_auto_resumed(&self, ip: String, streamer_device_id: String);

    /// `dropped_frames` / `replayed_frames` are the session's running
    /// continuity counters: audio thrown away instead of played, and audio
    /// played twice to refill. They are what a listener hears as a swallowed
    /// or repeated syllable, so they are shown rather than logged.
    #[allow(clippy::too_many_arguments)]
    fn emit_audio_telemetry(
        &self,
        latency: f32,
        is_active: bool,
        jitter_ms: f32,
        target_ms: f32,
        loss_pct: f32,
        dropped_frames: u32,
        replayed_frames: u32,
    );

    fn emit_output_buffer_ms(&self, output_buffer_ms: Option<f32>);

    fn emit_playback_error(&self, error: String);

    fn emit_network_rtt(&self, rtt_ms: f32);

    fn emit_ws_disconnect(&self);

    fn emit_ws_error(&self, message: String);

    fn emit_pc_volume_changed(&self, level: f32, muted: bool);

    fn emit_service_command(&self, command: String);
}
