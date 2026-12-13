//! Windows launch-on-startup management.

use std::io;

pub fn set_autostart(enabled: bool) -> io::Result<()> {
    platform::set_autostart(enabled)
}

pub fn is_autostart_enabled() -> bool {
    platform::is_autostart_enabled()
}

#[cfg(target_os = "windows")]
mod platform {
    use std::io;

    const RUN_KEY: &str = r"SOFTWARE\Microsoft\Windows\CurrentVersion\Run";
    const VALUE_NAME: &str = "Audio-Go";
    // Read and clean the previous startup value so existing installs migrate in place.
    const LEGACY_VALUE_NAME: &str = "Gemacast";

    pub fn set_autostart(enabled: bool) -> io::Result<()> {
        use winreg::RegKey;
        use winreg::enums::*;

        let hkcu = RegKey::predef(HKEY_CURRENT_USER);
        let (key, _) = hkcu.create_subkey(RUN_KEY).map_err(io::Error::other)?;

        if enabled {
            let exe = std::env::current_exe()?;
            let value = format!("\"{}\"", exe.display());
            key.set_value(VALUE_NAME, &value)
                .map_err(io::Error::other)?;
            let _ = key.delete_value(LEGACY_VALUE_NAME);
        } else {
            let _ = key.delete_value(VALUE_NAME);
            let _ = key.delete_value(LEGACY_VALUE_NAME);
        }
        Ok(())
    }

    pub fn is_autostart_enabled() -> bool {
        use winreg::RegKey;
        use winreg::enums::*;

        let hkcu = RegKey::predef(HKEY_CURRENT_USER);
        let Ok(key) = hkcu.open_subkey(RUN_KEY) else {
            return false;
        };
        key.get_value::<String, _>(VALUE_NAME).is_ok()
            || key.get_value::<String, _>(LEGACY_VALUE_NAME).is_ok()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn is_autostart_enabled_should_not_panic() {
        let _ = is_autostart_enabled();
    }
}
