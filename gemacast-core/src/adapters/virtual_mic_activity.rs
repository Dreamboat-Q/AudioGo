//! Detect whether a Windows application is currently capturing from the
//! AudioGo virtual microphone (VB-Audio Virtual Cable's `CABLE Output`).
//!
//! The phone uses this as its "PC is in a voice call" signal: AudioGo's
//! reverse-microphone server keeps the `CABLE Input` render endpoint open for
//! its whole lifetime so the virtual device never disappears on the PC. That
//! means the render side alone cannot tell whether a meeting/voice app is
//! actually listening. Instead we enumerate active capture sessions on the
//! `CABLE Output` capture endpoint: while a voice app (WeChat, QQ, a meeting
//! client, a browser call tab, ...) is recording from it, its session state is
//! `Active`; when the call ends it drops to `Inactive` or disappears.

#[cfg(target_os = "windows")]
pub fn active_virtual_mic_consumers() -> Result<Vec<u32>, String> {
    use windows::core::ComInterface;
    use windows::Win32::Devices::FunctionDiscovery::PKEY_Device_FriendlyName;
    use windows::Win32::Media::Audio::{
        DEVICE_STATE_ACTIVE, IAudioSessionControl2, IAudioSessionEnumerator,
        IAudioSessionManager2, IMMDevice, IMMDeviceCollection, IMMDeviceEnumerator,
        MMDeviceEnumerator, eCapture,
    };
    use windows::Win32::System::Com::{
        CLSCTX_ALL, COINIT_MULTITHREADED, CoCreateInstance, CoInitializeEx, CoUninitialize,
        STGM_READ,
    };
    use windows::Win32::System::Com::StructuredStorage::PropVariantClear;
    use windows::Win32::System::Variant::VT_LPWSTR;

    const CAPTURE_ENDPOINT_MATCH: &str = "cable output";

    unsafe fn friendly_name(device: &IMMDevice) -> Option<String> {
        unsafe {
            let store = device.OpenPropertyStore(STGM_READ).ok()?;
            let mut value = store.GetValue(&PKEY_Device_FriendlyName).ok()?;
            let name = if value.Anonymous.Anonymous.vt == VT_LPWSTR {
                value
                    .Anonymous
                    .Anonymous
                    .Anonymous
                    .pwszVal
                    .to_string()
                    .ok()
            } else {
                None
            };
            let _ = PropVariantClear(&mut value);
            name
        }
    }

    unsafe {
        // Balance the per-thread COM init count on every return path. If the
        // thread was already initialized with another apartment model,
        // RPC_E_CHANGED_MODE means COM is still usable and must not be uninitialized.
        let initialized = CoInitializeEx(None, COINIT_MULTITHREADED).is_ok();
        let result = (|| -> Result<Vec<u32>, String> {
            let enumerator: IMMDeviceEnumerator =
                CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)
                    .map_err(|error| format!("MMDeviceEnumerator: {error}"))?;
            let collection: IMMDeviceCollection = enumerator
                .EnumAudioEndpoints(eCapture, DEVICE_STATE_ACTIVE)
                .map_err(|error| format!("EnumAudioEndpoints(eCapture): {error}"))?;
            let endpoint_count = collection
                .GetCount()
                .map_err(|error| format!("IMMDeviceCollection::GetCount: {error}"))?;

            let own_pid = std::process::id();
            let mut consumers = Vec::new();
            for index in 0..endpoint_count {
                let device: IMMDevice = match collection.Item(index) {
                    Ok(device) => device,
                    Err(_) => continue,
                };
                let Some(name) = friendly_name(&device) else {
                    continue;
                };
                if !name.to_ascii_lowercase().contains(CAPTURE_ENDPOINT_MATCH) {
                    continue;
                }
                let manager: IAudioSessionManager2 = match device.Activate(CLSCTX_ALL, None) {
                    Ok(manager) => manager,
                    Err(_) => continue,
                };
                let sessions: IAudioSessionEnumerator = match manager.GetSessionEnumerator() {
                    Ok(sessions) => sessions,
                    Err(_) => continue,
                };
                let count = sessions.GetCount().unwrap_or(0);
                for session_index in 0..count {
                    let Ok(control) = sessions.GetSession(session_index) else {
                        continue;
                    };
                    let Ok(control2) = control.cast::<IAudioSessionControl2>() else {
                        continue;
                    };
                    // AudioSessionStateActive = 1. Inactive (0) sessions are
                    // stale apps that still have the endpoint open but are not
                    // streaming anything (observed with Steam after a call).
                    if control2.GetState().map(|state| state.0).unwrap_or(0) != 1 {
                        continue;
                    }
                    let Ok(pid) = control2.GetProcessId() else {
                        continue;
                    };
                    if pid == 0 || pid == own_pid {
                        continue;
                    }
                    if !consumers.contains(&pid) {
                        consumers.push(pid);
                    }
                }
            }
            Ok(consumers)
        })();
        if initialized {
            CoUninitialize();
        }
        result
    }
}

#[cfg(target_os = "windows")]
pub fn is_virtual_microphone_in_use() -> bool {
    match active_virtual_mic_consumers() {
        Ok(consumers) => !consumers.is_empty(),
        Err(error) => {
            tracing::debug!(%error, "Virtual microphone activity probe failed");
            false
        }
    }
}

#[cfg(not(target_os = "windows"))]
pub fn is_virtual_microphone_in_use() -> bool {
    false
}

#[cfg(not(target_os = "windows"))]
pub fn active_virtual_mic_consumers() -> Result<Vec<u32>, String> {
    Ok(Vec::new())
}