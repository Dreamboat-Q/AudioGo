#![cfg(target_os = "windows")]

use crate::{domain::error::GemaCastError, ports::capture::CaptureHandle};

use windows::Win32::Media::Audio::PROCESS_LOOPBACK_MODE_EXCLUDE_TARGET_PROCESS_TREE;

pub type WasapiDesktopCapture = super::wasapi_loopback::WasapiLoopbackCapture;

/// Create a desktop loopback capture handle from the default render endpoint.
///
/// This uses classic WASAPI endpoint loopback to capture the system mix. It does not
/// isolate Gemacast's process tree, so the render-session keepalive must remain digital
/// silence to avoid injecting a pilot tone into the phone's audio stream.
pub fn create_wasapi_desktop_loopback()
-> Result<CaptureHandle<super::PlatformCaptureBackend>, GemaCastError> {
    let CaptureHandle {
        backend,
        consumer,
        notify,
        stream_error_rx,
        counters,
    } = super::wasapi_loopback::create_wasapi_application_loopback(
        std::process::id(),
        PROCESS_LOOPBACK_MODE_EXCLUDE_TARGET_PROCESS_TREE,
        "desktop",
    )?;

    Ok(CaptureHandle {
        backend: super::PlatformCaptureBackend::WasapiDesktop(backend),
        consumer,
        notify,
        stream_error_rx,
        counters,
    })
}
