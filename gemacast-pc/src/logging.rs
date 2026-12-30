//! Tracing/logging initialization for the PC streamer.
//!
//! Release builds keep `info` level tracing (see the `tracing` features in
//! `Cargo.toml`) and append it to `%APPDATA%\gemacast\audiogo.log`, because a
//! GUI tray binary launched from Explorer has no console and the audio pipeline
//! diagnostics (`[AudioSend] Window` once per second) are the only way to tell a
//! sender-side drop from air loss on the phone. The crash log stays separate.
//!
//! The file sink is deliberately asynchronous: tracing calls originate on the
//! same Tokio runtime that wakes the UDP sender and capture tasks, so a slow or
//! locked disk must never block those audio tasks. Writes go into a bounded
//! queue and the dedicated writer thread drains it; when the queue is full,
//! diagnostic lines are dropped instead of delaying playback.
//!
//! On Windows we also attach to the parent console when one exists so
//! `cargo run` keeps printing to the terminal.

use std::io::{self, Write};
use std::sync::mpsc::{SyncSender, TrySendError, sync_channel};

const LOG_CHANNEL_CAPACITY: usize = 1024;

/// Append-only sink shared by every tracing event.
#[derive(Clone)]
struct FileSink {
    tx: SyncSender<Vec<u8>>,
}

struct FileGuard<'a> {
    tx: &'a SyncSender<Vec<u8>>,
}

impl Write for FileGuard<'_> {
    fn write(&mut self, buf: &[u8]) -> io::Result<usize> {
        if let Err(TrySendError::Full(_)) = self.tx.try_send(buf.to_vec()) {
            // A stalled disk must not back-pressure audio tasks. Losing a
            // diagnostic line is acceptable; dropping audio samples is not.
        }
        Ok(buf.len())
    }

    fn flush(&mut self) -> io::Result<()> {
        Ok(())
    }
}

impl<'a> tracing_subscriber::fmt::MakeWriter<'a> for FileSink {
    type Writer = FileGuard<'a>;

    fn make_writer(&'a self) -> Self::Writer {
        FileGuard { tx: &self.tx }
    }
}

/// Opens the log file, trimming it first when it grew past `max_bytes`.
fn open_sink(max_bytes: u64) -> Option<FileSink> {
    let path = crate::config::config_path().with_file_name("audiogo.log");
    if let Some(parent) = path.parent() {
        let _ = std::fs::create_dir_all(parent);
    }
    if std::fs::metadata(&path).map(|m| m.len()).unwrap_or(0) > max_bytes {
        let _ = std::fs::remove_file(&path);
    }
    let file = std::fs::OpenOptions::new()
        .create(true)
        .append(true)
        .open(&path)
        .ok()?;
    spawn_file_writer(file)
}

fn spawn_file_writer(mut file: std::fs::File) -> Option<FileSink> {
    let (tx, rx) = sync_channel::<Vec<u8>>(LOG_CHANNEL_CAPACITY);
    std::thread::Builder::new()
        .name("audiogo-log-writer".into())
        .spawn(move || {
            while let Ok(chunk) = rx.recv() {
                if file.write_all(&chunk).is_err() {
                    break;
                }
            }
            let _ = file.flush();
        })
        .ok()?;
    Some(FileSink { tx })
}

#[cfg(target_os = "windows")]
fn attach_parent_console() {
    use windows_sys::Win32::System::Console::{ATTACH_PARENT_PROCESS, AttachConsole};
    // SAFETY: AttachConsole is a simple FFI call with no memory contract; it
    // returns 0 on failure (no parent console), which we ignore.
    unsafe {
        let _ = AttachConsole(ATTACH_PARENT_PROCESS);
    }
}

/// Initialize global tracing.
///
/// Idempotent-safe via `try_init` (never panics if a subscriber is already set,
/// e.g. in tests). Call once, as early as possible.
pub fn init() {
    attach_parent_console();

    // RUST_LOG if present, else default to `info`. `gemacast_core` and this crate
    // both emit under their own targets, so `RUST_LOG=gemacast_core=debug` works.
    use tracing_subscriber::EnvFilter;
    let filter = EnvFilter::try_from_default_env().unwrap_or_else(|_| EnvFilter::new("info"));

    const MAX_LOG_BYTES: u64 = 5 * 1024 * 1024;
    match open_sink(MAX_LOG_BYTES) {
        Some(sink) => {
            let _ = tracing_subscriber::fmt()
                .with_env_filter(filter)
                .with_target(true)
                .with_ansi(false)
                .with_writer(sink)
                .try_init();
        }
        None => {
            let _ = tracing_subscriber::fmt()
                .with_env_filter(filter)
                .with_target(true)
                .with_ansi(false)
                .try_init();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn full_log_queue_drops_without_blocking_the_caller() {
        let (tx, _rx) = sync_channel::<Vec<u8>>(1);
        tx.try_send(b"already buffered".to_vec()).unwrap();
        let mut guard = FileGuard { tx: &tx };
        let started = std::time::Instant::now();
        assert_eq!(guard.write(b"dropped line").unwrap(), 12);
        assert!(started.elapsed() < std::time::Duration::from_millis(100));
    }
}
