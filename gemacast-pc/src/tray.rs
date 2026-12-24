//! System tray icon and menu management.
//!
//! [`TrayManager`] owns the system tray icon and dynamically updates its
//! context menu as devices connect and disconnect.

use std::collections::HashMap;

use gemacast_core::domain::types::{DeviceId, TransportType};
use tray_icon::{
    Icon, TrayIcon, TrayIconBuilder,
    menu::{CheckMenuItem, Menu, MenuItem, PredefinedMenuItem, Submenu},
};

/// Side length of the raw RGBA tray icon shipped in `gemacast-pc/assets`.
const TRAY_ICON_SIZE: u32 = 128;

/// Raw RGBA pixels, 128x128, already flattened.
///
/// Deliberately *not* a PNG: v1.2.0 shipped an icon whose IDAT stream inflated
/// to 221 371 bytes instead of the required 262 400, so the `png` decoder hit a
/// garbage filter byte ("Unknown filter method 188") and the whole program
/// exited before the tray ever appeared. A raw buffer cannot fail that way - the
/// only thing left to validate is its length.
const TRAY_ICON_RGBA: &[u8] = include_bytes!("../assets/tray-128.rgba");

const TRAY_ICON_BYTES: usize = (TRAY_ICON_SIZE * TRAY_ICON_SIZE * 4) as usize;

/// Load the tray icon from the embedded raw RGBA buffer.
fn load_icon() -> Result<Icon, Box<dyn std::error::Error>> {
    match load_icon_from_raw() {
        Ok(icon) => Ok(icon),
        Err(e) => {
            // A missing/broken tray icon must never take the whole app down: the
            // engine is already broadcasting by this point. Fall back to a plain
            // square so the user still gets a clickable tray.
            tracing::warn!("raw tray icon unusable ({e}); falling back to solid icon");
            fallback_icon()
        }
    }
}

fn load_icon_from_raw() -> Result<Icon, Box<dyn std::error::Error>> {
    if TRAY_ICON_RGBA.len() != TRAY_ICON_BYTES {
        return Err(format!(
            "tray icon is {} bytes, expected {TRAY_ICON_BYTES} ({}x{} RGBA)",
            TRAY_ICON_RGBA.len(),
            TRAY_ICON_SIZE,
            TRAY_ICON_SIZE
        )
        .into());
    }
    Ok(Icon::from_rgba(
        TRAY_ICON_RGBA.to_vec(),
        TRAY_ICON_SIZE,
        TRAY_ICON_SIZE,
    )?)
}

fn fallback_icon() -> Result<Icon, Box<dyn std::error::Error>> {
    const SIZE: u32 = 16;
    let mut rgba = vec![0u8; (SIZE * SIZE * 4) as usize];
    for px in rgba.chunks_exact_mut(4) {
        px[0] = 0xF2;
        px[1] = 0xF2;
        px[2] = 0xF2;
        px[3] = 0xFF;
    }
    Ok(Icon::from_rgba(rgba, SIZE, SIZE)?)
}

/// Manages the system tray icon and its context menu.
///
/// The menu layout is:
/// ```text
/// ┌──────────────────────┐
/// │ Install Update (v…)  │  ← update_menu_item (only when ready)
/// │ ──────────────────── │
/// │ Stop Stream          │  ← broadcast_toggle_item
/// │ ──────────────────── │
/// │ Connected Phones ►   │  ← connected_devices_submenu
/// │   Phone 1 (IP) [WIFI]│    ← device_menu_items entries
/// │   Phone 2 (IP) [Wi-Fi] │
/// │ ──────────────────── │
/// │ Check for Updates    │  ← check_update_menu_item
/// │ quit                 │  ← quit_menu_item
/// └──────────────────────┘
/// ```
pub struct TrayManager {
    _tray_icon: TrayIcon,
    tray_menu: Menu,
    pub device_menu_items: HashMap<DeviceId, CheckMenuItem>,
    pub connected_devices_submenu: Submenu,
    pub no_devices_placeholder: MenuItem,
    pub broadcast_toggle_item: MenuItem,
    pub quit_menu_item: MenuItem,
    /// Disabled header row: app name, version, and how to reach the controls.
    /// Kept as a field so the handle outlives `new()`.
    _about_item: MenuItem,
    /// Legacy "检查更新" handle. No longer appended to the menu (the updater is
    /// gone), but still constructed because `app.rs` matches on its id.
    pub check_update_menu_item: MenuItem,
    /// Toggle for launching the app automatically on system startup.
    pub launch_on_startup_item: CheckMenuItem,
    /// The "Install Update" menu item, shown only when a download is ready.
    pub update_menu_item: Option<MenuItem>,
    /// Separator placed after the update item (removed together with it).
    update_separator: Option<PredefinedMenuItem>,
    /// "Update check failed — click to retry" item (shown on failure).
    pub update_failed_menu_item: Option<MenuItem>,
    /// Separator placed after the failed item.
    update_failed_separator: Option<PredefinedMenuItem>,
    /// "正在检查更新…" item (shown while a manual check is running).
    update_checking_menu_item: Option<MenuItem>,
    /// Separator after the checking item.
    update_checking_separator: Option<PredefinedMenuItem>,
    /// "✓ 已是最新版本" item (shown temporarily after a manual check).
    update_up_to_date_menu_item: Option<MenuItem>,
    /// Separator after the up-to-date item.
    update_up_to_date_separator: Option<PredefinedMenuItem>,
}

impl TrayManager {
    /// Create the tray icon and initial menu.
    pub fn new() -> Result<Self, tray_icon::Error> {
        let tray_menu = Menu::new();
        // The PC side is tray-only on purpose: there is no WebView, no UI process
        // and no compositor wakeup, which is the cheapest latency and memory
        // profile available. That only works if the tray explains itself, so the
        // first row names the app and states where the controls live.
        let about_item = MenuItem::new(
            format!(
                "AudioGo {} · 后台运行（右键此图标）",
                env!("CARGO_PKG_VERSION")
            ),
            false,
            None,
        );
        let broadcast_toggle_item = MenuItem::new("停止音频传输", true, None);
        let connected_devices_submenu = Submenu::new("已连接的手机", true);
        let no_devices_placeholder = MenuItem::new("尚未连接设备", false, None);
        let check_update_menu_item = MenuItem::new("检查更新", true, None);
        let launch_on_startup_item = CheckMenuItem::new(
            "开机启动",
            true,
            crate::autostart::is_autostart_enabled(),
            None,
        );
        let quit_menu_item = MenuItem::new("退出", true, None);

        let _ = connected_devices_submenu.append(&no_devices_placeholder);

        let _ = tray_menu.append(&about_item);
        let _ = tray_menu.append(&PredefinedMenuItem::separator());
        let _ = tray_menu.append(&broadcast_toggle_item);
        let _ = tray_menu.append(&PredefinedMenuItem::separator());
        let _ = tray_menu.append(&connected_devices_submenu);
        let _ = tray_menu.append(&PredefinedMenuItem::separator());
        // No "检查更新" entry: the app no longer ships an updater, and leaving a
        // dead menu item that silently does nothing is worse than no item. The
        // handle is still created because `TrayManager` owns the field, but it is
        // never appended, so it never renders and never receives a click.
        let _ = tray_menu.append(&launch_on_startup_item);
        let _ = tray_menu.append(&quit_menu_item);

        let mut builder = TrayIconBuilder::new()
            .with_menu(Box::new(tray_menu.clone()))
            .with_tooltip("AudioGo");

        let icon = load_icon().map_err(|e| {
            tray_icon::Error::OsError(std::io::Error::other(format!("托盘图标加载失败：{e}")))
        })?;

        builder = builder.with_icon(icon);
        let tray_icon = builder.build()?;

        Ok(Self {
            _tray_icon: tray_icon,
            tray_menu,
            device_menu_items: HashMap::new(),
            no_devices_placeholder,
            connected_devices_submenu,
            broadcast_toggle_item,
            quit_menu_item,
            _about_item: about_item,
            check_update_menu_item,
            launch_on_startup_item,
            update_menu_item: None,
            update_separator: None,
            update_failed_menu_item: None,
            update_failed_separator: None,
            update_checking_menu_item: None,
            update_checking_separator: None,
            update_up_to_date_menu_item: None,
            update_up_to_date_separator: None,
        })
    }

    /// Add or update a device in the "已连接的手机" submenu.
    pub fn add_device(
        &mut self,
        device_id: DeviceId,
        device_name: &str,
        addr: std::net::SocketAddr,
        transport: Option<TransportType>,
    ) {
        let _ = transport;
        let connection_type_label = "Wi-Fi";
        let display_text = format!(
            "{} ({}) [{}]",
            device_name,
            addr.ip(),
            connection_type_label
        );

        if let Some(existing) = self.device_menu_items.get(&device_id) {
            existing.set_text(&display_text);
            return;
        }

        if self.device_menu_items.is_empty() {
            let _ = self
                .connected_devices_submenu
                .remove(&self.no_devices_placeholder);
        }

        let new_device_item = CheckMenuItem::new(display_text, true, false, None);
        let _ = self.connected_devices_submenu.append(&new_device_item);
        self.device_menu_items.insert(device_id, new_device_item);
    }

    /// Update the check mark for a device (checked = connected).
    pub fn set_device_connected(&self, device_id: &DeviceId, connected: bool) {
        if let Some(item) = self.device_menu_items.get(device_id) {
            item.set_checked(connected);
        }
    }

    /// Remove a device from the "已连接的手机" submenu.
    pub fn remove_device(&mut self, device_id: &DeviceId) {
        if let Some(device) = self.device_menu_items.remove(device_id) {
            let _ = self.connected_devices_submenu.remove(&device);
        }

        if self.device_menu_items.is_empty() {
            let _ = self
                .connected_devices_submenu
                .append(&self.no_devices_placeholder);
        }
    }

    /// Find which device (if any) corresponds to a clicked menu item.
    pub fn find_device_by_menu_id(&self, menu_id: &tray_icon::menu::MenuId) -> Option<DeviceId> {
        for (device_id, menu_item) in &self.device_menu_items {
            if *menu_id == menu_item.id() {
                return Some(device_id.clone());
            }
        }
        None
    }

    /// Show the "Install Update" menu item at the very top of the tray menu.
    pub fn show_update_ready(&mut self, version: &str) {
        // Remove any previous update or failure items first.
        self.remove_update_item();
        self.remove_update_failed_item();
        self.remove_update_checking_item();
        self.remove_update_up_to_date_item();

        let item = MenuItem::new(format!("安装更新 (v{version})"), true, None);
        let sep = PredefinedMenuItem::separator();

        let _ = self.tray_menu.prepend(&sep);
        let _ = self.tray_menu.prepend(&item);

        self.update_menu_item = Some(item);
        self.update_separator = Some(sep);
    }

    /// Remove the update menu item and its separator.
    pub fn remove_update_item(&mut self) {
        if let Some(item) = self.update_menu_item.take() {
            let _ = self.tray_menu.remove(&item);
        }
        if let Some(sep) = self.update_separator.take() {
            let _ = self.tray_menu.remove(&sep);
        }
    }

    /// Show an "更新失败 — 点击重试" item at the top of the menu.
    pub fn show_update_failed(&mut self) {
        self.remove_update_item();
        self.remove_update_failed_item();
        self.remove_update_checking_item();
        self.remove_update_up_to_date_item();

        let item = MenuItem::new("更新失败 — 点击重试", true, None);
        let sep = PredefinedMenuItem::separator();

        let _ = self.tray_menu.prepend(&sep);
        let _ = self.tray_menu.prepend(&item);

        self.update_failed_menu_item = Some(item);
        self.update_failed_separator = Some(sep);
    }

    /// Remove the update-failed menu item and its separator.
    pub fn remove_update_failed_item(&mut self) {
        if let Some(item) = self.update_failed_menu_item.take() {
            let _ = self.tray_menu.remove(&item);
        }
        if let Some(sep) = self.update_failed_separator.take() {
            let _ = self.tray_menu.remove(&sep);
        }
    }

    /// Show a disabled "正在检查更新…" item at the top of the menu.
    pub fn show_update_checking(&mut self) {
        self.remove_update_item();
        self.remove_update_failed_item();
        self.remove_update_checking_item();
        self.remove_update_up_to_date_item();

        let item = MenuItem::new("正在检查更新…", false, None);
        let sep = PredefinedMenuItem::separator();

        let _ = self.tray_menu.prepend(&sep);
        let _ = self.tray_menu.prepend(&item);

        self.update_checking_menu_item = Some(item);
        self.update_checking_separator = Some(sep);
    }

    /// Remove the "正在检查更新…" item and its separator.
    pub fn remove_update_checking_item(&mut self) {
        if let Some(item) = self.update_checking_menu_item.take() {
            let _ = self.tray_menu.remove(&item);
        }
        if let Some(sep) = self.update_checking_separator.take() {
            let _ = self.tray_menu.remove(&sep);
        }
    }

    /// Show a "✓ 已是最新版本" item at the top of the menu.
    pub fn show_update_up_to_date(&mut self) {
        self.remove_update_item();
        self.remove_update_failed_item();
        self.remove_update_checking_item();
        self.remove_update_up_to_date_item();

        let item = MenuItem::new("✓ 已是最新版本", false, None);
        let sep = PredefinedMenuItem::separator();

        let _ = self.tray_menu.prepend(&sep);
        let _ = self.tray_menu.prepend(&item);

        self.update_up_to_date_menu_item = Some(item);
        self.update_up_to_date_separator = Some(sep);
    }

    /// Remove the "✓ 已是最新版本" item and its separator.
    pub fn remove_update_up_to_date_item(&mut self) {
        if let Some(item) = self.update_up_to_date_menu_item.take() {
            let _ = self.tray_menu.remove(&item);
        }
        if let Some(sep) = self.update_up_to_date_separator.take() {
            let _ = self.tray_menu.remove(&sep);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn embedded_tray_icon_has_exact_rgba_length() {
        assert_eq!(
            TRAY_ICON_RGBA.len(),
            TRAY_ICON_BYTES,
            "tray-128.rgba must be {TRAY_ICON_SIZE}x{TRAY_ICON_SIZE} RGBA"
        );
    }

    #[test]
    fn embedded_tray_icon_is_not_blank() {
        let visible = TRAY_ICON_RGBA
            .chunks_exact(4)
            .filter(|px| px[3] > 0)
            .count();
        assert!(
            visible > 100,
            "tray icon has only {visible} non-transparent pixels"
        );
    }

    #[test]
    fn icon_builders_accept_the_payload() {
        // `tray_icon::Icon` exposes no dimensions, so the only meaningful assertion
        // here is that a full-size payload actually converts into an Icon.
        load_icon_from_raw().expect("raw payload should build an icon");
    }
}
