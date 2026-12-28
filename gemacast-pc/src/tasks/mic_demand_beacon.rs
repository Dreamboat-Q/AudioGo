//! Tells phones when a Windows app is using the AudioGo virtual microphone.
//!
//! Polls active capture sessions on VB-Audio Virtual Cable's `CABLE Output`
//! endpoint. While any voice/meeting/keyboard app is capturing from it, a tiny
//! UDP beacon (`type: "micDemand"`) is sent to the phone's demand port; when
//! the app stops capturing, a `false` beacon is sent and repeated slowly so a
//! phone that joins Wi-Fi later never starts recording by mistake based on a
//! stale state. The phone drives its own timeout as well, so a lost stop
//! packet can never leave the microphone streaming indefinitely.

use std::collections::HashSet;
use std::net::{IpAddr, Ipv4Addr, SocketAddrV4};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use gemacast_core::domain::types::DeviceId;
use gemacast_core::network::{NetworkInterfaces, Ports};
use serde::Serialize;
use tokio::net::UdpSocket;
use tokio::task::JoinSet;

use crate::state::{PhoneEndpointTracker, SharedMapDeviceRegistry};
use crate::traits::DeviceRegistry;

// 50 ms halves the detection latency on top of the 100 ms pass while remaining
// cheap: a single COM session enumeration costs well under a millisecond.
const POLL_INTERVAL: Duration = Duration::from_millis(50);
const IDLE_BEACON_EVERY_TICKS: u64 = 100;

#[derive(Serialize)]
struct MicDemandPacket<'a> {
    #[serde(rename = "type")]
    kind: &'static str,
    device_id: &'a str,
    in_use: bool,
    /// Identifies one PC beacon run so the phone can reset its sequence window
    /// after the desktop app restarts.
    epoch: u64,
    /// Monotonic per-beacon sequence. Every copy of one beacon (unicast and
    /// broadcast) carries the same value, letting the phone drop duplicates and
    /// stale in-flight `in_use=true` packets that arrive after `in_use=false`.
    seq: u64,
}

pub fn spawn(
    set: &mut JoinSet<()>,
    streamer_id: DeviceId,
    registry: SharedMapDeviceRegistry,
    phone_endpoints: PhoneEndpointTracker,
) {
    set.spawn(async move {
        if let Err(error) = run(streamer_id, registry, phone_endpoints).await {
            tracing::warn!("[AutoMic] Demand beacon stopped: {error}");
        }
    });
}

async fn run(
    streamer_id: DeviceId,
    registry: SharedMapDeviceRegistry,
    phone_endpoints: PhoneEndpointTracker,
) -> Result<(), String> {
    let socket = UdpSocket::bind("0.0.0.0:0")
        .await
        .map_err(|error| format!("bind demand socket: {error}"))?;
    let _ = socket.set_broadcast(true);

    let mut tick: u64 = 0;
    let mut seq: u64 = 0;
    let mut last_in_use: Option<bool> = None;
    let epoch = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|duration| duration.as_millis() as u64)
        .unwrap_or(1)
        .max(1);

    loop {
        let in_use = gemacast_core::adapters::virtual_mic_activity::is_virtual_microphone_in_use();
        let state_changed = last_in_use != Some(in_use);
        if state_changed {
            tracing::info!(
                in_use,
                "[AutoMic] Virtual microphone demand changed (CABLE Output capture active)"
            );
            last_in_use = Some(in_use);
        }

        // Send immediately on both start and stop transitions. Waiting for the
        // next idle tick after stop would keep the phone's HFP/SCO microphone
        // open for up to several seconds even though the PC already released
        // CABLE Output.
        let should_send = state_changed || in_use || tick.is_multiple_of(IDLE_BEACON_EVERY_TICKS);
        if should_send {
            seq = seq.wrapping_add(1);
            send_beacon(
                &socket,
                &streamer_id,
                in_use,
                epoch,
                seq,
                &registry,
                &phone_endpoints,
            )
            .await;
            // Repeat a stop transition twice so a single lost UDP packet can
            // never leave HFP/SCO open; the phone also has a 450 ms timeout.
            if state_changed && !in_use {
                for _ in 0..2 {
                    tokio::time::sleep(Duration::from_millis(25)).await;
                    seq = seq.wrapping_add(1);
                    send_beacon(
                        &socket,
                        &streamer_id,
                        false,
                        epoch,
                        seq,
                        &registry,
                        &phone_endpoints,
                    )
                    .await;
                }
            }
        }

        tick = tick.wrapping_add(1);
        tokio::time::sleep(POLL_INTERVAL).await;
    }
}

async fn send_beacon(
    socket: &UdpSocket,
    streamer_id: &DeviceId,
    in_use: bool,
    epoch: u64,
    seq: u64,
    registry: &SharedMapDeviceRegistry,
    phone_endpoints: &PhoneEndpointTracker,
) {
    let packet = MicDemandPacket {
        kind: "micDemand",
        device_id: streamer_id.as_ref(),
        in_use,
        epoch,
        seq,
    };
    let Ok(bytes) = serde_json::to_vec(&packet) else {
        return;
    };

    let mut targets: HashSet<Ipv4Addr> = HashSet::new();
    if let Ok(tracker) = phone_endpoints.lock() {
        targets.extend(tracker.values().copied());
    }
    for (_, device) in registry.all_devices() {
        if let IpAddr::V4(ip) = device.addr.ip()
            && !ip.is_loopback()
        {
            targets.insert(ip);
        }
    }
    let has_unicast_targets = !targets.is_empty();

    for ip in targets {
        let addr = SocketAddrV4::new(ip, Ports::PHONE_MIC_DEMAND);
        if let Err(error) = socket.send_to(&bytes, addr).await {
            tracing::debug!(%error, %addr, "[AutoMic] Unicast demand beacon failed");
        }
    }

    if has_unicast_targets {
        // Once a phone is known, unicast is the only copy it needs. Sending the
        // same beacon to broadcast as well lets Wi-Fi power-save deliver a
        // delayed broadcast copy of an old `in_use=true` after the unicast
        // `in_use=false`, which restarts Bluetooth SCO during cleanup.
        return;
    }

    // Broadcast fallback for a phone whose Probe has not reached us yet (for
    // example right after it joins Wi-Fi). Some Wi-Fi bridges drop broadcast,
    // which is why unicast to tracked addresses above is the primary path.
    let mut broadcasts: Vec<Ipv4Addr> = NetworkInterfaces::broadcast_addresses();
    broadcasts.push(Ipv4Addr::BROADCAST);
    broadcasts.sort();
    broadcasts.dedup();
    for ip in broadcasts {
        let addr = SocketAddrV4::new(ip, Ports::PHONE_MIC_DEMAND);
        let _ = socket.send_to(&bytes, addr).await;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn beacon_serializes_epoch_and_sequence() {
        let packet = MicDemandPacket {
            kind: "micDemand",
            device_id: "pc-1",
            in_use: false,
            epoch: 42,
            seq: 7,
        };
        let value = serde_json::to_value(&packet).unwrap();
        assert_eq!(value["type"], "micDemand");
        assert_eq!(value["in_use"], false);
        assert_eq!(value["epoch"], 42);
        assert_eq!(value["seq"], 7);
    }
}
