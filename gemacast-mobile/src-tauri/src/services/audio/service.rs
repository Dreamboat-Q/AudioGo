use std::net::IpAddr;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::time::Duration;

use gemacast_core::control::types::ConnectReq;
use gemacast_core::domain::types::{AudioSource, DeviceId, JitterConfig, LinkPair, NetworkLink};
#[cfg(target_os = "android")]
use gemacast_core::network::NetworkInterfaces;

use crate::services::audio::volume::{VolumeController, VolumeMix};
use crate::traits::{
    ConnectParams, FrontendNotifier, PlatformService, PlaybackState, ResumeParams, SessionManager,
    SessionParams, StreamerControlClientFactory,
};
use tokio::sync::mpsc;

#[derive(Clone, Debug)]
struct ActiveRoute {
    streamer_device_id: String,
    streamer_device_name: String,
    phone_device_id: DeviceId,
    phone_device_name: String,
    target_ip: IpAddr,
    phone_network_link: Option<NetworkLink>,
    exclusive_mode: bool,
    jitter_config: JitterConfig,
    bitrate: Option<i32>,
}

#[derive(Clone, Debug)]
struct ObservedPeer {
    ip: IpAddr,
    streamer_name: String,
    force_rejoin: bool,
}

pub struct AudioService {
    session: Arc<dyn SessionManager>,
    client_factory: Arc<dyn StreamerControlClientFactory>,
    notifier: Arc<dyn FrontendNotifier>,
    platform: Arc<dyn PlatformService>,
    is_streaming: Arc<AtomicBool>,
    cached_link_pair: std::sync::Mutex<Option<LinkPair>>,
    recovery_task: std::sync::Mutex<Option<tokio::task::JoinHandle<()>>>,
    volume_mix: Arc<std::sync::Mutex<VolumeMix>>,
    output_route_restart_pending: AtomicBool,
    session_transition_lock: tokio::sync::Mutex<()>,
    active_route: std::sync::Mutex<Option<ActiveRoute>>,
    /// Last successfully connected route. Unlike `active_route` this survives a
    /// forced teardown (`kill_playback` after link loss) so a notification-bar
    /// play can rebuild the session even when the WebView is frozen. Cleared
    /// only on an explicit user disconnect.
    last_route: std::sync::Mutex<Option<ActiveRoute>>,
    observed_peer: std::sync::Mutex<Option<ObservedPeer>>,
    last_peer_presence: std::sync::Mutex<Option<std::time::Instant>>,
    peer_rebind_scheduled: AtomicBool,
    /// Last user-facing play intent (true while playing, false after an
    /// explicit pause/disconnect). Distinct from `is_streaming`, which drops
    /// the moment the link dies.
    play_intent: AtomicBool,
    /// Set when a playing session was torn down for link loss: the next
    /// Presence for the remembered PC rebuilds and resumes playback in the
    /// background without waiting for the WebView or a notification tap.
    auto_resume_pending: AtomicBool,
    auto_resume_failures: AtomicU32,
    auto_resume_next_attempt: std::sync::Mutex<Option<std::time::Instant>>,
}

const RECOVERY_PROBE_INTERVAL: Duration = Duration::from_secs(2);

const RECOVERY_PROBE_TIMEOUT: Duration = Duration::from_secs(2);
const DISCOVERY_SELECTION_PROBE_TIMEOUT: Duration = Duration::from_secs(2);

const RECOVERY_BUDGET: Duration = Duration::from_secs(60);

const OUTPUT_ROUTE_RESTART_COOLDOWN: Duration = Duration::from_millis(750);

async fn run_link_recovery(
    client: Arc<dyn crate::traits::StreamerControlClient>,
    device_id: DeviceId,
    notifier: Arc<dyn FrontendNotifier>,
    interval: Duration,
    budget: Duration,
) {
    let started = tokio::time::Instant::now();
    let mut ticker = tokio::time::interval(interval);
    let mut attempts: u32 = 0;

    loop {
        ticker.tick().await;

        if started.elapsed() >= budget {
            tracing::warn!(
                "[AudioService] Link recovery gave up after {} attempts in {:?}",
                attempts,
                budget,
            );
            notifier.emit_link_recovery_gave_up();
            return;
        }

        attempts += 1;
        match client.probe(Some(device_id.clone())).await {
            Ok(presence) => {
                tracing::info!(
                    "[AudioService] Link recovered after {} attempts: streamer={}, offline={}, registered={:?}",
                    attempts,
                    presence.streamer_name,
                    presence.is_offline,
                    presence.device_registered,
                );
                notifier.emit_link_recovered(presence.device_registered);
                return;
            }
            Err(e) => {
                tracing::debug!(
                    "[AudioService] Link recovery attempt {} failed: {}",
                    attempts,
                    e
                );
            }
        }
    }
}

impl AudioService {
    pub fn new(
        session: Arc<dyn SessionManager>,
        client_factory: Arc<dyn StreamerControlClientFactory>,
        notifier: Arc<dyn FrontendNotifier>,
        platform: Arc<dyn PlatformService>,
        is_streaming: Arc<AtomicBool>,
    ) -> Self {
        Self {
            session,
            client_factory,
            notifier,
            platform,
            is_streaming,
            cached_link_pair: std::sync::Mutex::new(None),
            recovery_task: std::sync::Mutex::new(None),
            volume_mix: Arc::new(std::sync::Mutex::new(VolumeMix::default())),
            output_route_restart_pending: AtomicBool::new(false),
            session_transition_lock: tokio::sync::Mutex::new(()),
            active_route: std::sync::Mutex::new(None),
            last_route: std::sync::Mutex::new(None),
            observed_peer: std::sync::Mutex::new(None),
            last_peer_presence: std::sync::Mutex::new(None),
            peer_rebind_scheduled: AtomicBool::new(false),
            play_intent: AtomicBool::new(false),
            auto_resume_pending: AtomicBool::new(false),
            auto_resume_failures: AtomicU32::new(0),
            auto_resume_next_attempt: std::sync::Mutex::new(None),
        }
    }

    fn set_play_intent(&self, playing: bool) {
        self.play_intent.store(playing, Ordering::Release);
        self.auto_resume_pending.store(false, Ordering::Release);
        self.auto_resume_failures.store(0, Ordering::Release);
        *self.auto_resume_next_attempt.lock().unwrap() = None;
    }

    pub async fn shutdown(&self) {
        let _transition = self.session_transition_lock.lock().await;
        self.session.stop_session().await;
    }

    /// Owns route recovery independently of the Tauri WebView lifecycle.
    /// Native Android service callbacks and Oboe stream errors share this queue.
    pub async fn run_output_route_restart_loop(
        self: Arc<Self>,
        mut requests: mpsc::UnboundedReceiver<()>,
    ) {
        let mut last_restart: Option<tokio::time::Instant> = None;

        while requests.recv().await.is_some() {
            // Mark immediately so a simultaneous user resume can own the recovery.
            self.output_route_restart_pending
                .store(true, Ordering::Release);

            // Merge inventory and native-stream notifications from one physical
            // route change. 150 ms is enough for the SCO->A2DP collapse on this
            // phone and returns playback ~0.4 s sooner than the old 350 ms wait.
            tokio::time::sleep(Duration::from_millis(150)).await;
            while requests.try_recv().is_ok() {}

            let Some(info) = self.session.session_info().await else {
                self.output_route_restart_pending
                    .store(false, Ordering::Release);
                last_restart = None;
                continue;
            };

            // Keep a paused stream paused. The pending rebuild is consumed when
            // the user next resumes playback.
            if !info.is_playing {
                continue;
            }

            if let Some(last) = last_restart {
                let remaining = OUTPUT_ROUTE_RESTART_COOLDOWN.saturating_sub(last.elapsed());
                if !remaining.is_zero() {
                    tokio::time::sleep(remaining).await;
                    while requests.try_recv().is_ok() {}
                }
            }

            let _transition = self.session_transition_lock.lock().await;

            if !self.is_streaming.load(Ordering::Acquire) {
                self.output_route_restart_pending
                    .store(false, Ordering::Release);
                last_restart = None;
                continue;
            }

            let Some(latest_info) = self.session.session_info().await else {
                self.output_route_restart_pending
                    .store(false, Ordering::Release);
                last_restart = None;
                continue;
            };
            if !latest_info.is_playing {
                continue;
            }

            if !self
                .output_route_restart_pending
                .swap(false, Ordering::AcqRel)
            {
                continue;
            }

            last_restart = Some(tokio::time::Instant::now());
            if let Err(error) = self
                .restart_session_locked(latest_info.exclusive_mode)
                .await
            {
                self.output_route_restart_pending
                    .store(true, Ordering::Release);
                tracing::warn!("[AudioService] Output-route playback rebuild failed: {error}");
            }
        }
    }

    /// Mirror the core player's source-idle suspension into the Android
    /// MediaSession without tearing down or pausing the streaming session.
    /// Keeping the MediaSession state aligned with what the glasses actually
    /// hear is what lets a double-tap resume instead of falling through to the
    /// voice assistant while the PC is silent.
    pub async fn run_source_idle_sync_loop(self: Arc<Self>) {
        let mut synced = false;
        let mut tick = tokio::time::interval(Duration::from_millis(200));
        tick.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Skip);
        loop {
            tick.tick().await;
            let Some(info) = self.session.session_info().await else {
                synced = false;
                continue;
            };
            if !info.is_playing {
                synced = false;
                continue;
            }
            let idle = self.session.is_source_idle().await;
            if idle && !synced {
                self.platform
                    .sync_service(PlaybackState::SourceIdle, info.exclusive_mode);
                synced = true;
            } else if !idle && synced {
                self.platform
                    .sync_service(PlaybackState::Playing, info.exclusive_mode);
                synced = false;
            }
        }
    }

    pub async fn connect_to_streamer(&self, params: ConnectParams) -> Result<(), String> {
        let _transition = self.session_transition_lock.lock().await;
        // A WebView auto-reconnect can race the background auto-resume triggered
        // by the same Presence frame. If the session is already live and playing
        // this exact PC, keep it instead of tearing it down and reconnecting again.
        let active = self.active_route.lock().unwrap().clone();
        if let Some(active) = active {
            let requested_streamer = params.streamer_device_id.as_deref().unwrap_or("");
            if !active.streamer_device_id.is_empty()
                && active.streamer_device_id == requested_streamer
                && active.target_ip.to_string() == params.ip
                && matches!(self.session.session_info().await, Some(info) if info.is_playing)
            {
                tracing::info!(
                    "[AudioService] Connect ignored: streamer {} at {} is already playing",
                    active.streamer_device_id,
                    active.target_ip
                );
                return Ok(());
            }
        }
        self.connect_to_streamer_locked(params, false).await
    }

    async fn connect_to_streamer_locked(
        &self,
        params: ConnectParams,
        start_paused: bool,
    ) -> Result<(), String> {
        self.output_route_restart_pending
            .store(false, Ordering::Release);
        tracing::info!(
            "[AudioService] Connect: ip={}, device={:?}, streamer={:?}, jitter_preset=min_{}ms/cap_{}ms, start_paused={}",
            params.ip,
            params.device_id,
            params.streamer_device_id,
            params.jitter_config.min_depth_ms,
            params.jitter_config.comfort_cap_ms,
            start_paused,
        );
        self.stop_link_recovery();

        let ip_addr: IpAddr = params
            .ip
            .parse()
            .map_err(|e: std::net::AddrParseError| e.to_string())?;
        #[cfg(target_os = "android")]
        if !NetworkInterfaces::is_wifi_lan_address(ip_addr) {
            return Err(format!(
                "Target {ip_addr} is not on the active Wi-Fi/LAN subnet"
            ));
        }
        let client = self.client_factory.create(ip_addr);

        let response = client
            .connect(ConnectReq {
                device_id: params.device_id.clone(),
                device_name: params.device_name.clone(),
                source: None,
                // Keep the legacy protocol field fixed for older desktop builds.
                mode: gemacast_core::domain::types::ConnectionMode::Wifi,
                jitter_config: params.jitter_config.clone(),
                bitrate: params.bitrate,
                network_link: params.phone_network_link,
                pending_request_id: None,
                device_auth: None,
            })
            .await?;

        let phone_link = params
            .phone_network_link
            .unwrap_or(gemacast_core::domain::types::NetworkLink::Unknown);
        let pc_link = response
            .pc_network_link
            .unwrap_or(gemacast_core::domain::types::NetworkLink::Unknown);
        let link_pair = LinkPair {
            phone: phone_link,
            pc: pc_link,
        };
        *self.cached_link_pair.lock().unwrap() = Some(link_pair);

        tracing::info!(
            "Network link pair: phone={:?}, pc={:?}, effective={:?}",
            link_pair.phone,
            link_pair.pc,
            link_pair.effective_link()
        );

        let effective_jitter_config = if params.jitter_config.is_auto_sentinel() {
            JitterConfig::for_link_pair(link_pair)
        } else {
            params.jitter_config.clone()
        };

        let pc_output_state = response
            .pc_output_volume
            .map(|level| (level, response.pc_output_muted.unwrap_or(false)));
        let initial_volume = {
            let mut mix = self.volume_mix.lock().unwrap();
            mix.update_pc_state(pc_output_state);
            mix.effective()
        };

        if let Err(error) = self
            .session
            .start_session(SessionParams {
                jitter_config: effective_jitter_config,
                exclusive_mode: params.exclusive_mode,
                initial_volume,
                target_ip: Some(ip_addr),
                device_id: params.device_id.to_string(),
                bitrate: params.bitrate,
                network_link: link_pair.effective_link(),
            })
            .await
        {
            let _ = client.disconnect(params.device_id.clone()).await;
            *self.cached_link_pair.lock().unwrap() = None;
            *self.active_route.lock().unwrap() = None;
            *self.last_peer_presence.lock().unwrap() = None;
            return Err(error);
        }

        if let Some((level, muted)) = pc_output_state {
            self.notifier.emit_pc_volume_changed(level, muted);
        }

        self.is_streaming.store(true, Ordering::Relaxed);
        self.platform.set_streaming_flag(true);

        // 4.0: the PC authenticates phone -> PC microphone connections with the
        // live control-session token. Save it into Android SharedPreferences so
        // manual and background auto-mic can complete the 17878 handshake.
        if let Some(credentials) = self
            .client_factory
            .session_credentials(ip_addr, &params.device_id)
        {
            self.platform.set_microphone_session_token(
                &credentials.pc_device_id,
                &ip_addr.to_string(),
                &credentials.token,
            );
        }

        let streamer_device_id = params.streamer_device_id.unwrap_or_default();
        let streamer_device_name = params
            .streamer_device_name
            .unwrap_or_else(|| params.device_name.clone());
        let route = ActiveRoute {
            streamer_device_id: streamer_device_id.trim().to_string(),
            streamer_device_name,
            phone_device_id: params.device_id,
            phone_device_name: params.device_name,
            target_ip: ip_addr,
            phone_network_link: params.phone_network_link,
            exclusive_mode: params.exclusive_mode,
            jitter_config: params.jitter_config.clone(),
            bitrate: params.bitrate,
        };
        *self.active_route.lock().unwrap() = Some(route.clone());
        *self.last_route.lock().unwrap() = Some(route);
        *self.observed_peer.lock().unwrap() = None;
        *self.last_peer_presence.lock().unwrap() = Some(std::time::Instant::now());
        self.set_play_intent(!start_paused);

        if start_paused {
            if let Err(error) = self.session.pause_playback().await {
                tracing::warn!("[AudioService] Rebound session could not stay paused: {error}");
            }
            self.platform
                .sync_service(PlaybackState::Paused, params.exclusive_mode);
        } else {
            self.platform
                .sync_service(PlaybackState::Playing, params.exclusive_mode);
        }

        Ok(())
    }

    /// Called from the LAN discovery loop for every non-offline Presence frame.
    ///
    /// The active session is bound to the IP observed at connect time. If the
    /// same paired PC reappears at a different DHCP address while the phone is
    /// locked (WebView paused, only the foreground service alive), rebind the
    /// session in the background instead of leaving it pointed at the old IP.
    pub fn on_peer_presence(
        self: &Arc<Self>,
        device_id: &DeviceId,
        ip: IpAddr,
        streamer_name: &str,
    ) {
        // Remember the latest advertised address for the last connected PC even
        // when no live session exists (after `kill_playback` cleared the active
        // route following link loss). A notification-bar play uses this route to
        // rebuild the session without waiting for the WebView to thaw.
        let mut matched_last_route = false;
        {
            let mut last_route = self.last_route.lock().unwrap();
            if let Some(route) = last_route.as_mut()
                && !route.streamer_device_id.is_empty()
                && route.streamer_device_id == device_id.0
            {
                matched_last_route = true;
                if route.target_ip != ip {
                    tracing::info!(
                        "[AudioService] Last route for streamer {} moved: {} -> {} ({})",
                        route.streamer_device_id,
                        route.target_ip,
                        ip,
                        streamer_name,
                    );
                    route.target_ip = ip;
                }
                if !streamer_name.trim().is_empty() {
                    route.streamer_device_name = streamer_name.to_string();
                }
            }
        }

        let target = {
            let route = self.active_route.lock().unwrap();
            route.as_ref().and_then(|active| {
                (!active.streamer_device_id.is_empty() && active.streamer_device_id == device_id.0)
                    .then_some((active.target_ip, active.streamer_device_id.clone()))
            })
        };
        let Some((current_ip, streamer_id)) = target else {
            if matched_last_route {
                self.schedule_auto_resume();
            }
            return;
        };

        // A PC reboot can come back on the exact same DHCP lease. Presence
        // broadcasts normally arrive every second, so a long silence followed
        // by a frame from the same PC also means the audio session is dead.
        const PEER_RETURN_GAP: std::time::Duration = std::time::Duration::from_secs(12);
        let now = std::time::Instant::now();
        let same_ip = current_ip == ip;
        let (returned_after_gap, should_rebind) = {
            let mut last = self.last_peer_presence.lock().unwrap();
            let gap = last
                .map(|seen| now.saturating_duration_since(seen) >= PEER_RETURN_GAP)
                .unwrap_or(false);
            let should = !same_ip || gap;
            // Consume every frame, including the gap-closing one. Leaving the old
            // timestamp in place made each subsequent 1 Hz Presence frame look
            // like yet another 12s gap, so a failed rebind retried without pause.
            *last = Some(now);
            (gap, should)
        };

        if !should_rebind {
            return;
        }
        if !same_ip {
            tracing::info!(
                "[AudioService] Presence from active streamer {streamer_id} moved: {current_ip} -> {ip} ({streamer_name})"
            );
        } else if returned_after_gap {
            tracing::info!(
                "[AudioService] Presence returned for active streamer {streamer_id} at {ip} after silence; rebuilding session"
            );
        }
        *self.observed_peer.lock().unwrap() = Some(ObservedPeer {
            ip,
            streamer_name: streamer_name.to_string(),
            force_rejoin: true,
        });

        if self.peer_rebind_scheduled.swap(true, Ordering::AcqRel) {
            return;
        }
        let service = Arc::clone(self);
        tokio::spawn(async move {
            let peer = service.observed_peer.lock().unwrap().take();
            if let Some(peer) = peer
                && let Err(error) = service.rebind_active_session_to_peer(peer).await
            {
                tracing::warn!("[AudioService] Background streamer rebind failed: {error}");
            }
            service
                .peer_rebind_scheduled
                .store(false, Ordering::Release);
        });
    }

    async fn rebind_active_session_to_peer(&self, peer: ObservedPeer) -> Result<bool, String> {
        let _transition = self.session_transition_lock.lock().await;
        self.rebind_active_session_locked(peer, None).await
    }

    /// Reconnect and resume the remembered PC after a link loss, driven purely
    /// by Rust so a frozen WebView does not block the return-home resume.
    fn schedule_auto_resume(self: &Arc<Self>) {
        if !self.auto_resume_pending.load(Ordering::Acquire)
            || !self.play_intent.load(Ordering::Acquire)
        {
            return;
        }
        if self.active_route.lock().unwrap().is_some() {
            return;
        }
        if let Some(next) = *self.auto_resume_next_attempt.lock().unwrap()
            && std::time::Instant::now() < next
        {
            return;
        }
        if self.peer_rebind_scheduled.swap(true, Ordering::AcqRel) {
            return;
        }

        let service = Arc::clone(self);
        tokio::spawn(async move {
            match service.auto_resume_from_remembered_route().await {
                Ok(true) => {
                    tracing::info!("[AudioService] Auto-resumed playback from remembered route");
                }
                Ok(false) => {}
                Err(error) => {
                    let failures = service.auto_resume_failures.fetch_add(1, Ordering::AcqRel) + 1;
                    // 2s, 4s, 8s, 16s, 32s, then 60s. Presence frames arrive at
                    // 1 Hz; the backoff keeps a rejected/failed reconnect from
                    // hammering the PC once per second.
                    let delay_secs = 2u64
                        .saturating_mul(1u64 << failures.saturating_sub(1).min(5))
                        .min(60);
                    *service.auto_resume_next_attempt.lock().unwrap() =
                        Some(std::time::Instant::now() + Duration::from_secs(delay_secs));
                    tracing::warn!(
                        "[AudioService] Auto-resume attempt {} failed (retry in {}s): {}",
                        failures,
                        delay_secs,
                        error
                    );
                }
            }
            service
                .peer_rebind_scheduled
                .store(false, Ordering::Release);
        });
    }

    async fn auto_resume_from_remembered_route(&self) -> Result<bool, String> {
        let _transition = self.session_transition_lock.lock().await;
        if !self.auto_resume_pending.load(Ordering::Acquire)
            || !self.play_intent.load(Ordering::Acquire)
        {
            return Ok(false);
        }
        if self.active_route.lock().unwrap().is_some() {
            return Ok(false);
        }
        let Some(route) = self.last_route.lock().unwrap().clone() else {
            return Ok(false);
        };
        if route.streamer_device_id.is_empty() {
            return Ok(false);
        }
        tracing::info!(
            "[AudioService] Auto-resume: rebuilding session to streamer {:?} at {}",
            route.streamer_device_id,
            route.target_ip,
        );
        self.connect_to_streamer_locked(
            ConnectParams {
                ip: route.target_ip.to_string(),
                device_id: route.phone_device_id,
                device_name: route.phone_device_name,
                streamer_device_id: Some(route.streamer_device_id.clone()),
                streamer_device_name: Some(route.streamer_device_name.clone()),
                exclusive_mode: route.exclusive_mode,
                jitter_config: route.jitter_config,
                bitrate: route.bitrate,
                phone_network_link: route.phone_network_link,
            },
            false,
        )
        .await?;
        self.notifier
            .emit_auto_resumed(route.target_ip.to_string(), route.streamer_device_id);
        Ok(true)
    }

    /// Reconnect the live session to a newly observed address for the same PC.
    /// When `force_playing` is `None`, keep the previous play/pause intent.
    async fn rebind_active_session_locked(
        &self,
        peer: ObservedPeer,
        force_playing: Option<bool>,
    ) -> Result<bool, String> {
        let Some(info) = self.session.session_info().await else {
            return Ok(false);
        };
        let Some(route) = self.active_route.lock().unwrap().clone() else {
            return Ok(false);
        };
        if route.streamer_device_id.is_empty() || (route.target_ip == peer.ip && !peer.force_rejoin)
        {
            return Ok(false);
        }

        let start_paused = match force_playing {
            Some(playing) => !playing,
            None => !info.is_playing,
        };
        tracing::info!(
            "[AudioService] Rebinding session to moved streamer: {} -> {} (start_paused={})",
            route.target_ip,
            peer.ip,
            start_paused,
        );

        let streamer_device_name = if peer.streamer_name.trim().is_empty() {
            route.streamer_device_name
        } else {
            peer.streamer_name
        };
        self.connect_to_streamer_locked(
            ConnectParams {
                ip: peer.ip.to_string(),
                device_id: DeviceId(info.device_id),
                device_name: route.phone_device_name,
                streamer_device_id: Some(route.streamer_device_id),
                streamer_device_name: Some(streamer_device_name),
                exclusive_mode: info.exclusive_mode,
                jitter_config: info.jitter_config,
                bitrate: info.bitrate,
                phone_network_link: route.phone_network_link,
            },
            start_paused,
        )
        .await?;
        Ok(true)
    }

    pub async fn disconnect_from_streamer(
        &self,
        ip: IpAddr,
        device_id: DeviceId,
    ) -> Result<(), String> {
        let _transition = self.session_transition_lock.lock().await;
        tracing::info!(
            "[AudioService] Disconnect: ip={}, device={:?}",
            ip,
            device_id
        );
        self.stop_link_recovery();

        let client = self.client_factory.create(ip);
        let _ = client.disconnect(device_id).await;

        self.session.stop_session().await;
        self.output_route_restart_pending
            .store(false, Ordering::Release);

        *self.cached_link_pair.lock().unwrap() = None;
        *self.active_route.lock().unwrap() = None;
        *self.last_route.lock().unwrap() = None;
        *self.observed_peer.lock().unwrap() = None;
        *self.last_peer_presence.lock().unwrap() = None;
        self.set_play_intent(false);

        self.is_streaming.store(false, Ordering::Relaxed);
        self.platform.set_streaming_flag(false);
        self.platform.sync_service(PlaybackState::Stopped, false);
        Ok(())
    }

    /// Explicit user Disconnect from a native control (notification / glasses)
    /// when no WebView is alive: clear the remembered route and play intent so a
    /// later Presence cannot auto-resume what the user just dismissed.
    pub async fn user_disconnect(&self) -> Result<(), String> {
        let route = self
            .active_route
            .lock()
            .unwrap()
            .clone()
            .or_else(|| self.last_route.lock().unwrap().clone());
        if let Some(route) = route {
            self.disconnect_from_streamer(route.target_ip, route.phone_device_id)
                .await
        } else {
            self.kill_playback().await
        }
    }

    pub async fn start_audio_playback(
        &self,
        _resume: Option<ResumeParams>,
    ) -> Result<Option<String>, String> {
        let _transition = self.session_transition_lock.lock().await;
        tracing::info!("[AudioService] Resume playback");

        // Notification-bar play can arrive after the PC rebooted onto a new
        // DHCP address. Prefer the freshly discovered address over resuming
        // the zombie session bound to the old IP.
        let observed_peer = self.observed_peer.lock().unwrap().clone();
        if let Some(peer) = observed_peer {
            match self.rebind_active_session_locked(peer, Some(true)).await {
                Ok(true) => {
                    self.set_play_intent(true);
                    return Ok(self
                        .active_route
                        .lock()
                        .unwrap()
                        .as_ref()
                        .map(|route| route.target_ip.to_string()));
                }
                Ok(false) => {}
                Err(error) => {
                    tracing::warn!(
                        "[AudioService] Rebind on resume failed, keeping old session: {error}"
                    );
                }
            }
        }

        if self
            .output_route_restart_pending
            .swap(false, Ordering::AcqRel)
            && let Some(info) = self.session.session_info().await
        {
            if let Err(error) = self.restart_session_locked(info.exclusive_mode).await {
                self.output_route_restart_pending
                    .store(true, Ordering::Release);
                return Err(error);
            }
            self.set_play_intent(true);
            return Ok(self
                .active_route
                .lock()
                .unwrap()
                .as_ref()
                .map(|route| route.target_ip.to_string()));
        }

        if let Some(info) = self.session.session_info().await {
            self.session.resume_playback().await?;

            let state = if self.session.is_source_idle().await {
                PlaybackState::SourceIdle
            } else {
                PlaybackState::Playing
            };
            self.platform.sync_service(state, info.exclusive_mode);
            self.set_play_intent(true);
            return Ok(self
                .active_route
                .lock()
                .unwrap()
                .as_ref()
                .map(|route| route.target_ip.to_string()));
        }

        // No live session: the WebView already handled link loss and killed the
        // old session (clearing `active_route`), and the PC has since restarted.
        // Rebuild from the remembered route instead of failing with
        // "No active session" while the user taps play on the notification bar.
        let remembered_route = self.last_route.lock().unwrap().clone();
        let Some(route) = remembered_route else {
            return Err("No active session".into());
        };
        tracing::info!(
            "[AudioService] Resume without active session — rebuilding session to streamer {:?} at {}",
            route.streamer_device_id,
            route.target_ip,
        );
        self.connect_to_streamer_locked(
            ConnectParams {
                ip: route.target_ip.to_string(),
                device_id: route.phone_device_id,
                device_name: route.phone_device_name,
                streamer_device_id: (!route.streamer_device_id.is_empty())
                    .then_some(route.streamer_device_id),
                streamer_device_name: Some(route.streamer_device_name),
                exclusive_mode: route.exclusive_mode,
                jitter_config: route.jitter_config,
                bitrate: route.bitrate,
                phone_network_link: route.phone_network_link,
            },
            false,
        )
        .await?;
        self.set_play_intent(true);
        Ok(Some(route.target_ip.to_string()))
    }

    pub async fn stop_audio_playback(
        &self,
        _ip: Option<IpAddr>,
        _device_id: Option<DeviceId>,
    ) -> Result<(), String> {
        let _transition = self.session_transition_lock.lock().await;
        tracing::info!("[AudioService] Pause playback");
        let pause_result = self.session.pause_playback().await;
        // During a hot reconnect the session has already been torn down, so
        // there is no player to pause. An explicit pause must still cancel
        // auto-resume and mirror PAUSED instead of failing with "No active
        // session" and resurrecting the stream on the next Presence.
        if pause_result.is_err() && !self.auto_resume_pending.load(Ordering::Acquire) {
            return pause_result;
        }
        // Explicit user pause: do not auto-resume when the PC is next seen.
        self.set_play_intent(false);

        self.platform.sync_service(PlaybackState::Paused, false);
        Ok(())
    }

    /// Tear down the live session while remembering the PC and play intent.
    /// `reconnect_state` decides what the native service shows while waiting:
    /// `Paused` for Wi-Fi leaving/home sleep, `Reconnecting` for a PC-only drop
    /// that must keep the session hot and never auto-pause.
    async fn teardown_for_link_loss(
        &self,
        reconnect_state: PlaybackState,
        label: &str,
    ) -> Result<(), String> {
        let _transition = self.session_transition_lock.lock().await;
        let resume_on_return =
            self.play_intent.load(Ordering::Acquire) && self.last_route.lock().unwrap().is_some();
        tracing::warn!(
            "[AudioService] {label} (resume_on_return={resume_on_return}, state={reconnect_state:?})"
        );
        self.stop_link_recovery();
        self.session.stop_session().await;
        self.output_route_restart_pending
            .store(false, Ordering::Release);

        *self.cached_link_pair.lock().unwrap() = None;
        *self.active_route.lock().unwrap() = None;
        *self.observed_peer.lock().unwrap() = None;
        *self.last_peer_presence.lock().unwrap() = None;

        self.is_streaming.store(false, Ordering::Relaxed);
        self.platform.set_streaming_flag(false);
        if resume_on_return {
            self.auto_resume_pending.store(true, Ordering::Release);
            self.auto_resume_failures.store(0, Ordering::Release);
            *self.auto_resume_next_attempt.lock().unwrap() = None;
            self.platform.sync_service(reconnect_state, false);
        } else {
            self.auto_resume_pending.store(false, Ordering::Release);
            self.platform.sync_service(PlaybackState::Stopped, false);
        }
        Ok(())
    }

    /// Explicit teardown after link loss: paused/dormant, used for Wi-Fi loss
    /// and other paths that should sleep until the home Wi-Fi returns.
    pub async fn kill_playback(&self) -> Result<(), String> {
        self.teardown_for_link_loss(PlaybackState::Paused, "Kill playback (forced teardown)")
            .await
    }

    /// PC-only link loss (PC reboot / app restart) while Wi-Fi stays up. Keep
    /// the native session hot and PLAYING so there is no auto-pause, no lost
    /// wake/multicast lock, and the returning PC resumes immediately even with
    /// the screen off.
    pub async fn enter_pc_reconnect(&self) -> Result<(), String> {
        self.teardown_for_link_loss(PlaybackState::Reconnecting, "PC link lost — hot reconnect")
            .await
    }

    pub async fn notify_streaming_stopped(&self) {
        let _transition = self.session_transition_lock.lock().await;
        self.stop_link_recovery();
        self.output_route_restart_pending
            .store(false, Ordering::Release);
        self.set_play_intent(false);
        self.is_streaming.store(false, Ordering::Relaxed);
        self.platform.set_streaming_flag(false);
        self.platform.sync_service(PlaybackState::Stopped, false);
    }

    pub fn start_link_recovery(&self, ip: IpAddr, device_id: DeviceId) {
        self.start_link_recovery_paced(ip, device_id, RECOVERY_PROBE_INTERVAL, RECOVERY_BUDGET);
    }

    pub fn start_link_recovery_paced(
        &self,
        ip: IpAddr,
        device_id: DeviceId,
        interval: Duration,
        budget: Duration,
    ) {
        #[cfg(target_os = "android")]
        if !NetworkInterfaces::is_wifi_lan_address(ip) {
            tracing::debug!(
                "Skipping link recovery for {ip}: target is outside the active Wi-Fi/LAN subnet"
            );
            return;
        }
        self.stop_link_recovery();

        let client = self
            .client_factory
            .create_with_timeout(ip, RECOVERY_PROBE_TIMEOUT);
        let notifier = self.notifier.clone();

        tracing::warn!(
            "[AudioService] Link lost — probing {} every {:?} for up to {:?}",
            ip,
            interval,
            budget,
        );

        let handle = tokio::spawn(async move {
            run_link_recovery(client, device_id, notifier, interval, budget).await;
        });

        *self.recovery_task.lock().unwrap() = Some(handle);
    }

    pub fn stop_link_recovery(&self) {
        if let Some(handle) = self.recovery_task.lock().unwrap().take() {
            handle.abort();
            tracing::info!("[AudioService] Link recovery cancelled");
        }
    }

    pub async fn restart_session(&self, exclusive_mode: bool) -> Result<(), String> {
        let _transition = self.session_transition_lock.lock().await;
        self.restart_session_locked(exclusive_mode).await
    }

    async fn restart_session_locked(&self, exclusive_mode: bool) -> Result<(), String> {
        let info = self
            .session
            .session_info()
            .await
            .ok_or("No active session to restart")?;

        let jitter_config = if info.jitter_config.is_auto_sentinel() {
            if let Some(pair) = *self.cached_link_pair.lock().unwrap() {
                JitterConfig::for_link_pair(pair)
            } else {
                info.jitter_config
            }
        } else {
            info.jitter_config
        };

        let initial_volume = self.volume_mix.lock().unwrap().effective();

        tracing::info!(
            "[AudioService] Restart session: exclusive_mode={} (was {})",
            exclusive_mode,
            info.exclusive_mode,
        );

        // start_session() tears down the previous session and its WebSocket task.
        // Keep the peer identity so route-driven playback rebuilds also restore
        // the control channel used for PC volume/mute synchronization.
        let websocket_target = info
            .target_ip
            .map(|streamer_ip| (streamer_ip, info.device_id.clone()));

        self.session
            .start_session(SessionParams {
                jitter_config,
                exclusive_mode,
                initial_volume,
                target_ip: info.target_ip,
                device_id: info.device_id,
                bitrate: info.bitrate,
                network_link: info.network_link,
            })
            .await?;

        if let Some((streamer_ip, device_id)) = websocket_target {
            self.establish_websocket(streamer_ip, device_id).await?;
        }

        self.output_route_restart_pending
            .store(false, Ordering::Release);
        self.platform
            .sync_service(PlaybackState::Playing, exclusive_mode);

        Ok(())
    }

    pub async fn update_jitter_config(&self, config: JitterConfig) -> Result<(), String> {
        let effective_config = if config.is_auto_sentinel() {
            if let Some(pair) = *self.cached_link_pair.lock().unwrap() {
                tracing::info!(
                    "[AudioService] Jitter config update: Auto sentinel → link-pair override ({:?})",
                    pair.effective_link(),
                );
                JitterConfig::for_link_pair(pair)
            } else {
                tracing::info!(
                    "[AudioService] Jitter config update: Auto sentinel (no cached link pair)"
                );
                config
            }
        } else {
            tracing::info!(
                "[AudioService] Jitter config update: min_depth={}ms, comfort_cap={}ms, static={:?}",
                config.min_depth_ms,
                config.comfort_cap_ms,
                config.static_target_ms,
            );
            config
        };

        self.session
            .update_jitter_config(effective_config.clone())
            .await;
        for slot in [&self.active_route, &self.last_route] {
            if let Some(route) = slot.lock().unwrap().as_mut() {
                route.jitter_config = effective_config.clone();
            }
        }
        Ok(())
    }

    /// Re-measures the phone-side link and, while the session runs in Auto,
    /// re-applies the network-aware override.
    ///
    /// Auto used to be resolved exactly once, from the pair cached at connect
    /// time, so a phone that slid from a clean 5 GHz channel onto 2.4 GHz kept
    /// the 5 GHz window for the whole session — the buffer stayed too shallow
    /// for the new band and the audio starved. The UI calls this on a timer
    /// (and on Wi-Fi changes); a non-Auto preset is left untouched.
    pub async fn refresh_network_link_pair(&self, phone: NetworkLink) -> Option<LinkPair> {
        let pair = {
            let mut cached = self.cached_link_pair.lock().unwrap();
            let current = (*cached)?;
            if current.phone == phone {
                current
            } else {
                let updated = LinkPair {
                    phone,
                    pc: current.pc,
                };
                *cached = Some(updated);
                tracing::info!(
                    "[AudioService] Phone link changed: {:?} → {:?}",
                    current.phone,
                    phone,
                );
                updated
            }
        };

        let auto = self
            .session
            .session_info()
            .await
            .is_some_and(|info| info.jitter_config.is_auto_sentinel());
        if auto {
            let effective = JitterConfig::for_link_pair(pair);
            tracing::info!(
                "[AudioService] Auto re-evaluated on link refresh: {:?} → min={}ms cap={}ms",
                pair.effective_link(),
                effective.min_depth_ms,
                effective.comfort_cap_ms,
            );
            self.session.update_jitter_config(effective).await;
        }

        Some(pair)
    }

    pub async fn set_volume(&self, linear: f32) -> Result<(), String> {
        if !linear.is_finite() || linear < 0.0 {
            return Err("Playback gain must be finite and non-negative".to_string());
        }
        let effective = {
            let mut mix = self.volume_mix.lock().unwrap();
            mix.user_gain = linear;
            mix.effective()
        };
        self.session.set_volume(effective).await;
        Ok(())
    }

    pub async fn set_match_pc_volume(&self, enabled: bool) -> Result<(), String> {
        let effective = {
            let mut mix = self.volume_mix.lock().unwrap();
            mix.match_pc = enabled;
            mix.effective()
        };
        self.session.set_volume(effective).await;
        Ok(())
    }

    /// Restore both persisted playback settings together after a new connection.
    /// This avoids retaining stale in-memory values across disconnect/reconnect.
    pub async fn apply_playback_settings(
        &self,
        user_gain: f32,
        match_pc: bool,
    ) -> Result<(), String> {
        if !user_gain.is_finite() || user_gain < 0.0 {
            return Err("Playback gain must be a finite non-negative value".to_string());
        }

        let effective = {
            let mut mix = self.volume_mix.lock().unwrap();
            mix.user_gain = user_gain;
            mix.match_pc = match_pc;
            mix.effective()
        };
        self.session.set_volume(effective).await;
        Ok(())
    }

    #[cfg(test)]
    pub fn volume_mix(&self) -> VolumeMix {
        *self.volume_mix.lock().unwrap()
    }

    pub fn get_cached_link_pair(&self) -> Option<LinkPair> {
        *self.cached_link_pair.lock().unwrap()
    }

    /// Snapshot of the live backend session, or `None` when nothing is
    /// connected. Lets the frontend re-adopt a session that outlived its
    /// WebView (lock screen / background recreation) instead of reconnecting.
    pub async fn active_session_info(&self) -> Option<crate::traits::SessionInfo> {
        self.session.session_info().await
    }

    pub async fn get_audio_sources(
        &self,
        ip: IpAddr,
    ) -> Result<
        (
            Vec<AudioSource>,
            gemacast_core::domain::types::StreamerCapabilities,
        ),
        String,
    > {
        let client = self.client_factory.create(ip);
        client.get_audio_sources().await
    }

    pub async fn probe_streamer(
        &self,
        ip: IpAddr,
        device_id: DeviceId,
    ) -> Result<gemacast_core::control::types::PresenceResponse, String> {
        #[cfg(target_os = "android")]
        if !NetworkInterfaces::is_wifi_lan_address(ip) {
            return Err(format!("Target {ip} is not on the active Wi-Fi/LAN subnet"));
        }
        let client = self
            .client_factory
            .create_with_timeout(ip, DISCOVERY_SELECTION_PROBE_TIMEOUT);
        client.probe(Some(device_id)).await
    }

    pub async fn change_audio_source(
        &self,
        ip: IpAddr,
        device_id: DeviceId,
        source: AudioSource,
    ) -> Result<(), String> {
        let client = self.client_factory.create(ip);
        client.change_source(device_id, source).await
    }

    pub async fn change_audio_bitrate(
        &self,
        ip: IpAddr,
        device_id: DeviceId,
        bitrate: Option<i32>,
        min_bitrate: Option<i32>,
    ) -> Result<(), String> {
        let client = self.client_factory.create(ip);
        client
            .change_bitrate(device_id, bitrate, min_bitrate)
            .await?;
        self.session.update_bitrate(bitrate).await;
        for slot in [&self.active_route, &self.last_route] {
            if let Some(route) = slot.lock().unwrap().as_mut() {
                route.bitrate = bitrate;
            }
        }
        Ok(())
    }

    pub async fn get_process_list(
        &self,
        ip: IpAddr,
    ) -> Result<Vec<gemacast_core::domain::types::ProcessInfo>, String> {
        let client = self.client_factory.create(ip);
        client.get_process_list().await
    }

    pub async fn establish_websocket(
        &self,
        streamer_ip: IpAddr,
        device_id: String,
    ) -> Result<(), String> {
        let client_factory = self.client_factory.clone();
        let session = self.session.clone();
        let notifier = self.notifier.clone();
        let volume_mix = self.volume_mix.clone();
        let task = tokio::spawn(async move {
            const RETRY_DELAYS: [std::time::Duration; 4] = [
                std::time::Duration::from_millis(250),
                std::time::Duration::from_millis(500),
                std::time::Duration::from_secs(1),
                std::time::Duration::from_secs(2),
            ];

            for retry_delay in RETRY_DELAYS
                .into_iter()
                .chain(std::iter::once(std::time::Duration::ZERO))
            {
                if session.session_info().await.is_none() {
                    return;
                }
                let credentials =
                    client_factory.session_credentials(streamer_ip, &DeviceId(device_id.clone()));
                let ws_client = match gemacast_core::control::WsControlClient::new_with_credentials(
                    streamer_ip,
                    &device_id,
                    credentials
                        .as_ref()
                        .map(|credentials| credentials.token.as_str()),
                    credentials
                        .as_ref()
                        .map(|credentials| credentials.pc_certificate_fingerprint.as_str()),
                )
                .await
                {
                    Ok(client) => client,
                    Err(error) => {
                        tracing::warn!("WebSocket connection failed: {error}");
                        if retry_delay.is_zero() {
                            return;
                        }
                        tokio::time::sleep(retry_delay).await;
                        continue;
                    }
                };

                loop {
                    match ws_client.recv_event().await {
                        Ok(gemacast_core::control::types::WsEvent::HeartbeatAcknowledged) => {
                            session.record_control_heartbeat().await;
                        }
                        Ok(gemacast_core::control::types::WsEvent::Disconnect) => {
                            notifier.emit_ws_disconnect();
                            return;
                        }
                        Ok(gemacast_core::control::types::WsEvent::Error { message }) => {
                            notifier.emit_ws_error(message);
                            notifier.emit_ws_disconnect();
                            return;
                        }
                        Ok(gemacast_core::control::types::WsEvent::VolumeChanged {
                            level,
                            muted,
                        }) => {
                            VolumeController::apply_pc_state(
                                &volume_mix,
                                session.as_ref(),
                                level,
                                muted,
                            )
                            .await;
                            notifier.emit_pc_volume_changed(level, muted);
                        }
                        Err(error) => {
                            tracing::warn!("WebSocket control channel dropped: {error}");
                            if retry_delay.is_zero() {
                                return;
                            }
                            tokio::time::sleep(retry_delay).await;
                            break;
                        }
                    }
                }
            }
        });

        self.session.start_ws_client(task).await;
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::testing::mocks::*;
    use crate::traits::SessionInfo;

    async fn apply_pc_state(service: &AudioService, level: f32, muted: bool) {
        VolumeController::apply_pc_state(
            &service.volume_mix,
            service.session.as_ref(),
            level,
            muted,
        )
        .await;
    }

    fn make_service(
        session: Arc<MockSessionManager>,
        client: Arc<MockStreamerControlClient>,
        platform: Arc<MockPlatformService>,
    ) -> AudioService {
        make_service_with_notifier(
            session,
            client,
            platform,
            Arc::new(MockFrontendNotifier::new()),
        )
    }

    fn make_service_with_notifier(
        session: Arc<MockSessionManager>,
        client: Arc<MockStreamerControlClient>,
        platform: Arc<MockPlatformService>,
        notifier: Arc<MockFrontendNotifier>,
    ) -> AudioService {
        let factory = Arc::new(MockStreamerControlClientFactory::new(client));
        AudioService::new(
            session,
            factory,
            notifier,
            platform,
            Arc::new(AtomicBool::new(false)),
        )
    }

    #[tokio::test]
    async fn output_route_restart_received_while_paused_waits_for_user_resume() {
        let info = SessionInfo {
            exclusive_mode: false,
            exclusive_granted: false,
            is_playing: false,
            bitrate: None,
            jitter_config: JitterConfig::default(),
            target_ip: None,
            device_id: "phone-1".into(),
            network_link: gemacast_core::domain::types::NetworkLink::WifiUnknown,
        };
        let session = Arc::new(MockSessionManager::new().with_session_info(info));
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = Arc::new(make_service(session.clone(), client, platform));
        service.is_streaming.store(true, Ordering::Release);
        let (route_restart_tx, route_restart_rx) = mpsc::unbounded_channel();

        let worker = tokio::spawn(
            service
                .clone()
                .run_output_route_restart_loop(route_restart_rx),
        );
        route_restart_tx.send(()).unwrap();
        drop(route_restart_tx);
        worker.await.unwrap();

        assert!(service.output_route_restart_pending.load(Ordering::Acquire));
        assert!(
            !session
                .take_calls()
                .iter()
                .any(|call| matches!(call, SessionCall::StartSession { .. }))
        );

        service.start_audio_playback(None).await.unwrap();

        let calls = session.take_calls();
        assert!(
            calls
                .iter()
                .any(|call| matches!(call, SessionCall::StartSession { .. })),
            "a paused route recovery should rebuild on explicit resume"
        );
        assert!(
            !calls
                .iter()
                .any(|call| matches!(call, SessionCall::ResumePlayback)),
            "the dead playback control must not be resumed"
        );
        assert!(!service.output_route_restart_pending.load(Ordering::Acquire));
    }

    #[tokio::test]
    async fn stopped_stream_ignores_a_queued_output_route_notification() {
        let info = SessionInfo {
            exclusive_mode: false,
            exclusive_granted: false,
            is_playing: true,
            bitrate: None,
            jitter_config: JitterConfig::default(),
            target_ip: None,
            device_id: "phone-1".into(),
            network_link: gemacast_core::domain::types::NetworkLink::WifiUnknown,
        };
        let session = Arc::new(MockSessionManager::new().with_session_info(info));
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = Arc::new(make_service(session.clone(), client, platform));
        service.is_streaming.store(true, Ordering::Release);

        service.notify_streaming_stopped().await;
        assert!(!service.is_streaming.load(Ordering::Acquire));

        let (route_restart_tx, route_restart_rx) = mpsc::unbounded_channel();
        let worker = tokio::spawn(
            service
                .clone()
                .run_output_route_restart_loop(route_restart_rx),
        );
        route_restart_tx.send(()).unwrap();
        drop(route_restart_tx);
        worker.await.unwrap();

        assert!(
            !session
                .take_calls()
                .iter()
                .any(|call| matches!(call, SessionCall::StartSession { .. })),
            "a stale route notification must not revive a stopped stream"
        );
        assert!(!service.output_route_restart_pending.load(Ordering::Acquire));
    }

    #[tokio::test]
    async fn output_route_restart_loop_coalesces_duplicate_native_notifications() {
        let info = SessionInfo {
            exclusive_mode: false,
            exclusive_granted: false,
            is_playing: true,
            bitrate: None,
            jitter_config: JitterConfig::default(),
            target_ip: None,
            device_id: "phone-1".into(),
            network_link: gemacast_core::domain::types::NetworkLink::WifiUnknown,
        };
        let session = Arc::new(MockSessionManager::new().with_session_info(info));
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = Arc::new(make_service(session.clone(), client, platform));
        service.is_streaming.store(true, Ordering::Release);
        let (route_restart_tx, route_restart_rx) = mpsc::unbounded_channel();

        let worker = tokio::spawn(
            service
                .clone()
                .run_output_route_restart_loop(route_restart_rx),
        );
        route_restart_tx.send(()).unwrap();
        route_restart_tx.send(()).unwrap();
        drop(route_restart_tx);
        worker.await.unwrap();

        let starts = session
            .take_calls()
            .iter()
            .filter(|call| matches!(call, SessionCall::StartSession { .. }))
            .count();
        assert_eq!(
            starts, 1,
            "one physical route transition should rebuild once"
        );
    }

    #[tokio::test]
    async fn restarting_session_should_restore_the_websocket_control_channel() {
        let info = SessionInfo {
            exclusive_mode: false,
            exclusive_granted: false,
            is_playing: true,
            bitrate: Some(128_000),
            jitter_config: JitterConfig::default(),
            target_ip: Some("192.168.1.5".parse().unwrap()),
            device_id: "phone-1".into(),
            network_link: gemacast_core::domain::types::NetworkLink::WifiUnknown,
        };
        let session = Arc::new(MockSessionManager::new().with_session_info(info));
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session.clone(), client, platform.clone());

        service.restart_session(true).await.unwrap();

        let calls = session.take_calls();
        assert!(calls.iter().any(|call| matches!(
            call,
            SessionCall::StartSession {
                exclusive_mode: true,
                ..
            }
        )));
        assert!(
            calls
                .iter()
                .any(|call| matches!(call, SessionCall::StartWsClient)),
            "restarting playback must recreate the WebSocket control task"
        );
        assert!(platform.take_calls().iter().any(|call| matches!(
            call,
            PlatformCall::SyncService {
                state: PlaybackState::Playing,
                is_exclusive: true,
            }
        )));
    }

    #[tokio::test]
    async fn connect_should_send_http_then_start_session() {
        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session.clone(), client.clone(), platform.clone());

        service
            .connect_to_streamer(ConnectParams {
                ip: "192.168.1.5".to_string(),
                device_id: DeviceId("phone-1".into()),
                device_name: "My Phone".into(),
                streamer_device_id: None,
                streamer_device_name: None,
                exclusive_mode: false,
                jitter_config: JitterConfig::default(),
                bitrate: None,
                phone_network_link: None,
            })
            .await
            .unwrap();

        let client_calls = client.take_calls();
        assert_eq!(client_calls.len(), 1);
        assert!(matches!(
            &client_calls[0],
            ControlClientCall::Connect { device_id } if device_id.0 == "phone-1"
        ));

        let session_calls = session.take_calls();
        assert!(
            session_calls
                .iter()
                .any(|c| matches!(c, SessionCall::StartSession { .. }))
        );

        let platform_calls = platform.take_calls();
        assert!(
            platform_calls
                .iter()
                .any(|c| matches!(c, PlatformCall::SetStreamingFlag { active: true }))
        );
        assert!(platform_calls.iter().any(|c| matches!(
            c,
            PlatformCall::SyncService {
                state: PlaybackState::Playing,
                ..
            }
        )));
    }

    #[tokio::test]
    async fn presence_from_the_same_pc_at_a_new_dhcp_address_rebinds_session() {
        let info = SessionInfo {
            exclusive_mode: false,
            exclusive_granted: false,
            is_playing: true,
            bitrate: Some(128_000),
            jitter_config: JitterConfig::default(),
            target_ip: Some("192.168.1.5".parse().unwrap()),
            device_id: "phone-1".into(),
            network_link: gemacast_core::domain::types::NetworkLink::Wifi5Ghz,
        };
        let session = Arc::new(MockSessionManager::new().with_session_info(info));
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = Arc::new(make_service(
            session.clone(),
            client.clone(),
            platform.clone(),
        ));

        service
            .connect_to_streamer(ConnectParams {
                ip: "192.168.1.5".to_string(),
                device_id: DeviceId("phone-1".into()),
                device_name: "My Phone".into(),
                streamer_device_id: Some("pc-1".into()),
                streamer_device_name: Some("My PC".into()),
                exclusive_mode: false,
                jitter_config: JitterConfig::default(),
                bitrate: Some(128_000),
                phone_network_link: Some(gemacast_core::domain::types::NetworkLink::Wifi5Ghz),
            })
            .await
            .unwrap();
        client.take_calls();
        session.take_calls();
        platform.take_calls();

        // Unrelated PCs must not touch the active session.
        service.on_peer_presence(
            &DeviceId("pc-other".into()),
            "192.168.1.31".parse().unwrap(),
            "Other PC",
        );
        tokio::task::yield_now().await;
        assert!(client.take_calls().is_empty());

        service.on_peer_presence(
            &DeviceId("pc-1".into()),
            "192.168.1.31".parse().unwrap(),
            "My PC",
        );
        tokio::time::sleep(std::time::Duration::from_millis(80)).await;

        let client_calls = client.take_calls();
        assert_eq!(
            client_calls.len(),
            1,
            "moved PC should trigger one reconnect"
        );
        assert!(
            session
                .take_calls()
                .iter()
                .any(|call| matches!(call, SessionCall::StartSession { .. }))
        );
        let route_ip = service
            .active_route
            .lock()
            .unwrap()
            .as_ref()
            .unwrap()
            .target_ip;
        assert_eq!(route_ip, "192.168.1.31".parse::<IpAddr>().unwrap());
        assert!(platform.take_calls().iter().any(|call| matches!(
            call,
            PlatformCall::SyncService {
                state: PlaybackState::Playing,
                ..
            }
        )));
    }

    #[tokio::test]
    async fn presence_returning_after_silence_rebuilds_even_at_the_same_ip() {
        let info = SessionInfo {
            exclusive_mode: false,
            exclusive_granted: false,
            is_playing: true,
            bitrate: None,
            jitter_config: JitterConfig::default(),
            target_ip: Some("192.168.1.5".parse().unwrap()),
            device_id: "phone-1".into(),
            network_link: gemacast_core::domain::types::NetworkLink::Wifi5Ghz,
        };
        let session = Arc::new(MockSessionManager::new().with_session_info(info));
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = Arc::new(make_service(session.clone(), client.clone(), platform));

        service
            .connect_to_streamer(ConnectParams {
                ip: "192.168.1.5".to_string(),
                device_id: DeviceId("phone-1".into()),
                device_name: "My Phone".into(),
                streamer_device_id: Some("pc-1".into()),
                streamer_device_name: Some("My PC".into()),
                exclusive_mode: false,
                jitter_config: JitterConfig::default(),
                bitrate: None,
                phone_network_link: None,
            })
            .await
            .unwrap();
        client.take_calls();
        session.take_calls();

        // Normal 1 Hz presence refreshes must be a no-op.
        service.on_peer_presence(
            &DeviceId("pc-1".into()),
            "192.168.1.5".parse().unwrap(),
            "My PC",
        );
        tokio::time::sleep(std::time::Duration::from_millis(40)).await;
        assert!(client.take_calls().is_empty());

        // A long absence followed by presence means the PC (or its app) restarted.
        *service.last_peer_presence.lock().unwrap() =
            Some(std::time::Instant::now() - std::time::Duration::from_secs(13));
        service.on_peer_presence(
            &DeviceId("pc-1".into()),
            "192.168.1.5".parse().unwrap(),
            "My PC",
        );
        tokio::time::sleep(std::time::Duration::from_millis(80)).await;
        assert_eq!(client.take_calls().len(), 1);
        assert!(
            session
                .take_calls()
                .iter()
                .any(|call| matches!(call, SessionCall::StartSession { .. }))
        );
    }

    #[tokio::test]
    async fn failed_presence_gap_rebind_is_not_retried_on_every_1hz_frame() {
        let info = SessionInfo {
            exclusive_mode: false,
            exclusive_granted: false,
            is_playing: true,
            bitrate: None,
            jitter_config: JitterConfig::default(),
            target_ip: Some("192.168.1.5".parse().unwrap()),
            device_id: "phone-1".into(),
            network_link: gemacast_core::domain::types::NetworkLink::Wifi5Ghz,
        };
        let session = Arc::new(MockSessionManager::new().with_session_info(info));
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = Arc::new(make_service(session.clone(), client.clone(), platform));

        service
            .connect_to_streamer(ConnectParams {
                ip: "192.168.1.5".to_string(),
                device_id: DeviceId("phone-1".into()),
                device_name: "My Phone".into(),
                streamer_device_id: Some("pc-1".into()),
                streamer_device_name: Some("My PC".into()),
                exclusive_mode: false,
                jitter_config: JitterConfig::default(),
                bitrate: None,
                phone_network_link: None,
            })
            .await
            .unwrap();
        client.take_calls();
        session.take_calls();

        client.set_connect_error(Some("temporary rejection".into()));
        *service.last_peer_presence.lock().unwrap() =
            Some(std::time::Instant::now() - std::time::Duration::from_secs(13));
        service.on_peer_presence(
            &DeviceId("pc-1".into()),
            "192.168.1.5".parse().unwrap(),
            "My PC",
        );
        tokio::time::sleep(std::time::Duration::from_millis(80)).await;
        assert_eq!(
            client.take_calls().len(),
            1,
            "the return-after-gap frame should trigger exactly one attempt"
        );
        let last = service.last_peer_presence.lock().unwrap().unwrap();
        assert!(
            last.elapsed() < std::time::Duration::from_secs(5),
            "the gap-closing frame must refresh last_peer_presence even if rebind fails"
        );

        // 1 Hz presence frames after a failed rebind must be no-ops, not treated
        // as another 12s gap each time.
        for _ in 0..3 {
            service.on_peer_presence(
                &DeviceId("pc-1".into()),
                "192.168.1.5".parse().unwrap(),
                "My PC",
            );
            tokio::time::sleep(std::time::Duration::from_millis(20)).await;
        }
        assert!(
            client.take_calls().is_empty(),
            "failed gap rebind must not retry on every subsequent presence frame"
        );
    }

    #[tokio::test]
    async fn rebind_to_moved_pc_keeps_user_pause_intent() {
        let info = SessionInfo {
            exclusive_mode: false,
            exclusive_granted: false,
            is_playing: false,
            bitrate: None,
            jitter_config: JitterConfig::default(),
            target_ip: Some("192.168.1.5".parse().unwrap()),
            device_id: "phone-1".into(),
            network_link: gemacast_core::domain::types::NetworkLink::Wifi5Ghz,
        };
        let session = Arc::new(MockSessionManager::new().with_session_info(info));
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = Arc::new(make_service(session.clone(), client, platform.clone()));

        service
            .connect_to_streamer(ConnectParams {
                ip: "192.168.1.5".to_string(),
                device_id: DeviceId("phone-1".into()),
                device_name: "My Phone".into(),
                streamer_device_id: Some("pc-1".into()),
                streamer_device_name: Some("My PC".into()),
                exclusive_mode: false,
                jitter_config: JitterConfig::default(),
                bitrate: None,
                phone_network_link: None,
            })
            .await
            .unwrap();
        session.take_calls();
        platform.take_calls();

        service.on_peer_presence(
            &DeviceId("pc-1".into()),
            "192.168.1.31".parse().unwrap(),
            "My PC",
        );
        tokio::time::sleep(std::time::Duration::from_millis(80)).await;

        assert!(
            session
                .take_calls()
                .iter()
                .any(|call| matches!(call, SessionCall::PausePlayback))
        );
        assert!(platform.take_calls().iter().any(|call| matches!(
            call,
            PlatformCall::SyncService {
                state: PlaybackState::Paused,
                ..
            }
        )));
    }

    #[tokio::test]
    async fn notification_resume_uses_freshly_observed_peer_before_resuming_old_target() {
        let info = SessionInfo {
            exclusive_mode: false,
            exclusive_granted: false,
            is_playing: false,
            bitrate: None,
            jitter_config: JitterConfig::default(),
            target_ip: Some("192.168.1.5".parse().unwrap()),
            device_id: "phone-1".into(),
            network_link: gemacast_core::domain::types::NetworkLink::Wifi5Ghz,
        };
        let session = Arc::new(MockSessionManager::new().with_session_info(info));
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = Arc::new(make_service(session.clone(), client.clone(), platform));

        service
            .connect_to_streamer(ConnectParams {
                ip: "192.168.1.5".to_string(),
                device_id: DeviceId("phone-1".into()),
                device_name: "My Phone".into(),
                streamer_device_id: Some("pc-1".into()),
                streamer_device_name: Some("My PC".into()),
                exclusive_mode: false,
                jitter_config: JitterConfig::default(),
                bitrate: None,
                phone_network_link: None,
            })
            .await
            .unwrap();
        client.take_calls();
        session.take_calls();

        *service.observed_peer.lock().unwrap() = Some(ObservedPeer {
            ip: "192.168.1.31".parse().unwrap(),
            streamer_name: "My PC".into(),
            force_rejoin: true,
        });
        service.start_audio_playback(None).await.unwrap();

        assert_eq!(client.take_calls().len(), 1);
        let calls = session.take_calls();
        assert!(
            calls
                .iter()
                .any(|call| matches!(call, SessionCall::StartSession { .. }))
        );
        assert!(
            !calls
                .iter()
                .any(|call| matches!(call, SessionCall::ResumePlayback)),
            "must not resume the dead session bound to the old IP"
        );
        assert_eq!(
            service
                .active_route
                .lock()
                .unwrap()
                .as_ref()
                .unwrap()
                .target_ip,
            "192.168.1.31".parse::<IpAddr>().unwrap()
        );
    }

    #[tokio::test]
    async fn notification_resume_rebuilds_session_from_remembered_route_after_kill() {
        // No live SessionInfo: simulates the WebView having handled link loss
        // (kill_playback) while the PC was still down.
        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = Arc::new(make_service(
            session.clone(),
            client.clone(),
            platform.clone(),
        ));

        service
            .connect_to_streamer(ConnectParams {
                ip: "192.168.0.29".to_string(),
                device_id: DeviceId("phone-1".into()),
                device_name: "My Phone".into(),
                streamer_device_id: Some("pc-1".into()),
                streamer_device_name: Some("My PC".into()),
                exclusive_mode: false,
                jitter_config: JitterConfig::default(),
                bitrate: Some(128_000),
                phone_network_link: Some(gemacast_core::domain::types::NetworkLink::Wifi5Ghz),
            })
            .await
            .unwrap();
        client.take_calls();
        session.take_calls();
        platform.take_calls();

        // Explicit pause: kill_playback after this must NOT arm auto-resume.
        service.stop_audio_playback(None, None).await.unwrap();
        service.kill_playback().await.unwrap();
        client.take_calls();
        session.take_calls();
        platform.take_calls();

        // Presences update the remembered address without eagerly reconnecting
        // behind the WebView's back while there is no live session.
        service.on_peer_presence(
            &DeviceId("pc-1".into()),
            "192.168.0.31".parse().unwrap(),
            "My PC",
        );
        tokio::time::sleep(std::time::Duration::from_millis(40)).await;
        assert!(client.take_calls().is_empty());

        let resolved = service.start_audio_playback(None).await.unwrap();
        assert_eq!(resolved.as_deref(), Some("192.168.0.31"));
        assert_eq!(client.take_calls().len(), 1);
        assert!(
            session
                .take_calls()
                .iter()
                .any(|call| matches!(call, SessionCall::StartSession { .. }))
        );
        let active = service
            .active_route
            .lock()
            .unwrap()
            .as_ref()
            .unwrap()
            .clone();
        assert_eq!(active.target_ip, "192.168.0.31".parse::<IpAddr>().unwrap());
        assert_eq!(active.phone_device_id.0, "phone-1");
        assert_eq!(active.bitrate, Some(128_000));
    }

    #[tokio::test]
    async fn presence_after_kill_while_playing_auto_resumes_in_background() {
        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let notifier = Arc::new(MockFrontendNotifier::new());
        let service = Arc::new(make_service_with_notifier(
            session.clone(),
            client.clone(),
            platform.clone(),
            notifier.clone(),
        ));

        service
            .connect_to_streamer(ConnectParams {
                ip: "192.168.0.29".to_string(),
                device_id: DeviceId("phone-1".into()),
                device_name: "My Phone".into(),
                streamer_device_id: Some("pc-1".into()),
                streamer_device_name: Some("My PC".into()),
                exclusive_mode: false,
                jitter_config: JitterConfig::default(),
                bitrate: Some(128_000),
                phone_network_link: Some(NetworkLink::Wifi5Ghz),
            })
            .await
            .unwrap();
        assert!(service.play_intent.load(Ordering::Acquire));
        client.take_calls();
        session.take_calls();
        platform.take_calls();
        notifier.take_events();

        // Link loss tears the stream down but remembers the play intent and
        // leaves the foreground service in its paused/dormant state.
        service.kill_playback().await.unwrap();
        assert!(service.auto_resume_pending.load(Ordering::Acquire));
        assert!(platform.take_calls().iter().any(|call| matches!(
            call,
            PlatformCall::SyncService {
                state: PlaybackState::Paused,
                ..
            }
        )));
        client.take_calls();
        session.take_calls();

        // Phone returns home; the PC's Presence carries its current address.
        service.on_peer_presence(
            &DeviceId("pc-1".into()),
            "192.168.0.31".parse().unwrap(),
            "My PC",
        );
        tokio::time::sleep(std::time::Duration::from_millis(60)).await;

        assert_eq!(client.take_calls().len(), 1, "auto-resume connects once");
        assert!(
            session
                .take_calls()
                .iter()
                .any(|call| matches!(call, SessionCall::StartSession { .. }))
        );
        let active = service
            .active_route
            .lock()
            .unwrap()
            .as_ref()
            .unwrap()
            .clone();
        assert_eq!(active.target_ip, "192.168.0.31".parse::<IpAddr>().unwrap());
        assert_eq!(active.bitrate, Some(128_000));
        assert!(!service.auto_resume_pending.load(Ordering::Acquire));
        assert!(
            notifier.take_events().iter().any(|event| matches!(
                event,
                FrontendEvent::AutoResumed { ip, streamer_device_id }
                    if ip == "192.168.0.31" && streamer_device_id == "pc-1"
            )),
            "frontend must be told so it can cancel its own reconnect timer"
        );
    }

    #[tokio::test]
    async fn pc_link_loss_keeps_hot_reconnecting_state_and_auto_resumes() {
        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let notifier = Arc::new(MockFrontendNotifier::new());
        let service = Arc::new(make_service_with_notifier(
            session.clone(),
            client.clone(),
            platform.clone(),
            notifier.clone(),
        ));

        service
            .connect_to_streamer(ConnectParams {
                ip: "192.168.0.29".to_string(),
                device_id: DeviceId("phone-1".into()),
                device_name: "My Phone".into(),
                streamer_device_id: Some("pc-1".into()),
                streamer_device_name: Some("My PC".into()),
                exclusive_mode: false,
                jitter_config: JitterConfig::default(),
                bitrate: None,
                phone_network_link: Some(NetworkLink::Wifi5Ghz),
            })
            .await
            .unwrap();
        client.take_calls();
        session.take_calls();
        platform.take_calls();
        notifier.take_events();

        service.enter_pc_reconnect().await.unwrap();
        assert!(service.auto_resume_pending.load(Ordering::Acquire));
        assert!(service.last_route.lock().unwrap().is_some());
        let platform_calls = platform.take_calls();
        assert!(
            platform_calls.iter().any(|call| matches!(
                call,
                PlatformCall::SyncService {
                    state: PlaybackState::Reconnecting,
                    ..
                }
            )),
            "PC-only link loss must keep the native session hot, got {platform_calls:?}"
        );
        assert!(
            !platform_calls.iter().any(|call| matches!(
                call,
                PlatformCall::SyncService {
                    state: PlaybackState::Paused,
                    ..
                }
            )),
            "PC reboot must not auto-pause"
        );

        // Same PC returns (possibly after a DHCP change).
        service.on_peer_presence(
            &DeviceId("pc-1".into()),
            "192.168.0.31".parse().unwrap(),
            "My PC",
        );
        tokio::time::sleep(std::time::Duration::from_millis(60)).await;

        assert_eq!(client.take_calls().len(), 1, "hot reconnect connects once");
        assert!(
            session
                .take_calls()
                .iter()
                .any(|call| matches!(call, SessionCall::StartSession { .. }))
        );
        assert!(platform.take_calls().iter().any(|call| matches!(
            call,
            PlatformCall::SyncService {
                state: PlaybackState::Playing,
                ..
            }
        )));
        assert!(!service.auto_resume_pending.load(Ordering::Acquire));
        assert!(notifier.take_events().iter().any(|event| matches!(
            event,
            FrontendEvent::AutoResumed { ip, streamer_device_id }
                if ip == "192.168.0.31" && streamer_device_id == "pc-1"
        )));
    }

    #[tokio::test]
    async fn explicit_pause_during_hot_reconnect_cancels_auto_resume() {
        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = Arc::new(make_service(session, client.clone(), platform.clone()));

        service
            .connect_to_streamer(ConnectParams {
                ip: "192.168.0.29".to_string(),
                device_id: DeviceId("phone-1".into()),
                device_name: "My Phone".into(),
                streamer_device_id: Some("pc-1".into()),
                streamer_device_name: Some("My PC".into()),
                exclusive_mode: false,
                jitter_config: JitterConfig::default(),
                bitrate: None,
                phone_network_link: Some(NetworkLink::Wifi5Ghz),
            })
            .await
            .unwrap();
        client.take_calls();
        platform.take_calls();

        service.enter_pc_reconnect().await.unwrap();
        platform.take_calls();
        service.stop_audio_playback(None, None).await.unwrap();
        assert!(platform.take_calls().iter().any(|call| matches!(
            call,
            PlatformCall::SyncService {
                state: PlaybackState::Paused,
                ..
            }
        )));
        assert!(!service.auto_resume_pending.load(Ordering::Acquire));

        service.on_peer_presence(
            &DeviceId("pc-1".into()),
            "192.168.0.31".parse().unwrap(),
            "My PC",
        );
        tokio::time::sleep(std::time::Duration::from_millis(40)).await;
        assert!(
            client.take_calls().is_empty(),
            "explicit pause during reconnect must stay paused"
        );
    }

    #[tokio::test]
    async fn paused_session_does_not_auto_resume_after_kill() {
        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = Arc::new(make_service(session, client.clone(), platform.clone()));

        service
            .connect_to_streamer(ConnectParams {
                ip: "192.168.0.29".to_string(),
                device_id: DeviceId("phone-1".into()),
                device_name: "My Phone".into(),
                streamer_device_id: Some("pc-1".into()),
                streamer_device_name: Some("My PC".into()),
                exclusive_mode: false,
                jitter_config: JitterConfig::default(),
                bitrate: None,
                phone_network_link: None,
            })
            .await
            .unwrap();
        service.stop_audio_playback(None, None).await.unwrap();
        service.kill_playback().await.unwrap();
        assert!(platform.take_calls().iter().any(|call| matches!(
            call,
            PlatformCall::SyncService {
                state: PlaybackState::Stopped,
                ..
            }
        )));
        client.take_calls();

        service.on_peer_presence(
            &DeviceId("pc-1".into()),
            "192.168.0.31".parse().unwrap(),
            "My PC",
        );
        tokio::time::sleep(std::time::Duration::from_millis(40)).await;
        assert!(
            client.take_calls().is_empty(),
            "explicit pause must not be overridden by auto-resume"
        );
        assert!(!service.auto_resume_pending.load(Ordering::Acquire));
    }

    #[tokio::test]
    async fn notification_resume_without_session_or_remembered_route_fails_cleanly() {
        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session, client, platform);

        let result = service.start_audio_playback(None).await;
        assert_eq!(result.unwrap_err(), "No active session");
    }

    #[tokio::test]
    async fn connect_should_disconnect_streamer_when_local_playback_start_fails() {
        let session =
            Arc::new(MockSessionManager::new().with_start_error("audio output failed".into()));
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session, client.clone(), platform);

        let result = service
            .connect_to_streamer(ConnectParams {
                ip: "192.168.1.5".to_string(),
                device_id: DeviceId("phone-1".into()),
                device_name: "My Phone".into(),
                streamer_device_id: None,
                streamer_device_name: None,
                exclusive_mode: false,
                jitter_config: JitterConfig::default(),
                bitrate: Some(128000),
                phone_network_link: None,
            })
            .await;

        assert_eq!(result.unwrap_err(), "audio output failed");
        assert!(client.take_calls().iter().any(|call| matches!(
            call,
            ControlClientCall::Disconnect { device_id } if device_id.0 == "phone-1"
        )));
        assert!(!service.is_streaming.load(Ordering::Relaxed));
    }

    #[tokio::test]
    async fn disconnect_should_stop_session_and_sync() {
        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session.clone(), client.clone(), platform.clone());

        service
            .disconnect_from_streamer("192.168.1.5".parse().unwrap(), DeviceId("phone-1".into()))
            .await
            .unwrap();

        let client_calls = client.take_calls();
        assert!(matches!(
            &client_calls[0],
            ControlClientCall::Disconnect { device_id } if device_id.0 == "phone-1"
        ));

        let session_calls = session.take_calls();
        assert!(
            session_calls
                .iter()
                .any(|c| matches!(c, SessionCall::StopSession))
        );

        let platform_calls = platform.take_calls();
        assert!(
            platform_calls
                .iter()
                .any(|c| matches!(c, PlatformCall::SetStreamingFlag { active: false }))
        );
    }

    #[tokio::test]
    async fn start_playback_should_call_resume_playback() {
        let session = Arc::new(MockSessionManager::new().with_session_info(SessionInfo {
            exclusive_mode: false,
            exclusive_granted: false,
            is_playing: false,
            bitrate: Some(128_000),
            jitter_config: JitterConfig::default(),
            target_ip: Some("192.168.1.5".parse().unwrap()),
            device_id: "phone-1".into(),
            network_link: gemacast_core::domain::types::NetworkLink::Unknown,
        }));
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session.clone(), client.clone(), platform.clone());

        service.start_audio_playback(None).await.unwrap();

        let session_calls = session.take_calls();
        assert!(
            session_calls
                .iter()
                .any(|c| matches!(c, SessionCall::ResumePlayback))
        );
    }

    #[tokio::test]
    async fn start_playback_should_not_send_http_reconnect() {
        let session = Arc::new(MockSessionManager::new().with_session_info(SessionInfo {
            exclusive_mode: false,
            exclusive_granted: false,
            is_playing: true,
            bitrate: Some(128000),
            jitter_config: JitterConfig::default(),
            target_ip: Some("192.168.1.5".parse().unwrap()),
            device_id: "phone-1".into(),
            network_link: gemacast_core::domain::types::NetworkLink::Unknown,
        }));
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session.clone(), client.clone(), platform.clone());

        service
            .start_audio_playback(Some(ResumeParams {
                ip: "192.168.1.5".parse().unwrap(),
                device_id: DeviceId("phone-1".into()),
                device_name: "My Phone".into(),
            }))
            .await
            .unwrap();

        let client_calls = client.take_calls();
        assert_eq!(client_calls.len(), 0);
    }

    #[tokio::test]
    async fn stop_playback_should_pause_not_stop_session() {
        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session.clone(), client.clone(), platform.clone());

        service
            .stop_audio_playback(
                Some("192.168.1.5".parse().unwrap()),
                Some(DeviceId("phone-1".into())),
            )
            .await
            .unwrap();

        let session_calls = session.take_calls();
        assert!(
            session_calls
                .iter()
                .any(|c| matches!(c, SessionCall::PausePlayback))
        );
        assert!(
            !session_calls
                .iter()
                .any(|c| matches!(c, SessionCall::StopSession))
        );

        let client_calls = client.take_calls();
        assert_eq!(client_calls.len(), 0);

        let platform_calls = platform.take_calls();
        assert!(platform_calls.iter().any(|c| matches!(
            c,
            PlatformCall::SyncService {
                state: PlaybackState::Paused,
                ..
            }
        )));
    }

    #[tokio::test]
    async fn kill_playback_should_stop_everything() {
        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session.clone(), client.clone(), platform.clone());

        service.kill_playback().await.unwrap();

        let session_calls = session.take_calls();
        assert!(
            session_calls
                .iter()
                .any(|c| matches!(c, SessionCall::StopSession))
        );

        let platform_calls = platform.take_calls();
        assert!(
            platform_calls
                .iter()
                .any(|c| matches!(c, PlatformCall::SetStreamingFlag { active: false }))
        );
        assert!(platform_calls.iter().any(|c| matches!(
            c,
            PlatformCall::SyncService {
                state: PlaybackState::Stopped,
                ..
            }
        )));
    }

    #[tokio::test]
    async fn notify_streaming_stopped_should_sync_the_service_to_stopped() {
        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session.clone(), client.clone(), platform.clone());

        service.notify_streaming_stopped().await;

        let platform_calls = platform.take_calls();
        assert!(
            platform_calls
                .iter()
                .any(|c| matches!(c, PlatformCall::SetStreamingFlag { active: false })),
            "the streaming flag must still be cleared"
        );
        assert!(
            platform_calls.iter().any(|c| matches!(
                c,
                PlatformCall::SyncService {
                    state: PlaybackState::Stopped,
                    ..
                }
            )),
            "notify_streaming_stopped must sync the service, got {platform_calls:?}"
        );
        assert!(!service.is_streaming.load(Ordering::Relaxed));
    }

    #[tokio::test]
    async fn every_stop_path_should_sync_the_service() {
        fn synced_stopped(calls: &[PlatformCall]) -> bool {
            calls.iter().any(|c| {
                matches!(
                    c,
                    PlatformCall::SyncService {
                        state: PlaybackState::Stopped,
                        ..
                    }
                )
            })
        }

        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(
            Arc::new(MockSessionManager::new()),
            Arc::new(MockStreamerControlClient::new()),
            platform.clone(),
        );
        service
            .disconnect_from_streamer("192.168.1.5".parse().unwrap(), DeviceId("phone-1".into()))
            .await
            .unwrap();
        assert!(
            synced_stopped(&platform.take_calls()),
            "disconnect_from_streamer must sync the service"
        );

        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(
            Arc::new(MockSessionManager::new()),
            Arc::new(MockStreamerControlClient::new()),
            platform.clone(),
        );
        service.kill_playback().await.unwrap();
        assert!(
            synced_stopped(&platform.take_calls()),
            "kill_playback must sync the service"
        );

        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(
            Arc::new(MockSessionManager::new()),
            Arc::new(MockStreamerControlClient::new()),
            platform.clone(),
        );
        service.notify_streaming_stopped().await;
        assert!(
            synced_stopped(&platform.take_calls()),
            "notify_streaming_stopped must sync the service"
        );
    }

    #[tokio::test]
    async fn change_bitrate_should_update_session_and_send_http() {
        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session.clone(), client.clone(), platform.clone());

        service
            .change_audio_bitrate(
                "192.168.1.5".parse().unwrap(),
                DeviceId("phone-1".into()),
                Some(256000),
                None,
            )
            .await
            .unwrap();

        let session_calls = session.take_calls();
        assert!(session_calls.iter().any(|c| matches!(
            c,
            SessionCall::UpdateBitrate {
                bitrate: Some(256000)
            }
        )));

        let client_calls = client.take_calls();
        assert!(matches!(
            &client_calls[0],
            ControlClientCall::ChangeBitrate {
                bitrate: Some(256000),
                ..
            }
        ));
    }

    #[tokio::test]
    async fn failed_bitrate_change_should_preserve_session_bitrate() {
        let session = Arc::new(MockSessionManager::new());
        let client =
            Arc::new(MockStreamerControlClient::new().with_change_bitrate_error("rejected".into()));
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session.clone(), client, platform);

        let result = service
            .change_audio_bitrate(
                "192.168.1.5".parse().unwrap(),
                DeviceId("phone-1".into()),
                Some(256000),
                None,
            )
            .await;

        assert_eq!(result.unwrap_err(), "rejected");
        assert!(
            !session
                .take_calls()
                .iter()
                .any(|call| matches!(call, SessionCall::UpdateBitrate { .. }))
        );
    }

    #[tokio::test]
    async fn update_jitter_config_should_reapply_cached_link_pair_for_auto_sentinel() {
        use gemacast_core::domain::types::NetworkLink;

        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session.clone(), client.clone(), platform.clone());

        let pair = LinkPair {
            phone: NetworkLink::Wifi5Ghz,
            pc: NetworkLink::Wifi5Ghz,
        };
        *service.cached_link_pair.lock().unwrap() = Some(pair);

        let auto_config = JitterConfig {
            min_depth_ms: 25,
            comfort_cap_ms: 1000,
            peak_decay_halflife_ms: 0,
            resume_threshold_pct: 0.25,
            static_target_ms: None,
            precise_target: false,
        };

        service.update_jitter_config(auto_config).await.unwrap();

        let calls = session.take_calls();
        assert!(
            calls
                .iter()
                .any(|c| matches!(c, SessionCall::UpdateJitterConfig)),
            "Expected UpdateJitterConfig call"
        );
    }

    #[tokio::test]
    async fn update_jitter_config_should_passthrough_non_auto_config() {
        use gemacast_core::domain::types::NetworkLink;

        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session.clone(), client.clone(), platform.clone());

        let pair = LinkPair {
            phone: NetworkLink::Wifi5Ghz,
            pc: NetworkLink::Wifi5Ghz,
        };
        *service.cached_link_pair.lock().unwrap() = Some(pair);

        let balanced_config = JitterConfig {
            min_depth_ms: 10,
            comfort_cap_ms: 200,
            peak_decay_halflife_ms: 3500,
            resume_threshold_pct: 0.75,
            static_target_ms: None,
            precise_target: false,
        };

        service.update_jitter_config(balanced_config).await.unwrap();

        let calls = session.take_calls();
        assert!(
            calls
                .iter()
                .any(|c| matches!(c, SessionCall::UpdateJitterConfig))
        );
    }

    #[tokio::test]
    async fn update_jitter_config_should_passthrough_auto_when_no_cache() {
        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session.clone(), client.clone(), platform.clone());

        assert!(service.cached_link_pair.lock().unwrap().is_none());

        let auto_config = JitterConfig {
            min_depth_ms: 25,
            comfort_cap_ms: 1000,
            peak_decay_halflife_ms: 0,
            resume_threshold_pct: 0.25,
            static_target_ms: None,
            precise_target: false,
        };

        service.update_jitter_config(auto_config).await.unwrap();

        let calls = session.take_calls();
        assert!(
            calls
                .iter()
                .any(|c| matches!(c, SessionCall::UpdateJitterConfig))
        );
    }

    #[tokio::test]
    async fn disconnect_should_clear_cached_link_pair() {
        use gemacast_core::domain::types::NetworkLink;

        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session.clone(), client.clone(), platform.clone());

        *service.cached_link_pair.lock().unwrap() = Some(LinkPair {
            phone: NetworkLink::Wifi5Ghz,
            pc: NetworkLink::Ethernet,
        });

        service
            .disconnect_from_streamer("192.168.1.5".parse().unwrap(), DeviceId("phone-1".into()))
            .await
            .unwrap();

        assert!(service.cached_link_pair.lock().unwrap().is_none());
    }

    #[tokio::test]
    async fn kill_playback_should_clear_cached_link_pair() {
        use gemacast_core::domain::types::NetworkLink;

        let session = Arc::new(MockSessionManager::new());
        let client = Arc::new(MockStreamerControlClient::new());
        let platform = Arc::new(MockPlatformService::new());
        let service = make_service(session.clone(), client.clone(), platform.clone());

        *service.cached_link_pair.lock().unwrap() = Some(LinkPair {
            phone: NetworkLink::WifiUnknown,
            pc: NetworkLink::Ethernet,
        });

        service.kill_playback().await.unwrap();

        assert!(service.cached_link_pair.lock().unwrap().is_none());
    }

    mod link_recovery {
        use super::*;

        const IP: &str = "192.168.1.5";
        const INTERVAL: Duration = Duration::from_secs(2);
        const BUDGET: Duration = Duration::from_secs(60);

        fn probe_count(calls: &[ControlClientCall]) -> usize {
            calls
                .iter()
                .filter(|c| matches!(c, ControlClientCall::Probe { .. }))
                .count()
        }

        async fn drain(service: &AudioService) {
            let handle = service.recovery_task.lock().unwrap().take();
            if let Some(handle) = handle {
                let _ = handle.await;
            }
        }

        #[tokio::test(start_paused = true)]
        async fn link_recovery_should_report_the_pc_registration_once_it_answers() {
            let session = Arc::new(MockSessionManager::new());
            let client = Arc::new(
                MockStreamerControlClient::new()
                    .with_probe_failures(3)
                    .with_probe_registration(Some(true)),
            );
            let platform = Arc::new(MockPlatformService::new());
            let notifier = Arc::new(MockFrontendNotifier::new());
            let service =
                make_service_with_notifier(session, client.clone(), platform, notifier.clone());

            service.start_link_recovery_paced(
                IP.parse().unwrap(),
                DeviceId("phone-1".into()),
                INTERVAL,
                BUDGET,
            );
            drain(&service).await;

            assert_eq!(probe_count(&client.take_calls()), 4);
            assert!(matches!(
                notifier.take_events().as_slice(),
                [FrontendEvent::LinkRecovered {
                    device_registered: Some(true)
                }]
            ));
        }

        #[tokio::test(start_paused = true)]
        async fn a_recovery_probe_should_carry_our_device_id() {
            let session = Arc::new(MockSessionManager::new());
            let client = Arc::new(MockStreamerControlClient::new());
            let platform = Arc::new(MockPlatformService::new());
            let service = make_service(session, client.clone(), platform);

            service.start_link_recovery_paced(
                IP.parse().unwrap(),
                DeviceId("phone-1".into()),
                INTERVAL,
                BUDGET,
            );
            drain(&service).await;

            let calls = client.take_calls();
            assert!(matches!(
                calls.as_slice(),
                [ControlClientCall::Probe { device_id: Some(id) }] if id.0 == "phone-1"
            ));
        }

        #[tokio::test(start_paused = true)]
        async fn link_recovery_should_give_up_once_its_budget_is_spent() {
            let session = Arc::new(MockSessionManager::new());
            let client = Arc::new(MockStreamerControlClient::new().with_unreachable_probe());
            let platform = Arc::new(MockPlatformService::new());
            let notifier = Arc::new(MockFrontendNotifier::new());
            let service =
                make_service_with_notifier(session, client.clone(), platform, notifier.clone());

            service.start_link_recovery_paced(
                IP.parse().unwrap(),
                DeviceId("phone-1".into()),
                INTERVAL,
                BUDGET,
            );
            drain(&service).await;

            assert_eq!(probe_count(&client.take_calls()), 30);
            assert!(matches!(
                notifier.take_events().as_slice(),
                [FrontendEvent::LinkRecoveryGaveUp]
            ));
        }

        #[tokio::test(start_paused = true)]
        async fn a_forced_teardown_should_cancel_link_recovery() {
            let session = Arc::new(MockSessionManager::new());
            let client = Arc::new(MockStreamerControlClient::new().with_unreachable_probe());
            let platform = Arc::new(MockPlatformService::new());
            let notifier = Arc::new(MockFrontendNotifier::new());
            let service =
                make_service_with_notifier(session, client.clone(), platform, notifier.clone());

            service.start_link_recovery_paced(
                IP.parse().unwrap(),
                DeviceId("phone-1".into()),
                INTERVAL,
                BUDGET,
            );

            tokio::time::sleep(INTERVAL * 3).await;
            let probes_before = probe_count(&client.take_calls());
            assert!(probes_before > 0);

            service.kill_playback().await.unwrap();

            tokio::time::sleep(BUDGET * 2).await;
            assert_eq!(probe_count(&client.take_calls()), 0);
            assert!(
                !notifier
                    .take_events()
                    .iter()
                    .any(|e| matches!(e, FrontendEvent::LinkRecoveryGaveUp)),
            );
            assert!(service.recovery_task.lock().unwrap().is_none());
        }

        #[tokio::test(start_paused = true)]
        async fn a_second_link_loss_should_not_stack_a_second_prober() {
            let session = Arc::new(MockSessionManager::new());
            let client = Arc::new(MockStreamerControlClient::new().with_unreachable_probe());
            let platform = Arc::new(MockPlatformService::new());
            let service = make_service(session, client.clone(), platform);

            service.start_link_recovery_paced(
                IP.parse().unwrap(),
                DeviceId("phone-1".into()),
                INTERVAL,
                BUDGET,
            );
            service.start_link_recovery_paced(
                IP.parse().unwrap(),
                DeviceId("phone-1".into()),
                INTERVAL,
                BUDGET,
            );
            drain(&service).await;

            assert_eq!(probe_count(&client.take_calls()), 30);
        }
    }

    mod pc_volume_matching {
        use super::*;
        use crate::services::audio::volume::{MAX_PC_MATCH_MULTIPLIER, REFERENCE_PC_LEVEL};

        fn expected(user_gain: f32, pc_level: f32) -> f32 {
            user_gain * (pc_level / REFERENCE_PC_LEVEL).min(MAX_PC_MATCH_MULTIPLIER)
        }

        fn volumes(calls: &[SessionCall]) -> Vec<f32> {
            calls
                .iter()
                .filter_map(|c| match c {
                    SessionCall::SetVolume { linear } => Some(*linear),
                    _ => None,
                })
                .collect()
        }

        fn service() -> (Arc<MockSessionManager>, AudioService) {
            let session = Arc::new(MockSessionManager::new());
            let client = Arc::new(MockStreamerControlClient::new());
            let platform = Arc::new(MockPlatformService::new());
            let service = make_service(session.clone(), client, platform);
            (session, service)
        }

        #[tokio::test]
        async fn the_user_gain_reaches_the_session_untouched_while_matching_is_off() {
            let (session, service) = service();

            service.set_volume(0.5).await.unwrap();

            assert_eq!(volumes(&session.take_calls()), vec![0.5]);
        }

        #[tokio::test]
        async fn a_pc_level_arriving_while_matching_is_off_is_remembered_but_not_applied() {
            let (session, service) = service();

            service.set_volume(1.0).await.unwrap();
            session.take_calls();
            apply_pc_state(&service, 0.25, false).await;

            assert!(volumes(&session.take_calls()).is_empty());
            assert_eq!(service.volume_mix().pc_level, Some(0.25));
        }

        #[tokio::test]
        async fn turning_matching_on_applies_the_remembered_pc_level_immediately() {
            let (session, service) = service();

            service.set_volume(1.0).await.unwrap();
            apply_pc_state(&service, 0.25, false).await;
            session.take_calls();
            service.set_match_pc_volume(true).await.unwrap();

            assert_eq!(volumes(&session.take_calls()), vec![expected(1.0, 0.25)]);
        }

        #[tokio::test]
        async fn a_pc_level_arriving_while_matching_is_on_scales_the_user_gain() {
            let (session, service) = service();

            service.set_volume(0.8).await.unwrap();
            service.set_match_pc_volume(true).await.unwrap();
            session.take_calls();
            apply_pc_state(&service, 0.5, false).await;

            assert_eq!(volumes(&session.take_calls()), vec![expected(0.8, 0.5)]);
        }

        #[tokio::test]
        async fn turning_matching_off_restores_the_unscaled_user_gain() {
            let (session, service) = service();
            service.set_volume(0.8).await.unwrap();
            apply_pc_state(&service, 0.5, false).await;
            service.set_match_pc_volume(true).await.unwrap();
            session.take_calls();
            service.set_match_pc_volume(false).await.unwrap();
            assert_eq!(volumes(&session.take_calls()), vec![0.8]);
        }

        #[tokio::test]
        async fn pc_mute_does_not_silence_the_phone_but_keeps_the_reported_level() {
            let (session, service) = service();
            service.set_volume(0.8).await.unwrap();
            apply_pc_state(&service, 0.5, false).await;
            service.set_match_pc_volume(true).await.unwrap();
            session.take_calls();
            // 1.2.0 removed mute-following: muting the PC must not silence the
            // phone, because the two volumes are meant to *stack*.
            apply_pc_state(&service, 0.5, true).await;
            assert!(
                volumes(&session.take_calls())
                    .iter()
                    .all(|v| (*v - expected(0.8, 0.5)).abs() < 0.0001),
                "a PC mute must keep the stacked (non-zero) phone volume"
            );
            assert_eq!(service.volume_mix().pc_level, Some(0.5));
            assert!(service.volume_mix().pc_muted);
            session.take_calls();
            apply_pc_state(&service, 0.5, false).await;
            assert_eq!(volumes(&session.take_calls()), vec![expected(0.8, 0.5)]);
            assert_eq!(service.volume_mix().pc_level, Some(0.5));
            assert!(!service.volume_mix().pc_muted);
        }

        async fn connect(service: &AudioService) {
            service
                .connect_to_streamer(ConnectParams {
                    ip: "192.168.1.5".to_string(),
                    device_id: DeviceId("phone-1".into()),
                    device_name: "My Phone".into(),
                    streamer_device_id: None,
                    streamer_device_name: None,
                    exclusive_mode: false,
                    jitter_config: JitterConfig::default(),
                    bitrate: None,
                    phone_network_link: None,
                })
                .await
                .unwrap();
        }

        #[tokio::test]
        async fn persisted_gain_and_pc_matching_are_used_for_initial_stream_volume() {
            let session = Arc::new(MockSessionManager::new());
            let client = Arc::new(MockStreamerControlClient::new().with_pc_output_volume(0.5));
            let platform = Arc::new(MockPlatformService::new());
            let service = make_service_with_notifier(
                session.clone(),
                client,
                platform,
                Arc::new(MockFrontendNotifier::new()),
            );

            service.apply_playback_settings(0.8, true).await.unwrap();
            session.take_calls();
            connect(&service).await;

            assert!(session.take_calls().iter().any(|call| matches!(
                call,
                SessionCall::StartSession { initial_volume, .. } if (*initial_volume - expected(0.8, 0.5)).abs() < 0.0001
            )));
        }

        #[tokio::test]
        async fn a_handshake_without_pc_volume_cannot_reuse_the_previous_streamers_mute() {
            let session = Arc::new(MockSessionManager::new());
            let client = Arc::new(MockStreamerControlClient::new());
            let platform = Arc::new(MockPlatformService::new());
            let service = make_service_with_notifier(
                session.clone(),
                client,
                platform,
                Arc::new(MockFrontendNotifier::new()),
            );

            service.apply_playback_settings(0.8, true).await.unwrap();
            apply_pc_state(&service, 0.2, true).await;
            session.take_calls();

            connect(&service).await;

            let calls = session.take_calls();
            assert!(calls.iter().any(|call| matches!(
                call,
                SessionCall::StartSession { initial_volume, .. } if (*initial_volume - 0.8).abs() < 0.0001
            )));
            let mix = service.volume_mix();
            assert_eq!(mix.pc_level, None);
            assert!(!mix.pc_muted);
        }

        #[tokio::test]
        async fn the_handshake_seeds_pc_volume_before_the_output_stream_starts() {
            let session = Arc::new(MockSessionManager::new());
            let client = Arc::new(
                MockStreamerControlClient::new()
                    .with_pc_output_volume(0.35)
                    .with_pc_output_muted(true),
            );
            let platform = Arc::new(MockPlatformService::new());
            let notifier = Arc::new(MockFrontendNotifier::new());
            let service =
                make_service_with_notifier(session.clone(), client, platform, notifier.clone());
            service.set_match_pc_volume(true).await.unwrap();
            session.take_calls();

            connect(&service).await;

            let session_calls = session.take_calls();
            assert!(session_calls.iter().any(|call| matches!(
                call,
                SessionCall::StartSession {
                    initial_volume,
                    ..
                } if (*initial_volume - expected(1.0, 0.35)).abs() < 0.0001
            )));
            assert!(
                !session_calls
                    .iter()
                    .any(|call| matches!(call, SessionCall::SetVolume { .. }))
            );
            assert_eq!(service.volume_mix().pc_level, Some(0.35));
            assert!(service.volume_mix().pc_muted);
            assert!(
                notifier
                    .take_events()
                    .iter()
                    .any(|e| matches!(e, FrontendEvent::PcVolumeChanged { level, muted } if *level == 0.35 && *muted))
            );
        }

        #[tokio::test]
        async fn an_old_handshake_without_a_mute_field_defaults_to_unmuted() {
            let session = Arc::new(MockSessionManager::new());
            let client = Arc::new(MockStreamerControlClient::new().with_pc_output_volume(0.35));
            let platform = Arc::new(MockPlatformService::new());
            let notifier = Arc::new(MockFrontendNotifier::new());
            let service = make_service_with_notifier(session, client, platform, notifier.clone());

            connect(&service).await;

            assert_eq!(service.volume_mix().pc_level, Some(0.35));
            assert!(!service.volume_mix().pc_muted);
            assert!(notifier.take_events().iter().any(|event| matches!(
                event,
                FrontendEvent::PcVolumeChanged { level, muted }
                    if *level == 0.35 && !*muted
            )));
        }

        #[tokio::test]
        async fn a_streamer_that_reports_no_pc_level_leaves_the_mix_unseeded() {
            let session = Arc::new(MockSessionManager::new());
            let client = Arc::new(MockStreamerControlClient::new());
            let platform = Arc::new(MockPlatformService::new());
            let notifier = Arc::new(MockFrontendNotifier::new());
            let service = make_service_with_notifier(session, client, platform, notifier.clone());

            connect(&service).await;

            assert_eq!(service.volume_mix().pc_level, None);
            assert!(
                !notifier
                    .take_events()
                    .iter()
                    .any(|e| matches!(e, FrontendEvent::PcVolumeChanged { .. }))
            );
        }

        #[tokio::test]
        async fn reconnect_settings_restore_gain_and_matching_as_one_update() {
            let (session, service) = service();
            apply_pc_state(&service, 0.5, false).await;
            session.take_calls();

            service.apply_playback_settings(0.8, true).await.unwrap();

            assert_eq!(volumes(&session.take_calls()), vec![expected(0.8, 0.5)]);
            let mix = service.volume_mix();
            assert_eq!(mix.user_gain, 0.8);
            assert!(mix.match_pc);
        }

        #[tokio::test]
        async fn reconnect_settings_restore_zero_gain_and_disable_stale_matching() {
            let (session, service) = service();
            apply_pc_state(&service, 0.5, false).await;
            service.set_match_pc_volume(true).await.unwrap();
            session.take_calls();

            service.apply_playback_settings(1.0, false).await.unwrap();

            assert_eq!(volumes(&session.take_calls()), vec![1.0]);
            let mix = service.volume_mix();
            assert_eq!(mix.user_gain, 1.0);
            assert!(!mix.match_pc);
        }

        #[tokio::test]
        async fn moving_the_gain_slider_while_matching_keeps_the_pc_scaling() {
            let (session, service) = service();

            apply_pc_state(&service, 0.5, false).await;
            service.set_match_pc_volume(true).await.unwrap();
            session.take_calls();
            service.set_volume(0.6).await.unwrap();

            assert_eq!(volumes(&session.take_calls()), vec![expected(0.6, 0.5)]);
        }
    }
}
