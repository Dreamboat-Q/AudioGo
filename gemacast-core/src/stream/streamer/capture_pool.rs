use std::collections::HashMap;
use tokio::sync::mpsc;

use super::capture_instance::AudioCaptureInstance;
use super::failure::StreamTaskFailure;
use crate::domain::error::{AudioError, GemaCastError};
use crate::domain::types::{AudioSource, TargetId};
use crate::ports::capture::CaptureFactory;

pub struct CapturePool<F: CaptureFactory> {
    pub(crate) instances: HashMap<AudioSource, AudioCaptureInstance>,
    max_instances: usize,
    pub supports_process_capture: bool,
    factory: F,
    next_generation: u64,
    failure_tx: mpsc::UnboundedSender<StreamTaskFailure>,
    failure_rx: mpsc::UnboundedReceiver<StreamTaskFailure>,
}

impl<F: CaptureFactory> CapturePool<F> {
    pub fn new(factory: F, supports_process_capture: bool) -> Self {
        let (failure_tx, failure_rx) = mpsc::unbounded_channel();
        Self {
            instances: HashMap::new(),
            max_instances: 8,
            supports_process_capture,
            factory,
            next_generation: 0,
            failure_tx,
            failure_rx,
        }
    }

    pub(crate) async fn recv_failure(&mut self) -> Option<StreamTaskFailure> {
        self.failure_rx.recv().await
    }

    /// Unfloored variants are kept as the thin, obvious form of each operation:
    /// production always calls the `*_floored` versions (the user's quality floor
    /// has to travel with the request), and the unfloored ones exist so the tests
    /// can express "no floor" without spelling out `None, None`.
    #[allow(dead_code)]
    pub async fn subscribe(
        &mut self,
        source: AudioSource,
        target: TargetId,
        bitrate: Option<i32>,
    ) -> Result<(), GemaCastError> {
        self.subscribe_floored(source, target, bitrate, None).await
    }

    /// Same as [`Self::subscribe`] but carries the user's quality floor.
    pub async fn subscribe_floored(
        &mut self,
        source: AudioSource,
        target: TargetId,
        bitrate: Option<i32>,
        floor_bps: Option<i32>,
    ) -> Result<(), GemaCastError> {
        if !self.instances.contains_key(&source) {
            if self.instances.len() >= self.max_instances {
                return Err(AudioError::CapturePoolExhausted {
                    max: self.max_instances,
                }
                .into());
            }
            let handle = match &source {
                AudioSource::Desktop => self.factory.create_desktop_capture()?,
                AudioSource::Process { pid, .. } => {
                    if !self.supports_process_capture {
                        return Err(AudioError::ProcessCaptureUnavailable.into());
                    }
                    self.factory.create_process_capture(*pid)?
                }
            };
            self.next_generation = self.next_generation.wrapping_add(1).max(1);
            let instance = AudioCaptureInstance::new(
                handle,
                source.clone(),
                self.next_generation,
                self.failure_tx.clone(),
            )?;
            self.instances.insert(source.clone(), instance);
        }
        let TargetId::Udp(addr) = target;
        self.instances
            .get_mut(&source)
            .unwrap()
            .spawn_target_encoder_floored(addr, bitrate, floor_bps)
            .await
    }

    pub async fn unsubscribe(
        &mut self,
        source: &AudioSource,
        target: TargetId,
    ) -> Result<(), GemaCastError> {
        if let Some(instance) = self.instances.get_mut(source) {
            let TargetId::Udp(addr) = target;
            instance.remove_target_encoder(&addr).await;
            if instance.per_target_encoders.is_empty()
                && let Some(mut removed) = self.instances.remove(source)
                && let Some(stop_tx) = removed.capture_shutdown_tx.take()
            {
                let _ = stop_tx.send(());
                let _ = removed.capture_join_handle.await;
            }
        }
        Ok(())
    }

    /// See [`Self::subscribe`] for why the unfloored form is kept.
    #[allow(dead_code)]
    pub async fn change_source(
        &mut self,
        old_source: &AudioSource,
        new_source: AudioSource,
        target: TargetId,
        bitrate: Option<i32>,
    ) -> Result<(), GemaCastError> {
        if old_source == &new_source {
            return self.subscribe(new_source, target, bitrate).await;
        }
        self.subscribe(new_source, target.clone(), bitrate).await?;
        self.unsubscribe(old_source, target).await
    }

    /// Same as [`Self::change_source`] but carries the user's quality floor.
    pub async fn change_source_floored(
        &mut self,
        old_source: &AudioSource,
        new_source: AudioSource,
        target: TargetId,
        bitrate: Option<i32>,
        floor_bps: Option<i32>,
    ) -> Result<(), GemaCastError> {
        if old_source == &new_source {
            return self
                .subscribe_floored(new_source, target, bitrate, floor_bps)
                .await;
        }
        self.subscribe_floored(new_source, target.clone(), bitrate, floor_bps)
            .await?;
        self.unsubscribe(old_source, target).await
    }

    /// See [`Self::subscribe`] for why the unfloored form is kept.
    #[allow(dead_code)]
    pub async fn change_bitrate(
        &mut self,
        source: &AudioSource,
        target: TargetId,
        bitrate: Option<i32>,
    ) -> Result<(), GemaCastError> {
        self.change_bitrate_floored(source, target, bitrate, None)
            .await
    }

    /// Same as [`Self::change_bitrate`] but carries the user's quality floor.
    pub async fn change_bitrate_floored(
        &mut self,
        source: &AudioSource,
        target: TargetId,
        bitrate: Option<i32>,
        floor_bps: Option<i32>,
    ) -> Result<(), GemaCastError> {
        if let Some(instance) = self.instances.get_mut(source) {
            let TargetId::Udp(addr) = target;
            instance
                .spawn_target_encoder_floored(addr, bitrate, floor_bps)
                .await
        } else {
            Err(AudioError::SourceNotSubscribed.into())
        }
    }

    pub async fn shutdown_all(&mut self) {
        let sources: Vec<_> = self.instances.keys().cloned().collect();
        for source in sources {
            if let Some(mut instance) = self.instances.remove(&source) {
                for (_, encoder) in instance.per_target_encoders.drain() {
                    let _ = encoder.shutdown_tx.send(());
                    let _ = encoder.join_handle.await;
                }
                if let Some(stop_tx) = instance.capture_shutdown_tx.take() {
                    let _ = stop_tx.send(());
                }
                let _ = instance.capture_join_handle.await;
            }
        }
    }

    pub async fn evict_failed_source(&mut self, source: &AudioSource, generation: u64) -> bool {
        if self
            .instances
            .get(source)
            .is_none_or(|instance| instance.generation != generation)
        {
            return false;
        }
        if let Some(mut instance) = self.instances.remove(source) {
            for (_, encoder) in instance.per_target_encoders.drain() {
                let _ = encoder.shutdown_tx.send(());
                let _ = encoder.join_handle.await;
            }
            if let Some(stop_tx) = instance.capture_shutdown_tx.take() {
                let _ = stop_tx.send(());
            }
            let _ = instance.capture_join_handle.await;
        }
        true
    }

    pub(crate) async fn remove_failed_target(&mut self, failure: &StreamTaskFailure) -> bool {
        match failure {
            StreamTaskFailure::UdpEncoder {
                source,
                generation,
                encoder_generation,
                target,
                ..
            } => {
                let Some(instance) = self.instances.get_mut(source) else {
                    return false;
                };
                if instance.generation != *generation
                    || instance
                        .per_target_encoders
                        .get(target)
                        .is_none_or(|encoder| encoder.generation != *encoder_generation)
                {
                    return false;
                }
                instance.remove_target_encoder(target).await;
                true
            }
            StreamTaskFailure::Capture { .. } => false,
        }
    }
}
