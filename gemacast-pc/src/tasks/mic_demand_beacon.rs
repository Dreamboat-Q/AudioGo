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
use std::time::Duration;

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
    let mut last_in_use: Option<bool> = None;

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
            send_beacon(&socket, &streamer_id, in_use, &registry, &phone_endpoints).await;
            // Repeat a stop transition twice so a single lost UDP packet can
            // never leave HFP/SCO open; the phone also has a 450 ms timeout.
            if state_changed && !in_use {
                for _ in 0..2 {
                    tokio::time::sleep(Duration::from_millis(25)).await;
                    send_beacon(&socket, &streamer_id, false, &registry, &phone_endpoints).await;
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
    registry: &SharedMapDeviceRegistry,
    phone_endpoints: &PhoneEndpointTracker,
) {
    let packet = MicDemandPacket {
        kind: "micDemand",
        device_id: streamer_id.as_ref(),
        in_use,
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

    for ip in targets {
        let addr = SocketAddrV4::new(ip, Ports::PHONE_MIC_DEMAND);
        if let Err(error) = socket.send_to(&bytes, addr).await {
            tracing::debug!(%error, %addr, "[AutoMic] Unicast demand beacon failed");
        }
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
