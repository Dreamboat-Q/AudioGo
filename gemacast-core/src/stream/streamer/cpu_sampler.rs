//! Lightweight process CPU sampler adapted from MengBad/lan-audio (MIT).
//! See THIRD_PARTY_NOTICES.md for the required attribution and license.

#[cfg(windows)]
mod imp {
    use std::{sync::Mutex, time::Instant};
    use windows::Win32::{
        Foundation::FILETIME,
        System::Threading::{GetCurrentProcess, GetProcessTimes},
    };

    pub struct ProcessCpuSampler {
        last: Mutex<Option<Snapshot>>,
        logical_processors: f64,
    }

    #[derive(Clone, Copy)]
    struct Snapshot {
        wall_at: Instant,
        cpu_100ns: u64,
    }

    impl ProcessCpuSampler {
        pub fn new() -> Self {
            let logical_processors = std::thread::available_parallelism()
                .map(|count| count.get() as f64)
                .unwrap_or(1.0)
                .max(1.0);
            Self {
                last: Mutex::new(None),
                logical_processors,
            }
        }

        pub fn sample(&self) -> f64 {
            let Some(snapshot) = current_snapshot() else {
                return 0.0;
            };
            let Ok(mut guard) = self.last.lock() else {
                return 0.0;
            };
            let percent = match *guard {
                None => 0.0,
                Some(previous) => {
                    let wall_seconds = snapshot
                        .wall_at
                        .saturating_duration_since(previous.wall_at)
                        .as_secs_f64();
                    if wall_seconds <= 0.0 {
                        return 0.0;
                    }
                    let cpu_seconds =
                        snapshot.cpu_100ns.saturating_sub(previous.cpu_100ns) as f64 / 10_000_000.0;
                    ((cpu_seconds / wall_seconds) / self.logical_processors) * 100.0
                }
            };
            *guard = Some(snapshot);
            percent.clamp(0.0, 100.0)
        }
    }

    impl Default for ProcessCpuSampler {
        fn default() -> Self {
            Self::new()
        }
    }

    fn filetime_to_100ns(filetime: FILETIME) -> u64 {
        (u64::from(filetime.dwHighDateTime) << 32) | u64::from(filetime.dwLowDateTime)
    }

    fn current_snapshot() -> Option<Snapshot> {
        let mut creation = FILETIME::default();
        let mut exit = FILETIME::default();
        let mut kernel = FILETIME::default();
        let mut user = FILETIME::default();
        let process = unsafe { GetCurrentProcess() };
        unsafe { GetProcessTimes(process, &mut creation, &mut exit, &mut kernel, &mut user) }
            .ok()?;
        Some(Snapshot {
            wall_at: Instant::now(),
            cpu_100ns: filetime_to_100ns(kernel).saturating_add(filetime_to_100ns(user)),
        })
    }
}

#[cfg(not(windows))]
mod imp {
    pub struct ProcessCpuSampler;
    impl ProcessCpuSampler {
        pub fn new() -> Self {
            Self
        }

        pub fn sample(&self) -> f64 {
            0.0
        }
    }
    impl Default for ProcessCpuSampler {
        fn default() -> Self {
            Self::new()
        }
    }
}

pub(crate) use imp::ProcessCpuSampler;

#[cfg(test)]
mod tests {
    use super::ProcessCpuSampler;
    #[test]
    fn process_cpu_sample_is_finite_and_bounded() {
        let sampler = ProcessCpuSampler::new();
        let _ = sampler.sample();
        let mut accumulator = 0_u64;
        for value in 0..5_000 {
            accumulator = accumulator.wrapping_add(value);
        }
        std::hint::black_box(accumulator);
        let sample = sampler.sample();
        assert!(sample.is_finite());
        assert!((0.0..=100.0).contains(&sample));
    }
}
