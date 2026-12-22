# Phone microphone to Windows

Audio-Go can send the Android phone's built-in microphone to a Windows application through a virtual audio cable.

## Windows prerequisite

Install **VB-Audio Virtual Cable** from the vendor's official page:

https://vb-audio.com/Cable/

After installation, configure the virtual cable playback endpoint:

- Playback device: **CABLE Input (VB-Audio Virtual Cable)**
- Default format: **48,000 Hz, 2 channel**
- Recording device exposed to applications: **CABLE Output (VB-Audio Virtual Cable)**

In Discord, games, meeting software, or other Windows applications, select **CABLE Output** as the microphone/input device. Audio-Go renders the received phone microphone signal into **CABLE Input**.

Audio-Go does not install or bundle the third-party virtual audio driver. The driver has its own installer, signing, and licensing terms.

## Start and stop

1. Start Audio-Go on Windows (the reverse microphone listener starts even when no PC-to-phone stream is active).
2. Pair/connect the Android app to that PC once so it learns the PC address; the Phone microphone card then stays available even while playback is stopped.
3. In the Android home screen, open **Microphone processing**, set the input options, then tap **Start mic** and grant Android's microphone permission.
4. Select **CABLE Output** as the microphone in the Windows application.
5. Tap **Stop mic** when finished. The microphone direction is independent from PC-to-phone playback; pausing playback leaves it running, while an explicit Disconnect / Stop service releases it immediately.

The PC listens for the reverse microphone stream on TCP port **17878**. If Windows Firewall asks whether Audio-Go may accept connections on a private network, allow it only for the trusted local network. Do not expose this port to public networks.

## Audio format and processing

- Capture: 48 kHz, mono, PCM16.
- Frame duration: 20 ms (960 samples).
- Transport: TCP with `TCP_NODELAY`, fixed-size 1,920-byte frames.
- Windows render: stereo, 48 kHz into CABLE Input.
- Input gain: -12 to +20 dB, applied before PCM16 transport.
- Limiter: optional frame-peak limiter with a smoothed release.
- Android effects: optional NoiseSuppressor, AutomaticGainControl, and AcousticEchoCanceler when the device exposes them.
- Input source: MIC, VOICE_COMMUNICATION, VOICE_RECOGNITION, CAMCORDER, or UNPROCESSED; actual support/routing depends on the Android device.
- Peak and RMS levels are reported in the Android UI.

The output queue is bounded to approximately 60 ms. If the virtual device cannot consume audio quickly enough, newest frames are dropped rather than allowing latency to grow without limit.

## Local app priority (auto-yield / auto-resume)

- **Yield when a local app uses the microphone**: on Android 10+, AudioGo registers `AudioManager.registerAudioRecordingCallback` and checks `AudioRecordingConfiguration.isClientSilenced()`, with periodic polling as a fallback. When a call, voice message, recorder or other local app takes the microphone, AudioGo immediately stops reading, releases `AudioRecord` and closes the TCP link instead of forwarding muted frames.
- **Auto-resume after the local app finishes**: independent setting from auto-yield. When enabled, AudioGo probes again about every 1.2 s and resumes once the microphone is free. When disabled, the UI shows **Yielded to a phone app** with a **Resume now** button.
- Recovery latency and whether an OEM reports `isClientSilenced` reliably in every scenario depend on the device/vendor; telephony/VoIP call mode (`MODE_IN_CALL` / `MODE_IN_COMMUNICATION`) is also treated as busy.

## Security and current limitations

The reverse microphone listener currently accepts a TCP connection on all PC network interfaces and does not yet authenticate or encrypt the audio stream. Use it only on a trusted private LAN, keep the Windows Firewall rule scoped to Private networks, and never forward port 17878 from a router or expose it to the internet.

Noise suppression, AGC, and AEC are Android platform effects, not universal software DSP implementations. Android may report an effect unavailable, and an effect being enabled does not guarantee effective processing on every device or audio route. AEC effectiveness in particular depends on the device's reference signal and routing.

The Windows side requires VB-Audio Virtual Cable's **CABLE Input** playback endpoint at 48 kHz stereo; if it is missing or configured differently, the PC logs a warning and the phone keeps retrying. Audio-Go never changes the Windows default output device.
