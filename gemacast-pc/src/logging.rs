//! Tracing/logging initialization for the PC streamer.
//!
//! Release builds keep `info` level tracing (see the `tracing` features in
//! `Cargo.toml`) and append it to `%APPDATA%\gemacast\audiogo.log`, because a
//! GUI tray binary launched from Explorer has no console and the audio pipeline
//! diagnostics (`[AudioSend] Window` once per second) are the only way to tell a
//! sender-side drop from air loss on the phone. The crash log stays separate.
//!
//! On Windows we also attach to the parent console when one exists so
//! `cargo run` keeps printing to the terminal.

use std::io::Write;
use std::sync::{Arc, Mutex};

/// Append-only sink shared by every tracing event.
#[derive(Clone)]
struct FileSink {
    file: Arc<Mutex<std::fs::File>>,
}

struct FileGuard {
    file: Arc<Mutex<std::fs::File>>,
}

impl Write for FileGuard {
    fn write(&mut self, buf: &[u8]) -> std::io::Result<usize> {
        match self.file.lock() {
            Ok(mut file) => file.write(buf),
            Err(poisoned) => poisoned.into_inner().write(buf),
        }
    }

    fn flush(&mut self) -> std::io::Result<()> {
        match self.file.lock() {
            Ok(mut file) => file.flush(),
            Err(poisoned) => poisoned.into_inner().flush(),
        }
    }
}

impl<'a> tracing_subscriber::fmt::MakeWriter<'a> for FileSink {
    type Writer = FileGuard;

    fn make_writer(&'a self) -> Self::Writer {
        FileGuard {
            file: Arc::clone(&self.file),
        }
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
    Some(FileSink {
        file: Arc::new(Mutex::new(file)),
    })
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
                .try_init();
        }
    }
}
