//! Network utilities and port definitions.

mod classification;
mod interfaces;
mod link;
pub mod ports;

pub use crate::discovery::{PresenceBroadcaster, PresenceListener};
pub use classification::{InterfaceCapabilities, InterfaceClassifier};
pub use interfaces::NetworkInterfaces;
pub use link::NetworkLinkDetector;
pub use ports::Ports;
