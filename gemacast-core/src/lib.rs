// `chunks_exact(<const>)` is the hot-path idiom across the audio pipeline: it
// borrows the slice the surrounding code already holds. The lint's `as_chunks`
// form needs the borrow restructured around `&[T; N]` for no measurable win, so
// the suggestion is declined crate-wide rather than slackening eight call sites.
#![allow(clippy::chunks_exact_to_as_chunks)]

// Hexagonal architecture layers
pub mod adapters; // Production adapter implementations
pub mod domain;
pub mod ports; // Port trait definitions (hexagonal boundaries) // Domain facade (pure types, errors, audio constants)

// Existing modules (some now re-export from domain/adapters)
pub mod audio;
pub mod control;
pub mod discovery;

pub mod jitter;
pub mod network;
pub mod process;
pub mod stream;
pub mod updater;

// Testing infrastructure
#[cfg(test)]
pub mod testing;
