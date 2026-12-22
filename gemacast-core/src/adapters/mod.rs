pub(crate) mod audio_priority;
#[cfg(target_os = "windows")]
pub mod capture;
pub mod error_notifier;
pub mod output_volume;
pub mod process_lister;
#[cfg(target_os = "windows")]
pub mod reverse_mic_output;
pub mod transport;
pub mod virtual_mic_activity;

#[cfg(target_os = "windows")]
pub use capture::{DefaultCaptureFactory, PlatformCaptureBackend};
pub use error_notifier::WsErrorNotifier;
#[cfg(target_os = "windows")]
pub use output_volume::PlatformOutputVolumeReader;
pub use process_lister::DefaultProcessLister;
