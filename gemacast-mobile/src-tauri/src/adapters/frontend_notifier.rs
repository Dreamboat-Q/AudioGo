use crate::traits::FrontendNotifier;
use gemacast_core::domain::types::{DeviceId, DiscoveredDevice};
use tauri::Emitter;

pub struct TauriFrontendNotifier {
    app_handle: tauri::AppHandle,
}

impl TauriFrontendNotifier {
    pub fn new(app_handle: tauri::AppHandle) -> Self {
        Self { app_handle }
    }
}

impl FrontendNotifier for TauriFrontendNotifier {
    fn emit_streamer_discovered(&self, device: DiscoveredDevice) {
        let _ = self.app_handle.emit("streamer-discovered", device);
    }

    fn emit_streamer_timeout(&self, streamer_id: &DeviceId) {
        let _ = self
            .app_handle
            .emit("streamer-timeout", streamer_id.0.clone());
    }

    fn emit_force_disconnect(&self) {
        let _ = self.app_handle.emit("force-disconnect", ());
    }

    fn emit_link_lost(&self) {
        let _ = self.app_handle.emit("link-lost", ());
    }

    fn emit_link_recovered(&self, device_registered: Option<bool>) {
        #[derive(serde::Serialize, Clone)]
        #[serde(rename_all = "camelCase")]
        struct LinkRecovered {
            device_registered: Option<bool>,
        }
        let _ = self
            .app_handle
            .emit("link-recovered", LinkRecovered { device_registered });
    }

    fn emit_link_recovery_gave_up(&self) {
        let _ = self.app_handle.emit("link-recovery-gave-up", ());
    }

    fn emit_streamer_connected(&self, ip: String) {
        let _ = self.app_handle.emit("streamer-connected", ip);
    }

    fn emit_auto_resumed(&self, ip: String, streamer_device_id: String) {
        #[derive(serde::Serialize, Clone)]
        #[serde(rename_all = "camelCase")]
        struct AutoResumed {
            ip: String,
            streamer_device_id: String,
        }
        let _ = self.app_handle.emit(
            "auto-resumed",
            AutoResumed {
                ip,
                streamer_device_id,
            },
        );
    }

    fn emit_audio_telemetry(
        &self,
        latency: f32,
        is_active: bool,
        jitter_ms: f32,
        target_ms: f32,
        loss_pct: f32,
        dropped_frames: u32,
        replayed_frames: u32,
    ) {
        #[derive(serde::Serialize, Clone)]
        #[serde(rename_all = "camelCase")]
        struct AudioTelemetry {
            latency: f32,
            is_active: bool,
            jitter: f32,
            target_ms: f32,
            loss_pct: f32,
            dropped_frames: u32,
            replayed_frames: u32,
        }
        let _ = self.app_handle.emit(
            "audio-telemetry",
            AudioTelemetry {
                latency,
                is_active,
                jitter: jitter_ms,
                target_ms,
                loss_pct,
                dropped_frames,
                replayed_frames,
            },
        );
    }

    fn emit_output_buffer_ms(&self, output_buffer_ms: Option<f32>) {
        let _ = self.app_handle.emit("output-buffer-ms", output_buffer_ms);
    }

    fn emit_playback_error(&self, error: String) {
        let _ = self.app_handle.emit("playback-error", error);
    }

    fn emit_network_rtt(&self, rtt_ms: f32) {
        let _ = self.app_handle.emit("network-rtt", rtt_ms);
    }

    fn emit_ws_disconnect(&self) {
        let _ = self.app_handle.emit("ws-disconnect", ());
    }

    fn emit_ws_error(&self, message: String) {
        let _ = self.app_handle.emit("ws-error", message);
    }

    fn emit_pc_volume_changed(&self, level: f32, muted: bool) {
        #[derive(serde::Serialize, Clone)]
        #[serde(rename_all = "camelCase")]
        struct PcVolumeChanged {
            level: f32,
            muted: bool,
        }

        let _ = self
            .app_handle
            .emit("pc-volume-changed", PcVolumeChanged { level, muted });
    }

    fn emit_service_command(&self, command: String) {
        let _ = self.app_handle.emit("service-command", command);
    }
}
