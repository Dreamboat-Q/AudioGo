#![windows_subsystem = "windows"]

//! Gemacast PC Streamer — streams desktop audio to mobile devices.
//!
//! This binary runs as a system tray application. The main thread owns the
//! tray event loop ([`app`]), while a background thread runs all async tasks
//! ([`background`]) for device discovery, audio streaming, and control.
//!
//! # Architecture
//!
//! ```text
//! ┌─────────────────────────────┐     AppCommand      ┌───────────────────┐
//! │  Main Thread (tray/UI)      │ ──────────────────►  │  Background Engine │
//! │  app.rs + tray.rs           │ ◄──────────────────  │  background.rs     │
//! └─────────────────────────────┘     TrayEvent       │  └─► tasks/*        │
//!                                                      └───────────────────┘
//! ```

mod adapters;
mod app;
mod autostart;
mod background;
mod config;
mod crash_log;
mod device_auth;
mod dialog;
mod events;
mod logging;
mod pc_identity;
mod state;
pub mod tasks;
pub mod traits;
mod tray;
mod trusted_devices;
mod updater;

#[cfg(test)]
pub mod testing;

fn main() {
    crash_log::install_panic_hook();
    logging::init();

    // Enforce single instance via file lock.
    let lock_dir = std::env::temp_dir().join("gemacast");
    let _ = std::fs::create_dir_all(&lock_dir);
    let lock_path = lock_dir.join("gemacast-pc.lock");
    let lock_file = match std::fs::File::create(&lock_path) {
        Ok(f) => f,
        Err(e) => {
            tracing::error!(
                "Failed to create lock file at {}: {}",
                lock_path.display(),
                e
            );
            app::run();
            return;
        }
    };

    use fs2::FileExt;
    if lock_file.try_lock_exclusive().is_err() {
        // The existing process already owns the tray and background engine.
        // Exit silently; duplicate launch is not a user-facing state change.
        return;
    }

    // Keep _lock_guard alive for the entire process lifetime.
    // The lock is automatically released when the process exits.
    let _lock_guard = lock_file;

    // -- Load user config and sync platform state -------------------------
    let user_config = config::load_config();

    // Sync autostart with config (self-healing: if user manually deleted
    // the registry entry / .desktop file, we re-create it).
    if let Err(e) = autostart::set_autostart(user_config.launch_on_startup) {
        tracing::warn!("Failed to sync autostart state: {}", e);
    }

    // Keep a real Windows render session alive for the PC app lifetime so its
    // per-process Volume Mixer session exists. The callback writes format-correct
    // digital silence only; this path must never introduce audible keepalive audio.
    // Failure is non-fatal and must never block application startup.
    #[cfg(target_os = "windows")]
    let _session_keepalive =
        match gemacast_core::adapters::output_volume::session_keepalive::SessionKeepalive::start() {
            Ok(keepalive) => Some(keepalive),
            Err(error) => {
                tracing::warn!(%error, "Audio-Go render-session keepalive could not start");
                None
            }
        };

    app::run();
}
