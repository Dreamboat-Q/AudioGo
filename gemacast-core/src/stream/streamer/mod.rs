//! Streamer-side audio capture, encoding, and streaming.

mod adaptive;
mod capture_instance;
mod capture_pool;
mod captured_frame;
mod command;
mod cpu_sampler;
mod encode;
mod engine;
mod failure;
mod makeup_gain;
mod packet_pacer;
mod stream_session;
mod udp_audio_sender;

pub use command::{AudioStreamCommand, StreamSessionFailure};
pub use encode::{AudioFrameEncoder, EncodeResult};
pub use engine::AudioStreamEngine;
