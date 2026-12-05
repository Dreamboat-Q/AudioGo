#[cfg(target_os = "windows")]
pub mod session_keepalive;
#[cfg(target_os = "windows")]
pub mod wasapi_endpoint;

pub use crate::ports::output_volume::{
    OutputVolumeReader, OutputVolumeState, OutputVolumeStateReader,
};

#[cfg(target_os = "windows")]
#[derive(Debug, Clone, Copy, Default)]
pub struct PlatformOutputVolumeReader;

#[cfg(target_os = "windows")]
impl PlatformOutputVolumeReader {
    pub fn new() -> Self {
        Self
    }

    pub fn is_supported(&self) -> bool {
        self.read().is_some()
    }
}

#[cfg(target_os = "windows")]
impl OutputVolumeStateReader for PlatformOutputVolumeReader {
    fn read_state(&self) -> Option<OutputVolumeState> {
        wasapi_endpoint::read_application_session_state()
    }
}

#[cfg(target_os = "windows")]
impl OutputVolumeReader for PlatformOutputVolumeReader {
    fn read(&self) -> Option<f32> {
        self.read_state()
            .map(|state| if state.muted { 0.0 } else { state.level })
    }
}

pub fn normalize_level(raw: f32) -> Option<f32> {
    if !raw.is_finite() {
        return None;
    }
    Some(raw.clamp(0.0, 1.0))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_level_inside_the_unit_range_is_returned_unchanged() {
        assert_eq!(normalize_level(0.42), Some(0.42));
        assert_eq!(normalize_level(0.0), Some(0.0));
        assert_eq!(normalize_level(1.0), Some(1.0));
    }

    #[test]
    fn a_level_above_unity_is_clamped_rather_than_rejected() {
        assert_eq!(normalize_level(1.4), Some(1.0));
    }

    #[test]
    fn a_negative_level_is_clamped_to_silence() {
        assert_eq!(normalize_level(-0.3), Some(0.0));
    }

    #[test]
    fn a_non_finite_level_is_rejected_so_it_never_reaches_the_audio_path() {
        assert_eq!(normalize_level(f32::NAN), None);
        assert_eq!(normalize_level(f32::INFINITY), None);
        assert_eq!(normalize_level(f32::NEG_INFINITY), None);
    }
}
