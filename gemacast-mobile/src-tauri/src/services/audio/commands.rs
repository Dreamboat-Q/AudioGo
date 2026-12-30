use crate::state::AppState;
use crate::traits::{ConnectParams, ResumeParams};
use gemacast_core::domain::types::DeviceId;
use tauri::State;

/// Playback gain limits. Mirrored by the frontend (`MIN_GAIN_DB` / `MAX_GAIN_DB`
/// in `gemacast-mobile/src/core/persistence.ts`) and by `GainSlider`.
pub const MIN_GAIN_DB: f32 = -20.0;
/// Raised from +24 to +30 on request: the PC capture level is low enough that
/// plain 0 dB is barely audible on the phone, and +24 still left headroom on the
/// table. The soft limiter in `fill_output` keeps +30 from hard-clipping.
pub const MAX_GAIN_DB: f32 = 20.0;

#[tauri::command]
pub async fn notify_streaming_stopped(state: State<'_, AppState>) -> Result<(), String> {
    state.audio.notify_streaming_stopped().await;
    Ok(())
}

/// Tells the Android playback service that a frontend-driven RESUME failed.
///
/// The native service applies PLAYING optimistically before asking Rust, so a
/// failed `start_audio_playback` (PC offline, no remembered route, …) must
/// mirror PAUSED back even though the audio layer never reached a "playing"
/// sync of its own. No-op on platforms without a native playback service.
#[tauri::command]
pub fn sync_native_playback_paused(state: State<'_, AppState>) {
    state
        .platform
        .sync_service(crate::traits::PlaybackState::Paused, false);
}

#[tauri::command]
#[allow(clippy::too_many_arguments)]
pub async fn connect_to_streamer(
    ip: String,
    device_id: DeviceId,
    device_name: String,
    streamer_device_id: Option<String>,
    streamer_device_name: Option<String>,
    exclusive_mode: bool,
    jitter_config: gemacast_core::domain::types::JitterConfig,
    bitrate: Option<i32>,
    state: State<'_, AppState>,
) -> Result<(), String> {
    tracing::info!(
        "[Cmd] connect_to_streamer: ip={}, device={:?}, streamer={:?}, exclusive={}",
        ip,
        device_id,
        streamer_device_id,
        exclusive_mode,
    );
    let phone_link = crate::services::discovery::DiscoveryService::new(
        state.network.as_ref(),
        state.platform.as_ref(),
    )
    .phone_link();

    state
        .audio
        .connect_to_streamer(ConnectParams {
            ip,
            device_id,
            device_name,
            streamer_device_id,
            streamer_device_name,
            exclusive_mode,
            jitter_config,
            bitrate,
            phone_network_link: Some(phone_link),
        })
        .await
}

#[tauri::command]
pub async fn disconnect_from_streamer(
    ip: String,
    device_id: DeviceId,
    state: State<'_, AppState>,
) -> Result<(), String> {
    tracing::info!(
        "[Cmd] disconnect_from_streamer: ip={}, device={:?}",
        ip,
        device_id
    );
    let ip_addr = ip
        .parse()
        .map_err(|e: std::net::AddrParseError| e.to_string())?;
    state
        .audio
        .disconnect_from_streamer(ip_addr, device_id)
        .await
}

#[tauri::command]
pub async fn stop_audio_playback(
    ip: Option<String>,
    device_id: Option<DeviceId>,
    state: State<'_, AppState>,
) -> Result<(), String> {
    tracing::info!(
        "[Cmd] stop_audio_playback: ip={:?}, device={:?}",
        ip,
        device_id
    );
    let ip_parsed = ip
        .map(|s| {
            s.parse()
                .map_err(|e: std::net::AddrParseError| e.to_string())
        })
        .transpose()?;
    state.audio.stop_audio_playback(ip_parsed, device_id).await
}

#[tauri::command]
pub async fn kill_playback(state: State<'_, AppState>) -> Result<(), String> {
    tracing::info!("[Cmd] kill_playback");
    state.audio.kill_playback().await
}

#[tauri::command]
pub async fn enter_pc_reconnect(state: State<'_, AppState>) -> Result<(), String> {
    tracing::info!("[Cmd] enter_pc_reconnect");
    state.audio.enter_pc_reconnect().await
}

#[tauri::command]
pub async fn start_audio_playback(
    ip: Option<String>,
    device_id: Option<DeviceId>,
    device_name: Option<String>,
    state: State<'_, AppState>,
) -> Result<Option<String>, String> {
    tracing::info!(
        "[Cmd] start_audio_playback: ip={:?}, device={:?}",
        ip,
        device_id
    );
    let resume = if let (Some(ip_str), Some(did), Some(dname)) = (ip, device_id, device_name) {
        let ip_addr = ip_str
            .parse()
            .map_err(|e: std::net::AddrParseError| e.to_string())?;
        Some(ResumeParams {
            ip: ip_addr,
            device_id: did,
            device_name: dname,
        })
    } else {
        None
    };
    state.audio.start_audio_playback(resume).await
}

#[tauri::command]
pub async fn update_jitter_config(
    jitter_config: gemacast_core::domain::types::JitterConfig,
    state: State<'_, AppState>,
) -> Result<(), String> {
    tracing::info!(
        "[Cmd] update_jitter_config: min_depth={}ms, cap={}ms, static={:?}",
        jitter_config.min_depth_ms,
        jitter_config.comfort_cap_ms,
        jitter_config.static_target_ms,
    );
    state.audio.update_jitter_config(jitter_config).await
}

#[tauri::command]
pub async fn get_audio_sources(
    ip: String,
    state: State<'_, AppState>,
) -> Result<
    (
        Vec<gemacast_core::domain::types::AudioSource>,
        gemacast_core::domain::types::StreamerCapabilities,
    ),
    String,
> {
    let ip_addr = ip
        .parse()
        .map_err(|e: std::net::AddrParseError| e.to_string())?;
    state.audio.get_audio_sources(ip_addr).await
}

#[tauri::command]
pub async fn probe_streamer(
    ip: String,
    device_id: DeviceId,
    state: State<'_, AppState>,
) -> Result<gemacast_core::control::types::PresenceResponse, String> {
    tracing::info!("[Cmd] probe_streamer: ip={}, device={:?}", ip, device_id);
    let ip_addr = ip
        .parse()
        .map_err(|e: std::net::AddrParseError| e.to_string())?;
    state.audio.probe_streamer(ip_addr, device_id).await
}

#[tauri::command]
pub async fn start_link_recovery(
    ip: String,
    device_id: DeviceId,
    state: State<'_, AppState>,
) -> Result<(), String> {
    tracing::info!(
        "[Cmd] start_link_recovery: ip={}, device={:?}",
        ip,
        device_id
    );
    let ip_addr = ip
        .parse()
        .map_err(|e: std::net::AddrParseError| e.to_string())?;
    state.audio.start_link_recovery(ip_addr, device_id);
    Ok(())
}

#[tauri::command]
pub async fn stop_link_recovery(state: State<'_, AppState>) -> Result<(), String> {
    tracing::info!("[Cmd] stop_link_recovery");
    state.audio.stop_link_recovery();
    Ok(())
}

#[tauri::command]
pub async fn change_audio_source(
    ip: String,
    device_id: DeviceId,
    source: gemacast_core::domain::types::AudioSource,
    state: State<'_, AppState>,
) -> Result<(), String> {
    tracing::info!(
        "[Cmd] change_audio_source: ip={}, device={:?}, source={:?}",
        ip,
        device_id,
        source
    );
    let ip_addr = ip
        .parse()
        .map_err(|e: std::net::AddrParseError| e.to_string())?;
    state
        .audio
        .change_audio_source(ip_addr, device_id, source)
        .await
}

#[tauri::command]
pub async fn change_audio_bitrate(
    ip: String,
    device_id: DeviceId,
    bitrate: Option<i32>,
    min_bitrate: Option<i32>,
    state: State<'_, AppState>,
) -> Result<(), String> {
    tracing::info!(
        "[Cmd] change_audio_bitrate: ip={}, device={:?}, bitrate={:?}, min={:?}",
        ip,
        device_id,
        bitrate,
        min_bitrate
    );
    let ip_addr = ip
        .parse()
        .map_err(|e: std::net::AddrParseError| e.to_string())?;
    state
        .audio
        .change_audio_bitrate(ip_addr, device_id, bitrate, min_bitrate)
        .await
}

#[tauri::command]
pub async fn get_process_list(
    ip: String,
    state: State<'_, AppState>,
) -> Result<Vec<gemacast_core::domain::types::ProcessInfo>, String> {
    let ip_addr = ip
        .parse()
        .map_err(|e: std::net::AddrParseError| e.to_string())?;
    state.audio.get_process_list(ip_addr).await
}

#[tauri::command]
pub async fn establish_websocket(
    streamer_ip: String,
    device_id: String,
    state: State<'_, AppState>,
) -> Result<(), String> {
    tracing::info!(
        "[Cmd] establish_websocket: ip={}, device={}",
        streamer_ip,
        device_id
    );
    let ip_addr = streamer_ip
        .parse()
        .map_err(|e: std::net::AddrParseError| e.to_string())?;
    state.audio.establish_websocket(ip_addr, device_id).await
}

#[tauri::command]
pub fn check_exclusive_support() -> bool {
    gemacast_core::stream::player::PlaybackOutput::supports_exclusive_mode()
}

#[tauri::command]
pub async fn restart_session(
    exclusive_mode: bool,
    state: State<'_, AppState>,
) -> Result<(), String> {
    tracing::info!("[Cmd] restart_session: exclusive_mode={}", exclusive_mode,);
    state.audio.restart_session(exclusive_mode).await
}

fn playback_gain_linear(gain_db: f32) -> Result<f32, String> {
    if !gain_db.is_finite() {
        return Err("Playback gain dB must be finite".to_string());
    }
    let clamped_db = gain_db.clamp(MIN_GAIN_DB, MAX_GAIN_DB);
    Ok(10f32.powf(clamped_db / 20.0))
}

#[tauri::command]
pub async fn set_audio_gain(gain_db: f32, state: State<'_, AppState>) -> Result<(), String> {
    tracing::info!("[Cmd] set_audio_gain: {}dB", gain_db);
    let linear = playback_gain_linear(gain_db)?;
    state.audio.set_volume(linear).await
}

#[tauri::command]
pub async fn set_match_pc_volume(enabled: bool, state: State<'_, AppState>) -> Result<(), String> {
    tracing::info!("[Cmd] set_match_pc_volume: {}", enabled);
    state.audio.set_match_pc_volume(enabled).await
}

#[tauri::command]
pub async fn apply_playback_settings(
    gain_db: f32,
    match_pc_volume: bool,
    state: State<'_, AppState>,
) -> Result<(), String> {
    let linear = playback_gain_linear(gain_db)?;
    tracing::info!(
        "[Cmd] apply_playback_settings: gain_db={}, linear={:.4}, match_pc_volume={}",
        gain_db,
        linear,
        match_pc_volume
    );
    state
        .audio
        .apply_playback_settings(linear, match_pc_volume)
        .await
}

#[derive(serde::Serialize)]
#[serde(rename_all = "camelCase")]
pub struct NetworkLinkPairInfo {
    pub phone: gemacast_core::domain::types::NetworkLink,
    pub pc: gemacast_core::domain::types::NetworkLink,
    pub effective: gemacast_core::domain::types::NetworkLink,
    pub effective_label: String,
}

fn network_link_label(link: gemacast_core::domain::types::NetworkLink) -> String {
    use gemacast_core::domain::types::NetworkLink;
    match link {
        NetworkLink::Wifi5Ghz => "WiFi 5 GHz".to_string(),
        NetworkLink::Wifi2_4Ghz => "WiFi 2.4 GHz".to_string(),
        NetworkLink::Ethernet => "Ethernet".to_string(),
        NetworkLink::WifiUnknown => "WiFi".to_string(),
        NetworkLink::Unknown => "Unknown".to_string(),
    }
}

#[tauri::command]
pub fn get_network_link_pair(state: State<'_, AppState>) -> Option<NetworkLinkPairInfo> {
    state.audio.get_cached_link_pair().map(|pair| {
        let effective = pair.effective_link();
        NetworkLinkPairInfo {
            phone: pair.phone,
            pc: pair.pc,
            effective,
            effective_label: network_link_label(effective),
        }
    })
}

/// Re-measures the phone link and, in Auto, re-derives the jitter window.
///
/// `get_network_link_pair` only replays the connect-time cache; this one is the
/// timer-driven path that lets Auto follow the network instead of freezing it.
#[tauri::command]
pub async fn refresh_network_link_pair(
    state: State<'_, AppState>,
) -> Result<Option<NetworkLinkPairInfo>, String> {
    let phone_link = crate::services::discovery::DiscoveryService::new(
        state.network.as_ref(),
        state.platform.as_ref(),
    )
    .phone_link();

    let Some(pair) = state.audio.refresh_network_link_pair(phone_link).await else {
        return Ok(None);
    };
    let effective = pair.effective_link();
    Ok(Some(NetworkLinkPairInfo {
        phone: pair.phone,
        pc: pair.pc,
        effective,
        effective_label: network_link_label(effective),
    }))
}

/// Snapshot of the live backend session, or `null` when nothing is connected.
///
/// The WebView can be frozen or recreated while the foreground service keeps
/// the Rust session alive (lock screen, task switcher). On resume the frontend
/// asks for this first: a non-null answer means "adopt what is already
/// running" instead of reconnecting over a healthy stream.
#[derive(serde::Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ActiveSessionSnapshot {
    device_id: String,
    target_ip: Option<String>,
    is_playing: bool,
    exclusive_mode: bool,
    exclusive_granted: bool,
    bitrate: Option<i32>,
    network_link: String,
}

#[tauri::command]
pub async fn get_active_session(
    state: State<'_, AppState>,
) -> Result<Option<ActiveSessionSnapshot>, String> {
    let Some(info) = state.audio.active_session_info().await else {
        return Ok(None);
    };
    Ok(Some(ActiveSessionSnapshot {
        device_id: info.device_id,
        target_ip: info.target_ip.map(|ip| ip.to_string()),
        is_playing: info.is_playing,
        exclusive_mode: info.exclusive_mode,
        exclusive_granted: info.exclusive_granted,
        bitrate: info.bitrate,
        network_link: network_link_label(info.network_link),
    }))
}

#[cfg(test)]
mod playback_gain_tests {
    use super::{MAX_GAIN_DB, MIN_GAIN_DB, playback_gain_linear};

    #[test]
    fn playback_gain_clamps_to_the_supported_db_range() {
        assert!(
            (playback_gain_linear(-30.0).unwrap() - 10f32.powf(MIN_GAIN_DB / 20.0)).abs() < 1e-6
        );
        assert!(
            (playback_gain_linear(40.0).unwrap() - 10f32.powf(MAX_GAIN_DB / 20.0)).abs() < 1e-6
        );
    }

    #[test]
    fn playback_gain_supports_the_full_new_range() {
        assert_eq!(MIN_GAIN_DB, -20.0);
        assert_eq!(MAX_GAIN_DB, 20.0);
        assert!((playback_gain_linear(20.0).unwrap() - 10f32.powf(20.0 / 20.0)).abs() < 1e-6);
        assert!((playback_gain_linear(-20.0).unwrap() - 10f32.powf(-20.0 / 20.0)).abs() < 1e-6);
        assert!((playback_gain_linear(12.0).unwrap() - 10f32.powf(12.0 / 20.0)).abs() < 1e-6);
        assert!(
            (playback_gain_linear(30.0).unwrap() - 10f32.powf(MAX_GAIN_DB / 20.0)).abs() < 1e-6
        );
    }

    #[test]
    fn playback_gain_rejects_non_finite_values() {
        assert!(playback_gain_linear(f32::NAN).is_err());
        assert!(playback_gain_linear(f32::INFINITY).is_err());
        assert!(playback_gain_linear(f32::NEG_INFINITY).is_err());
    }

    #[test]
    fn playback_gain_converts_zero_db_to_unity() {
        assert_eq!(playback_gain_linear(0.0).unwrap(), 1.0);
    }
}

#[tauri::command]
pub fn request_microphone_permission(app: tauri::AppHandle) -> Result<String, String> {
    #[cfg(target_os = "android")]
    {
        crate::services::discovery::native::call_native_string_method(
            &app,
            "requestMicrophonePermission",
            None,
        )
    }
    #[cfg(not(target_os = "android"))]
    {
        let _ = app;
        Err("Phone microphone capture is available in the Android app".to_string())
    }
}

#[tauri::command]
pub fn get_microphone_capture_state(app: tauri::AppHandle) -> Result<serde_json::Value, String> {
    #[cfg(target_os = "android")]
    {
        let payload = crate::services::discovery::native::call_native_string_method(
            &app,
            "getMicrophoneCaptureState",
            None,
        )?;
        serde_json::from_str(&payload)
            .map_err(|error| format!("Invalid Android microphone state: {error}"))
    }
    #[cfg(not(target_os = "android"))]
    {
        let _ = app;
        Err("Phone microphone capture is available in the Android app".to_string())
    }
}

#[tauri::command]
#[allow(clippy::too_many_arguments)]
pub fn start_microphone_capture(
    app: tauri::AppHandle,
    host: String,
    port: Option<u16>,
    gain_db: Option<f32>,
    limiter: Option<bool>,
    noise_suppression: Option<bool>,
    agc: Option<bool>,
    aec: Option<bool>,
    input_source: Option<String>,
    auto_yield: Option<bool>,
    auto_resume: Option<bool>,
    prefer_bluetooth_mic: Option<bool>,
) -> Result<(), String> {
    #[cfg(target_os = "android")]
    {
        let payload = serde_json::json!({
            "host": host,
            "port": port.unwrap_or(17878),
            "gainDb": gain_db.unwrap_or(0.0).clamp(-20.0, 20.0),
            "limiter": limiter.unwrap_or(true),
            "noiseSuppression": noise_suppression.unwrap_or(true),
            "agc": agc.unwrap_or(false),
            "aec": aec.unwrap_or(false),
            "inputSource": input_source.unwrap_or_else(|| "MIC".to_string()),
            "autoYield": auto_yield.unwrap_or(true),
            "autoResume": auto_resume.unwrap_or(true),
            "preferBluetoothMic": prefer_bluetooth_mic.unwrap_or(true),
        })
        .to_string();
        crate::services::discovery::native::call_native_string_method(
            &app,
            "startMicrophoneCapture",
            Some(payload),
        )?;
        Ok(())
    }
    #[cfg(not(target_os = "android"))]
    {
        let _ = (
            app,
            host,
            port,
            gain_db,
            limiter,
            noise_suppression,
            agc,
            aec,
            input_source,
            auto_yield,
            auto_resume,
            prefer_bluetooth_mic,
        );
        Err("Phone microphone capture is available in the Android app".to_string())
    }
}

#[tauri::command]
pub fn configure_auto_microphone(app: tauri::AppHandle, payload: String) -> Result<String, String> {
    #[cfg(target_os = "android")]
    {
        crate::services::discovery::native::call_native_string_method(
            &app,
            "configureAutoMicrophone",
            Some(payload),
        )
    }
    #[cfg(not(target_os = "android"))]
    {
        let _ = (app, payload);
        Err("Phone microphone capture is available in the Android app".to_string())
    }
}

#[tauri::command]
pub fn stop_microphone_capture(app: tauri::AppHandle) -> Result<(), String> {
    #[cfg(target_os = "android")]
    {
        crate::services::discovery::native::call_native_string_method(
            &app,
            "stopMicrophoneCapture",
            None,
        )?;
        Ok(())
    }
    #[cfg(not(target_os = "android"))]
    {
        let _ = app;
        Err("Phone microphone capture is available in the Android app".to_string())
    }
}
