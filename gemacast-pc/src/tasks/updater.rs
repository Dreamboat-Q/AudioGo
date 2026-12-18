//! Leftover-update cleanup.
//!
//! AudioGo no longer checks for, downloads, or installs updates — the user
//! asked for that to be removed, and a background poll that fires every four
//! hours keeps the app awake for a feature nobody can use. What remains here is
//! only the one-shot housekeeping that deletes an installer left behind by an
//! older build, so an upgraded install does not keep a stale tens-of-megabytes
//! file in `%TEMP%` forever.

use gemacast_core::updater::UpdateCache;

/// Directory older builds downloaded installers into.
fn update_dir() -> std::path::PathBuf {
    std::env::temp_dir().join("gemacast-update")
}

/// Remove update artifacts left by a previous version.
///
/// Called once on startup. Deliberately never fails the caller: a leftover file
/// that cannot be deleted is a curiosity, not a reason to hold up streaming.
pub fn cleanup_stale_update_files() {
    let dir = update_dir();
    if !dir.exists() {
        return;
    }
    if let Err(error) = UpdateCache::at(&dir).remove_stale_files() {
        tracing::warn!("Update cache cleanup failed: {error}");
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cleanup_is_a_no_op_when_no_update_directory_exists() {
        // Must not panic or create anything, and must be safe to call twice.
        cleanup_stale_update_files();
        cleanup_stale_update_files();
    }
}
