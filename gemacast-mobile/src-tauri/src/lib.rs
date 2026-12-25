mod adapters;
#[cfg_attr(not(target_os = "android"), allow(dead_code))]
mod logging;
mod services;
mod state;
pub mod traits;

#[cfg(test)]
mod testing;

pub(crate) const STREAMER_HEARTBEAT_TIMEOUT_SECS: u64 = 30;

pub(crate) const HEARTBEAT_CHECK_INTERVAL_SECS: u64 = 1;

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    // Must run before anything else emits an event. `tracing_subscriber`'s fmt
    // layer writes to stdout, and on Android stdout is forwarded to logcat under
    // the `RustStdoutStderr` tag -- that is the only channel a shipped release
    // APK has. Skipped on desktop, where `tauri_plugin_log` owns the output.
    //
    // `set_global_default` rather than `try_init`: `SubscriberInitExt::try_init`
    // also installs a `tracing_log::LogTracer` as the global `log` logger, which
    // makes `tauri_plugin_log`'s own `set_logger` fail with "attempted to set a
    // logger after the logging system was already initialized" and aborts the
    // whole app at startup. Setting only the tracing subscriber side keeps both
    // sinks alive: `log` stays owned by the Tauri plugin, `tracing` by this one.
    #[cfg(target_os = "android")]
    {
        use tracing_subscriber::layer::SubscriberExt;
        // Second sink: a rolling file under the app's external files dir
        // (`.../Android/data/com.apir.gemacast/files/logs/audiogo.log`), so a
        // session can still be inspected with `adb pull` after logcat has
        // rotated it away. It opens lazily once Kotlin's `getExternalFilesDir`
        // has created the directory; until then this layer is a no-op.
        let subscriber = tracing_subscriber::registry()
            .with(
                tracing_subscriber::fmt::layer()
                    .with_ansi(false)
                    .with_target(true)
                    .with_thread_names(false),
            )
            .with(
                tracing_subscriber::fmt::layer()
                    .with_ansi(false)
                    .with_target(true)
                    .with_thread_names(false)
                    .with_writer(logging::RollingFileWriter::new()),
            )
            .with(tracing_subscriber::filter::LevelFilter::INFO);
        let _ = tracing::subscriber::set_global_default(subscriber);
    }

    tauri::Builder::default()
        .plugin(
            tauri_plugin_log::Builder::new()
                .level(tauri_plugin_log::log::LevelFilter::Info)
                .target(tauri_plugin_log::Target::new(
                    tauri_plugin_log::TargetKind::Stdout,
                ))
                .build(),
        )
        .setup(|app| {
            use std::sync::Arc;
            use std::sync::atomic::AtomicBool;
            use tauri::Manager;

            let handle = app.handle().clone();

            let is_streaming = Arc::new(AtomicBool::new(false));

            let notifier: Arc<dyn traits::FrontendNotifier> =
                Arc::new(adapters::TauriFrontendNotifier::new(handle.clone()));

            let platform: Arc<dyn traits::PlatformService> =
                Arc::new(adapters::NativePlatformService::new(handle.clone()));

            let auth_signer: Arc<dyn gemacast_core::control::DeviceAuthSigner> =
                Arc::new(adapters::PlatformDeviceAuthSigner::new(platform.clone()));

            let client_factory: Arc<dyn traits::StreamerControlClientFactory> =
                Arc::new(adapters::HttpStreamerControlClientFactory::new(auth_signer));

            let (route_restart_tx, route_restart_rx) = tokio::sync::mpsc::unbounded_channel();

            let session_mgr: Arc<dyn traits::SessionManager> =
                Arc::new(adapters::TokioSessionManager::new(
                    notifier.clone(),
                    client_factory.clone(),
                    route_restart_tx.clone(),
                ));

            let network: Arc<dyn traits::NetworkInfoProvider> =
                Arc::new(adapters::NativeNetworkInfoProvider);

            let audio_service = Arc::new(services::audio::AudioService::new(
                session_mgr,
                client_factory,
                notifier.clone(),
                platform.clone(),
                is_streaming.clone(),
            ));

            let route_restart_service = audio_service.clone();
            tauri::async_runtime::spawn(async move {
                route_restart_service
                    .run_output_route_restart_loop(route_restart_rx)
                    .await;
            });
            let source_idle_service = audio_service.clone();
            tauri::async_runtime::spawn(async move {
                source_idle_service.run_source_idle_sync_loop().await;
            });

            app.manage(state::AppState {
                audio: audio_service.clone(),
                notifier: notifier.clone(),
                network,
                platform,
                discovery_task: tokio::sync::Mutex::new(None),
                is_streaming,
            });

            let cache_dir = handle.path().app_cache_dir().ok();
            let ipc_audio = audio_service.clone();
            let ipc_handle = handle.clone();
            tauri::async_runtime::spawn(
                services::ipc::ServiceCommandListener::new(
                    notifier,
                    cache_dir,
                    route_restart_tx,
                    ipc_handle,
                    ipc_audio,
                )
                .run(),
            );

            Ok(())
        })
        .plugin(tauri_plugin_opener::init())
        .plugin(tauri_plugin_device_info::init())
        .invoke_handler(tauri::generate_handler![
            services::updater::commands::check_for_update,
            services::updater::commands::download_update,
            services::updater::commands::install_apk,
            services::updater::commands::cleanup_stale_updates,
            services::discovery::commands::get_local_ip,
            services::discovery::commands::get_network_identifier,
            services::discovery::commands::get_connection_status,
            services::discovery::commands::start_listening_for_streamers,
            services::discovery::commands::stop_listening_for_streamers,
            services::discovery::commands::get_network_state,
            services::discovery::commands::forget_pc_identity,
            services::discovery::commands::get_paired_pc_ids,
            services::audio::commands::connect_to_streamer,
            services::audio::commands::disconnect_from_streamer,
            services::audio::commands::start_audio_playback,
            services::audio::commands::stop_audio_playback,
            services::audio::commands::sync_native_playback_paused,
            services::audio::commands::notify_streaming_stopped,
            services::audio::commands::kill_playback,
            services::audio::commands::update_jitter_config,
            services::audio::commands::get_audio_sources,
            services::audio::commands::change_audio_source,
            services::audio::commands::change_audio_bitrate,
            services::audio::commands::get_process_list,
            services::audio::commands::establish_websocket,
            services::audio::commands::probe_streamer,
            services::audio::commands::start_link_recovery,
            services::audio::commands::stop_link_recovery,
            services::audio::commands::set_audio_gain,
            services::audio::commands::set_match_pc_volume,
            services::audio::commands::apply_playback_settings,
            services::audio::commands::get_network_link_pair,
            services::audio::commands::refresh_network_link_pair,
            services::audio::commands::restart_session,
            services::audio::commands::check_exclusive_support,
            services::audio::commands::get_active_session,
            services::audio::commands::request_microphone_permission,
            services::audio::commands::get_microphone_capture_state,
            services::audio::commands::start_microphone_capture,
            services::audio::commands::stop_microphone_capture,
            services::audio::commands::configure_auto_microphone,
        ])
        .build(tauri::generate_context!())
        .expect("error while building tauri application")
        .run(|app_handle, event| {
            if let tauri::RunEvent::ExitRequested { api, .. } = event {
                #[cfg(target_os = "android")]
                {
                    let playback_active =
                        services::discovery::native::call_native_is_playback_service_running(
                            app_handle,
                        )
                        .unwrap_or_else(|error| {
                            tracing::warn!(
                                "could not query native playback service during Activity exit: {error}"
                            );
                            use tauri::Manager;
                            app_handle
                                .try_state::<state::AppState>()
                                .is_some_and(|state| {
                                    state.is_streaming.load(std::sync::atomic::Ordering::Acquire)
                                })
                        });
                    if playback_active {
                        // Android may raise ExitRequested when the user dismisses the Activity
                        // task. Keep the Rust process alive while its native foreground service
                        // owns an active (or paused-but-connected) playback session.
                        api.prevent_exit();
                        tracing::info!(
                            "Activity exit requested while playback service is active; preserving background playback"
                        );
                        return;
                    }
                }

                static TEARDOWN_STARTED: std::sync::atomic::AtomicBool =
                    std::sync::atomic::AtomicBool::new(false);
                if TEARDOWN_STARTED.swap(true, std::sync::atomic::Ordering::SeqCst) {
                    return;
                }

                api.prevent_exit();
                let handle = app_handle.clone();
                tauri::async_runtime::spawn(async move {
                    use tauri::Manager;
                    if let Some(state) = handle.try_state::<state::AppState>() {
                        state.audio.shutdown().await;
                    }
                    if let Err(error) = services::platform::PlatformFacade::new(handle.clone())
                        .finish_and_remove_task()
                    {
                        tracing::warn!("could not remove the app task on exit: {error}");
                    }
                    handle.exit(0);
                });
            }
        });
}
