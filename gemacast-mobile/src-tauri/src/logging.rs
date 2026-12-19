//! On-device rolling log file for the Android build.
//!
//! logcat alone is not enough to review a listening session after the fact:
//! its ring buffer is shared with the system (MIUI's audit spam rotates it in
//! minutes) and it cannot be read on the phone. This sink mirrors the Rust
//! `tracing` stream into an app-specific external file that survives until the
//! next `adb pull`:
//!
//!   /storage/emulated/0/Android/data/com.apir.gemacast/files/logs/audiogo.log
//!
//! That directory is owned by the app (no runtime permission needed) and is
//! readable through `adb shell` / `adb pull`.
//!
//! The directory is created on the Kotlin side (`MainActivity.onCreate` calls
//! `getExternalFilesDir(null)`): an app cannot `mkdir` its own top-level
//! `Android/data/<pkg>` directory itself — only the framework call can. So the
//! sink opens **lazily** on the first write that happens after that call; until
//! then (or if the directory is still missing) lines simply go to stdout only.
//!
//! Retention: `audiogo.log` is the active file. When it passes
//! [`MAX_FILE_BYTES`] it is renamed to `audiogo.1.log` (replacing the older
//! one) and a fresh active file is opened. Two files, 8 MiB each.

use std::fs::{self, File, OpenOptions};
use std::io::{self, Write};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};

const LOG_DIR: &str = "/storage/emulated/0/Android/data/com.apir.gemacast/files/logs";
const ACTIVE_NAME: &str = "audiogo.log";
const ROTATED_NAME: &str = "audiogo.1.log";
const MAX_FILE_BYTES: u64 = 8 * 1024 * 1024;

struct Sink {
    dir: PathBuf,
    file: File,
    written: u64,
}

impl Sink {
    fn open(dir: &Path) -> io::Result<Self> {
        fs::create_dir_all(dir)?;
        let path = dir.join(ACTIVE_NAME);
        let file = OpenOptions::new()
            .create(true)
            .append(true)
            .open(&path)?;
        let written = file.metadata().map(|m| m.len()).unwrap_or(0);
        Ok(Self {
            dir: dir.to_path_buf(),
            file,
            written,
        })
    }

    fn rotate(&mut self) -> io::Result<()> {
        let active = self.dir.join(ACTIVE_NAME);
        let rotated = self.dir.join(ROTATED_NAME);
        // Remove the old copy first so the rename succeeds on every filesystem.
        let _ = fs::remove_file(&rotated);
        fs::rename(&active, &rotated)?;
        self.file = OpenOptions::new()
            .create(true)
            .append(true)
            .open(&active)?;
        self.written = 0;
        Ok(())
    }

    fn write_all(&mut self, buf: &[u8]) {
        if self.written > 0 && self.written.saturating_add(buf.len() as u64) > MAX_FILE_BYTES {
            // Rotation is best effort: a failed rename must not lose this line.
            let _ = self.rotate();
        }
        if self.file.write_all(buf).is_ok() {
            self.written = self.written.saturating_add(buf.len() as u64);
        }
    }
}

/// `tracing_subscriber` writer that appends every formatted event to the
/// rolling file above. Cheap to clone; all clones share one sink.
#[derive(Clone)]
pub(crate) struct RollingFileWriter {
    sink: Arc<Mutex<Option<Sink>>>,
}

impl RollingFileWriter {
    pub(crate) fn new() -> Self {
        Self {
            sink: Arc::new(Mutex::new(None)),
        }
    }
}

pub(crate) struct RollingFileGuard<'a> {
    sink: &'a Mutex<Option<Sink>>,
}

impl Write for RollingFileGuard<'_> {
    fn write(&mut self, buf: &[u8]) -> io::Result<usize> {
        if let Ok(mut guard) = self.sink.lock() {
            if guard.is_none() {
                // Lazy: the directory is created by Kotlin's
                // `getExternalFilesDir(null)` during activity start; every
                // write before that (or after a transient failure) retries.
                *guard = Sink::open(Path::new(LOG_DIR)).ok();
            }
            if let Some(sink) = guard.as_mut() {
                sink.write_all(buf);
            }
        }
        Ok(buf.len())
    }

    fn flush(&mut self) -> io::Result<()> {
        Ok(())
    }
}

impl<'a> tracing_subscriber::fmt::MakeWriter<'a> for RollingFileWriter {
    type Writer = RollingFileGuard<'a>;

    fn make_writer(&'a self) -> Self::Writer {
        RollingFileGuard { sink: &self.sink }
    }
}