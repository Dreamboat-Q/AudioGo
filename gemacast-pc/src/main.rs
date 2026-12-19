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

/// Ask Windows for a 1 ms scheduler tick for the lifetime of this process.
///
/// The UDP sender paces one 10 ms audio frame per timer tick
/// (`tokio::time::sleep_until`). With the default 15.6 ms Windows timer
/// resolution every wake lands 5–15 ms late, so the sender can only drain
/// ~80 frames/s while the capture produces 100, the backlog exceeds the 40 ms
/// send budget, and 15–20 % of captured frames are discarded as expired.
/// The phone then receives a stream with permanent holes: it starves on a
/// third of its 10 ms callbacks and conceals them by repeating the previous
/// pitch period, which is heard as doubled syllables ("叠字"). Measured on the
/// reporting machine: 10 × Sleep(5 ms) took 146 ms before this call and 51 ms
/// after it.
#[cfg(target_os = "windows")]
fn raise_timer_resolution() {
    #[link(name = "winmm")]
    unsafe extern "system" {
        fn timeBeginPeriod(u_period: u32) -> u32;
    }
    // SAFETY: timeBeginPeriod only adjusts the process's timer resolution; the
    // matching timeEndPeriod is intentionally omitted because the sender needs
    // the finer tick for as long as the process lives.
    unsafe {
        timeBeginPeriod(1);
    }
}

fn main() {
    #[cfg(target_os = "windows")]
    raise_timer_resolution();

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
