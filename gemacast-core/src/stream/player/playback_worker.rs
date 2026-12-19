use super::playback_control::PlaybackCommand;
use super::stream::{PlaybackOutput, PlaybackStream};
use crate::domain::error::GemaCastError;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use tokio::sync::mpsc;

/// Reopens the Android output stream on a fresh ring buffer.
///
/// Needed because an AAudio stream that is paused and restarted can come back
/// off the fast path: the callback burst jumps from 4 ms (192 frames) to 20 ms
/// (960 frames) and the granted buffer from 8 ms to 40 ms — a silent +32 ms
/// on every resume. Opening a new stream restores the 4 ms burst.
pub(crate) type StreamRebuilder =
    Box<dyn FnMut() -> Result<PlaybackStream, GemaCastError> + Send>;

pub(crate) struct PlaybackWorker;

impl PlaybackWorker {
    pub(crate) fn spawn(
        mut stream: PlaybackStream,
        mut command_rx: mpsc::UnboundedReceiver<PlaybackCommand>,
        render_enabled: Arc<AtomicBool>,
        reset_requested: Arc<AtomicBool>,
        error_tx: mpsc::Sender<String>,
        mut rebuild: Option<StreamRebuilder>,
    ) -> std::thread::JoinHandle<()> {
        std::thread::spawn(move || {
            let mut user_wants_playing = true;
            let mut source_idle = false;
            let mut stream_running = true;
            // Burst the freshly opened stream runs at (fast path: 192 frames at
            // 48 kHz). Used as the baseline to detect a degraded restart.
            let healthy_burst = PlaybackOutput::frames_per_burst(&mut stream);

            while let Some(command) = command_rx.blocking_recv() {
                let response = match command {
                    PlaybackCommand::SetUserPlaying { playing, response } => {
                        user_wants_playing = playing;
                        Some(response)
                    }
                    PlaybackCommand::SetSourceIdle(idle) => {
                        source_idle = idle;
                        None
                    }
                    PlaybackCommand::Shutdown => break,
                };

                let should_run = user_wants_playing && !source_idle;
                let transition = if should_run && !stream_running {
                    reset_requested.store(true, Ordering::Release);
                    render_enabled.store(true, Ordering::Release);
                    tracing::info!("[Playback] Starting output stream");
                    let mut started =
                        PlaybackOutput::start(&mut stream).inspect(|_| stream_running = true);
                    if started.is_ok()
                        && let Some(current) = PlaybackOutput::frames_per_burst(&mut stream)
                        && let Some(baseline) = healthy_burst
                        && baseline > 0
                        && current > baseline * 2
                        && let Some(factory) = rebuild.as_mut()
                    {
                        tracing::info!(
                            baseline_burst = baseline,
                            restarted_burst = current,
                            "[Oboe] Restart left the fast path (burst grew); rebuilding output stream"
                        );
                        match factory() {
                            Ok(rebuilt) => {
                                stream = rebuilt;
                                reset_requested.store(true, Ordering::Release);
                                started = PlaybackOutput::start(&mut stream)
                                    .inspect(|_| stream_running = true);
                                if let Some(burst) = PlaybackOutput::frames_per_burst(&mut stream) {
                                    tracing::info!(
                                        burst,
                                        "[Oboe] Rebuilt stream burst after resume"
                                    );
                                }
                            }
                            Err(error) => {
                                // The restarted stream is still running on the
                                // large burst; better a late stream than none.
                                tracing::warn!(
                                    "[Oboe] Stream rebuild failed, keeping restarted stream: {error}"
                                );
                            }
                        }
                    }
                    started
                } else if !should_run && stream_running {
                    render_enabled.store(false, Ordering::Release);
                    reset_requested.store(true, Ordering::Release);
                    tracing::info!(
                        source_idle,
                        user_wants_playing,
                        "[Playback] Pausing and flushing output stream"
                    );
                    PlaybackOutput::pause(&mut stream).inspect(|_| stream_running = false)
                } else {
                    Ok(())
                };

                match transition {
                    Ok(()) => {
                        if let Some(response) = response {
                            let _ = response.send(Ok(()));
                        }
                    }
                    Err(error) => {
                        render_enabled.store(false, Ordering::Release);
                        let message = error.to_string();
                        if let Some(response) = response {
                            let _ = response.send(Err(message.clone()));
                        }
                        let _ = error_tx.blocking_send(message);
                        break;
                    }
                }
            }

            render_enabled.store(false, Ordering::Release);
        })
    }
}
