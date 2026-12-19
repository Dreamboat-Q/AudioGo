# Third-Party Notices

Gemacast uses open-source software. The tables below summarize major direct
dependencies; each dependency's distributed license text remains authoritative.
Lockfiles contain the complete dependency graph and should be used when
generating release compliance reports.

## Rust

| Crate | License | Purpose |
| --- | --- | --- |
| [tokio](https://crates.io/crates/tokio) | MIT | Async runtime |
| [axum](https://crates.io/crates/axum) | MIT | HTTP and WebSocket control server |
| [tao](https://crates.io/crates/tao) | Apache-2.0 / MIT | Desktop event loop |
| [tray-icon](https://crates.io/crates/tray-icon) | Apache-2.0 / MIT | System tray integration |
| [tauri](https://crates.io/crates/tauri) | Apache-2.0 / MIT | Mobile application framework |
| [opus](https://crates.io/crates/opus) and [audiopus_sys](https://crates.io/crates/audiopus_sys) | MIT / BSD-3-Clause / ISC | Opus codec bindings |
| [oboe](https://crates.io/crates/oboe) | Apache-2.0 | Android low-latency audio output |
| [cpal](https://crates.io/crates/cpal) | Apache-2.0 | Cross-platform audio I/O |
| [rubato](https://crates.io/crates/rubato) | MIT / Apache-2.0 | Sample-rate conversion |
| [ringbuf](https://crates.io/crates/ringbuf) | MIT / Apache-2.0 | Lock-free audio buffers |
| [mdns-sd](https://crates.io/crates/mdns-sd) | Apache-2.0 / MIT | mDNS discovery |
| [reqwest](https://crates.io/crates/reqwest) | MIT / Apache-2.0 | HTTP client |
| [rustls](https://crates.io/crates/rustls) | Apache-2.0 / MIT / ISC | TLS |
| [ring](https://crates.io/crates/ring) | Apache-2.0 / ISC / OpenSSL | Cryptographic primitives |
| [rcgen](https://crates.io/crates/rcgen) | MIT / Apache-2.0 | X.509 certificate generation |
| [serde](https://crates.io/crates/serde) and [serde_json](https://crates.io/crates/serde_json) | MIT / Apache-2.0 | Serialization |
| [rfd](https://crates.io/crates/rfd) | MIT | Native dialogs |
| [image](https://crates.io/crates/image) | MIT / Apache-2.0 | Image processing |
| [semver](https://crates.io/crates/semver) | MIT / Apache-2.0 | Version comparison |

## Mobile frontend

| Package | License | Purpose |
| --- | --- | --- |
| [react](https://www.npmjs.com/package/react) and [react-dom](https://www.npmjs.com/package/react-dom) | MIT | UI framework |
| [zustand](https://www.npmjs.com/package/zustand) | MIT | State management |
| [tailwindcss](https://www.npmjs.com/package/tailwindcss) | MIT | Styling |
| [lucide-react](https://www.npmjs.com/package/lucide-react) | ISC | Icons |
| [vite](https://www.npmjs.com/package/vite) | MIT | Build tooling |
| [@tauri-apps/api](https://www.npmjs.com/package/@tauri-apps/api) | Apache-2.0 / MIT | Tauri frontend API |

## Website

| Package | License | Purpose |
| --- | --- | --- |
| [vue](https://www.npmjs.com/package/vue) | MIT | UI framework |
| [pinia](https://www.npmjs.com/package/pinia) | MIT | State management |
| [tailwindcss](https://www.npmjs.com/package/tailwindcss) | MIT | Styling |
| [@lucide/vue](https://www.npmjs.com/package/@lucide/vue) | ISC | Icons |
| [vite](https://www.npmjs.com/package/vite) | MIT | Build tooling |

Gemacast itself is distributed under the
[GNU General Public License version 3 or later](LICENSE).

## Adapted source code

The predictive CPU/queue watchdog and Windows process CPU sampler in
`gemacast-core/src/stream/streamer/adaptive.rs` and
`gemacast-core/src/stream/streamer/cpu_sampler.rs` are adapted from
[MengBad/lan-audio](https://github.com/MengBad/lan-audio), licensed under MIT.

Copyright (c) 2025-2026 MengBad

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

## Prior art and design references (no code vendored)

AudioGo is a from-scratch Rust implementation. The following open-source
projects and specifications were read as design references; no source file from
them is vendored in this repository, but several mechanisms are adaptations of
their published algorithms, and they are credited here on purpose.

| Project | License | What was adapted |
| --- | --- | --- |
| [WebRTC / `neteq`](https://webrtc.googlesource.com/src/+/main/modules/audio_coding/neteq) | BSD-3-Clause | The adaptive jitter buffer as a whole: target-delay controller, WSOLA time stretching (`accelerate` / `preemptive_expand`), packet-loss concealment fade schedule, and the pitch-search geometry (`kMaxLag`-style 15 ms search range, 4 kHz correlation domain). `gemacast-core/src/jitter/` is an independent reimplementation of these ideas in Rust. |
| [audio-share (audio-share/mkckr0)](https://github.com/mkckr0/audio-share) | Apache-2.0 | Product-level behaviour, not code: persistent Android media session so a Bluetooth/assistant double-tap can resume playback after an arbitrary pause, and the notification quick-toggle pattern. |
| [AudioRelay](https://audiorelay.net/) | proprietary (behaviour only) | UX reference for low-latency presets and for showing which preset automatically resolved to. |
| [LAN Audio / AnPod and similar LAN streaming apps](https://github.com/search?q=lan+audio+stream) | various | Comparison baseline for latency/bitrate trade-offs in the preset table. |
| [Opus codec](https://opus-codec.org/) (via `audiopus_sys`) | BSD-3-Clause | Codec itself; AudioGo runs it in `Application::LowDelay` (CELT-only) mode to keep algorithmic delay minimal. |
| [Steamcommunity 302](https://github.com/steamcommunity/Steamcommunity_302) | (local dev tooling, not shipped) | Used only on the developer machine for network access during builds; not part of the product. |

If you believe a mechanism here is a closer copy than "adaptation" of the above,
open an issue and it will be re-attributed or rewritten.
