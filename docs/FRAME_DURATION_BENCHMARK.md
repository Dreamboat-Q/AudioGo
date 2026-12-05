# Opus frame-duration benchmark

Run on a Windows development machine or the Windows GitHub test-build runner:

```powershell
cargo run --release -p gemacast-core --example opus_frame_bench
```

The example uses the production encoder configuration (48 kHz stereo, current target bitrate, LowDelay application, complexity 5 and Music signal). It compares legal Opus frame durations of 2.5, 5, 10 and 20 ms using the same deterministic stereo signal, with one second of warm-up and five four-second measurement trials per duration.

It reports packets per second, p50/p95 encode call wall time, mean and maximum Opus payload size, estimated Opus payload bitrate, estimated IPv4/UDP bitrate including the 9-byte Audio-Go packet header, and cumulative encode-call wall time as a percentage of media duration. The last value is **not** an OS thread-CPU counter; scheduler activity can affect it.

The network estimate includes 28 bytes of IPv4+UDP headers; it excludes Wi-Fi MAC/security overhead, retransmissions and contention. The benchmark is codec-only: it does not measure capture callback buffering, the packet pacer, jitter-buffer residence, decode cost or acoustic end-to-end latency.

**No production frame-size change is made by this benchmark.** The current capture frame, send pacer, packet-loss/PLC sequence accounting, PCM chunk reassembly and decoder buffer all use a fixed 10 ms frame unit. Any future production change requires a separate end-to-end compatibility design and receiver-side tests, not just an Opus encoder comparison.


## Initial Windows runner result

CI Test Builds run `47383842369`, application SHA `a6d1def5d26b0ac945e6f9b81f47d10329423e7b`, completed successfully and uploaded the benchmark artifact (`15867540241`, 1,287 bytes). The Windows runner reported:

| Frame | Packets/s | P50 / P95 encode wall time | Mean payload | Estimated IPv4/UDP rate | Encode wall time / media |
|---:|---:|---:|---:|---:|---:|
| 2.5 ms | 400 | 81.6 / 101.7 μs | 41.00 B | 249.60 kbps | 3.35% |
| 5 ms | 200 | 125.5 / 149.3 μs | 81.00 B | 188.79 kbps | 2.57% |
| 10 ms | 100 | 203.5 / 234.6 μs | 161.02 B | 158.41 kbps | 2.07% |
| 20 ms | 50 | 369.5 / 402.9 μs | 320.37 B | 142.95 kbps | 1.87% |

This one-run CI result suggests the expected trade-off: shorter frames increase per-packet network overhead, while longer frames reduce packet rate and add packetization delay. The 20 ms result saves about 9.8% estimated IPv4/UDP bandwidth against 10 ms, but adds 10 ms of frame duration. The benchmark does not measure the receiver, pacing, jitter buffer, capture, or acoustic path, so this result is not enough to change the production 10 ms contract.
