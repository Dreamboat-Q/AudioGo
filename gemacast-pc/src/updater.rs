//! Windows auto-update platform helpers and installer execution.
//!
//! Update discovery and downloading are handled by `gemacast_core::updater`.

use std::path::Path;

/// Returns the updater manifest key for supported Windows builds.
pub fn platform_key() -> Option<&'static str> {
    #[cfg(target_arch = "x86_64")]
    return Some("windows-x86_64");

    #[cfg(target_arch = "aarch64")]
    return Some("windows-aarch64");

    #[cfg(not(any(target_arch = "x86_64", target_arch = "aarch64")))]
    None
}

/// Launch the downloaded Windows MSI installer.
///
/// Returns `Ok(false)` when the installer was launched asynchronously and
/// the caller should exit after a short delay.
pub fn install_update(installer_path: &Path) -> Result<bool, String> {
    open::that(installer_path).map_err(|error| format!("Failed to open installer: {error}"))?;
    Ok(false)
}

/// Delete the downloaded installer file (used when the user cancels).
pub fn cleanup_update(installer_path: &Path) {
    match std::fs::remove_file(installer_path) {
        Ok(_) => {}
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => {}
        Err(error) => {
            tracing::warn!(
                "Failed to clean up downloaded installer at {}: {}",
                installer_path.display(),
                error
            );
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn platform_key_is_a_supported_windows_target() {
        assert!(matches!(
            platform_key(),
            Some("windows-x86_64" | "windows-aarch64")
        ));
    }
}
