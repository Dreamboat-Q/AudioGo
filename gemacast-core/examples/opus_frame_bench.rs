use gemacast_core::audio::{
    MAX_OPUS_PACKET_SIZE, OPUS_BITRATE, OPUS_CHANNELS, OPUS_SAMPLE_RATE,
    create_opus_encoder_with_bitrate,
};
use std::time::Instant;

const FRAME_SIZES_PER_CHANNEL: [(&str, usize); 4] =
    [("2.5", 120), ("5", 240), ("10", 480), ("20", 960)];
const WARMUP_SECONDS: usize = 1;
const MEASURE_SECONDS: usize = 4;
const TRIALS: usize = 5;
const SEQUENCE_AND_FORMAT_HEADER_BYTES: u64 = 9;
const IPV4_UDP_HEADER_BYTES: u64 = 28;

struct Measurements {
    packets: u64,
    payload_bytes: u64,
    max_payload_bytes: usize,
    media_seconds: f64,
    encode_elapsed_seconds: f64,
    encode_times_ns: Vec<u128>,
}

fn make_signal(seconds: usize) -> Vec<f32> {
    let sample_rate = OPUS_SAMPLE_RATE as f64;
    let sample_count = OPUS_SAMPLE_RATE as usize * seconds;
    let mut samples = Vec::with_capacity(sample_count * OPUS_CHANNELS as usize);

    for index in 0..sample_count {
        let time = index as f64 / sample_rate;
        let left = 0.20 * (2.0 * std::f64::consts::PI * 440.0 * time).sin()
            + 0.035 * (2.0 * std::f64::consts::PI * 1_237.0 * time).sin();
        let right = 0.18 * (2.0 * std::f64::consts::PI * 554.0 * time).sin()
            + 0.030 * (2.0 * std::f64::consts::PI * 997.0 * time).sin();
        samples.push(left as f32);
        samples.push(right as f32);
    }

    samples
}

fn percentile_us(values_ns: &mut [u128], percentile: f64) -> f64 {
    values_ns.sort_unstable();
    let index = (((values_ns.len() - 1) as f64) * percentile).ceil() as usize;
    values_ns[index.min(values_ns.len() - 1)] as f64 / 1_000.0
}

fn measure(samples_per_channel: usize, source: &[f32]) -> Result<Measurements, opus::Error> {
    let interleaved_frame_len = samples_per_channel * OPUS_CHANNELS as usize;
    let expected_source_len = OPUS_SAMPLE_RATE as usize * MEASURE_SECONDS * OPUS_CHANNELS as usize;
    assert_eq!(source.len(), expected_source_len);
    assert_eq!(source.len() % interleaved_frame_len, 0);

    let frames_per_measurement = source.len() / interleaved_frame_len;
    let warmup_frames = (OPUS_SAMPLE_RATE as usize * WARMUP_SECONDS) / samples_per_channel;
    let mut output = vec![0u8; MAX_OPUS_PACKET_SIZE];
    let mut result = Measurements {
        packets: 0,
        payload_bytes: 0,
        max_payload_bytes: 0,
        media_seconds: 0.0,
        encode_elapsed_seconds: 0.0,
        encode_times_ns: Vec::with_capacity(frames_per_measurement * TRIALS),
    };

    for _ in 0..TRIALS {
        // Use the same encoder settings as the production Wi-Fi/LAN Opus path.
        let mut encoder = create_opus_encoder_with_bitrate(OPUS_BITRATE as i32)?;

        // Warm the encoder state before taking measurements.
        for index in 0..warmup_frames {
            let start = index * interleaved_frame_len;
            let end = start + interleaved_frame_len;
            encoder.encode_float(&source[start..end], &mut output)?;
        }

        let trial_started = Instant::now();
        for frame in source.chunks_exact(interleaved_frame_len) {
            let frame_started = Instant::now();
            let encoded_len = encoder.encode_float(frame, &mut output)?;
            result
                .encode_times_ns
                .push(frame_started.elapsed().as_nanos());
            result.payload_bytes += encoded_len as u64;
            result.max_payload_bytes = result.max_payload_bytes.max(encoded_len);
            result.packets += 1;
        }
        result.encode_elapsed_seconds += trial_started.elapsed().as_secs_f64();
        result.media_seconds += MEASURE_SECONDS as f64;
    }

    Ok(result)
}

fn run() -> Result<(), Box<dyn std::error::Error>> {
    let source = make_signal(MEASURE_SECONDS);
    println!("Opus frame-duration benchmark (encoder only)");
    println!(
        "sample_rate={}Hz channels={} target_bitrate={}bps trials={} media_per_trial={}s warmup={}s",
        OPUS_SAMPLE_RATE, OPUS_CHANNELS, OPUS_BITRATE, TRIALS, MEASURE_SECONDS, WARMUP_SECONDS
    );
    println!(
        "frame_ms,packets_per_second,p50_encode_us,p95_encode_us,mean_opus_payload_B,opus_payload_kbps,estimated_IPv4_UDP_kbps,encode_wall_pct_media_time,max_payload_B"
    );

    for (label, samples_per_channel) in FRAME_SIZES_PER_CHANNEL {
        let mut result = measure(samples_per_channel, &source)?;
        let packets_per_second = OPUS_SAMPLE_RATE as f64 / samples_per_channel as f64;
        let mean_payload_bytes = result.payload_bytes as f64 / result.packets as f64;
        let opus_payload_kbps = result.payload_bytes as f64 * 8.0 / result.media_seconds / 1_000.0;
        let protocol_and_udp_bytes_per_packet =
            SEQUENCE_AND_FORMAT_HEADER_BYTES + IPV4_UDP_HEADER_BYTES;
        let estimated_ipv4_udp_kbps =
            (result.payload_bytes + result.packets * protocol_and_udp_bytes_per_packet) as f64
                * 8.0
                / result.media_seconds
                / 1_000.0;
        let encode_wall_pct_media_time =
            result.encode_elapsed_seconds / result.media_seconds * 100.0;
        let p50 = percentile_us(&mut result.encode_times_ns, 0.50);
        let p95 = percentile_us(&mut result.encode_times_ns, 0.95);

        println!(
            "{label},{packets_per_second:.1},{p50:.2},{p95:.2},{mean_payload_bytes:.2},{opus_payload_kbps:.2},{estimated_ipv4_udp_kbps:.2},{encode_wall_pct_media_time:.2},{}",
            result.max_payload_bytes
        );
    }

    println!(
        "Notes: IPv4/UDP estimate includes the 9-byte Audio-Go sequence/format header and 28-byte IPv4+UDP header per packet. It excludes Wi-Fi MAC/security overhead and retransmissions."
    );
    println!(
        "encode_wall_pct_media_time is cumulative encode-call wall time divided by media duration, not an OS thread-CPU counter; scheduling can affect it."
    );
    println!(
        "This isolates Opus encoding. It does not measure capture aggregation, packet pacing, receive jitter, decoding, or end-to-end latency; production remains on the fixed 10 ms frame contract."
    );
    Ok(())
}

fn main() {
    if let Err(error) = run() {
        eprintln!("Opus frame benchmark failed: {error}");
        std::process::exit(1);
    }
}
