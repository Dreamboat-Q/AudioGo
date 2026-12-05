//! Windows audio capture backends and factory.

use crate::domain::error::GemaCastError;

pub mod cpal_loopback;
pub mod wasapi_common;
pub mod wasapi_desktop;
pub mod wasapi_loopback;

pub use crate::ports::capture::{CaptureBackend, CaptureFactory, CaptureHandle};

/// Windows capture backend. WASAPI is primary; CPAL is the desktop fallback.
pub enum PlatformCaptureBackend {
    WasapiDesktop(wasapi_desktop::WasapiDesktopCapture),
    WasapiProcess(wasapi_loopback::WasapiLoopbackCapture),
    Cpal(cpal_loopback::CpalLoopbackCapture),
}

impl CaptureBackend for PlatformCaptureBackend {
    fn play(&mut self) -> Result<(), GemaCastError> {
        match self {
            Self::WasapiDesktop(backend) => backend.play(),
            Self::WasapiProcess(backend) => backend.play(),
            Self::Cpal(backend) => backend.play(),
        }
    }

    fn pause(&mut self) -> Result<(), GemaCastError> {
        match self {
            Self::WasapiDesktop(backend) => backend.pause(),
            Self::WasapiProcess(backend) => backend.pause(),
            Self::Cpal(backend) => backend.pause(),
        }
    }
}

/// Windows production capture factory: WASAPI first, CPAL fallback for desktop audio.
pub struct DefaultCaptureFactory;

impl CaptureFactory for DefaultCaptureFactory {
    type Backend = PlatformCaptureBackend;

    fn create_desktop_capture(&self) -> Result<CaptureHandle<Self::Backend>, GemaCastError> {
        wasapi_desktop::create_wasapi_desktop_loopback().or_else(|error| {
            tracing::warn!(
                "WASAPI desktop capture failed ({error}), falling back to CPAL loopback"
            );
            cpal_loopback::create_cpal_loopback()
        })
    }

    fn create_process_capture(
        &self,
        pid: u32,
    ) -> Result<CaptureHandle<Self::Backend>, GemaCastError> {
        wasapi_loopback::create_wasapi_process_loopback(pid).map_err(|error| {
            tracing::warn!(
                "WASAPI per-process capture failed ({error}), per-process capture unavailable"
            );
            crate::domain::error::AudioError::ProcessCaptureUnavailable.into()
        })
    }
}
