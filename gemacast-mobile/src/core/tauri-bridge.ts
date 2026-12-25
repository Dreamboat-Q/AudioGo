import { invoke } from '@tauri-apps/api/core';
import type {
  AudioSource,
  BitratePreset,
  JitterConfig,
  NetworkLinkPairInfo,
  ProcessInfo,
  StreamerCapabilities,
} from './types';

export function resolveBitrate(preset: BitratePreset, customKbps: number): number | null {
  if (preset === 'raw') return null;
  const kbps = preset === 'custom' ? customKbps : Number(preset);
  if (!Number.isInteger(kbps) || kbps < 6 || kbps > 512) {
    throw new Error('Bitrate must be a whole number from 6 to 512 Kbps');
  }
  return kbps * 1000;
}

export type ConnectArgs = {
  ip: string;
  deviceId: string;
  deviceName: string;
  /** Paired PC discovery identity, so the background service can follow DHCP IP changes. */
  streamerDeviceId?: string;
  streamerDeviceName?: string;
  exclusiveMode: boolean;
  jitterConfig: JitterConfig;
  bitratePreset: BitratePreset;
  customBitrateKbps: number;
};

export type DisconnectArgs = {
  ip: string;
  deviceId: string;
};

export type ActiveSessionSnapshot = {
  deviceId: string;
  targetIp: string | null;
  isPlaying: boolean;
  exclusiveMode: boolean;
  exclusiveGranted: boolean;
  bitrate: number | null;
  networkLink: string;
};

export type PlaybackArgs = {
  ip: string | null;
  deviceId: string;
  deviceName?: string;
};

export const tauriBridge = {
  checkForUpdate: () =>
    invoke<{ version: string; downloadUrl: string; sha256: string } | null>('check_for_update'),

  downloadUpdate: (args: { url: string; sha256: string }) =>
    invoke<string>('download_update', args),

  installApk: (args: { path: string }) => invoke('install_apk', args),

  cleanupStaleUpdates: () => invoke('cleanup_stale_updates'),

  connectToStreamer: (args: ConnectArgs) =>
    invoke('connect_to_streamer', {
      ip: args.ip,
      deviceId: args.deviceId,
      deviceName: args.deviceName,
      streamerDeviceId: args.streamerDeviceId,
      streamerDeviceName: args.streamerDeviceName,
      exclusiveMode: args.exclusiveMode,
      jitterConfig: args.jitterConfig,
      bitrate: resolveBitrate(args.bitratePreset, args.customBitrateKbps),
    }),

  disconnectFromStreamer: (args: DisconnectArgs) => invoke('disconnect_from_streamer', args),

  startAudioPlayback: (args: PlaybackArgs) => invoke<string | null>('start_audio_playback', args),

  stopAudioPlayback: (args: Omit<PlaybackArgs, 'deviceName'>) =>
    invoke('stop_audio_playback', args),

  syncNativePlaybackPaused: () => invoke('sync_native_playback_paused'),

  killPlayback: () => invoke('kill_playback'),

  notifyStreamingStopped: () => invoke('notify_streaming_stopped'),

  startListeningForStreamers: (args: { deviceId: string }) =>
    invoke('start_listening_for_streamers', args),

  stopListeningForStreamers: () => invoke('stop_listening_for_streamers'),

  getNetworkState: () =>
    invoke<{
      localIp: string;
      networkId: string;
      wifiAvailable: boolean;
    }>('get_network_state'),

  forgetPcIdentity: (pcId: string) => invoke('forget_pc_identity', { pcId }),

  getPairedPcIds: () => invoke<string[]>('get_paired_pc_ids'),

  getLocalIp: () => invoke<string>('get_local_ip'),

  getNetworkIdentifier: () => invoke<string>('get_network_identifier'),

  getConnectionStatus: () => invoke<boolean>('get_connection_status'),

  getAudioSources: (args: { ip: string }) =>
    invoke<[AudioSource[], StreamerCapabilities]>('get_audio_sources', args),

  changeAudioSource: (args: { ip: string; deviceId: string; source: AudioSource }) =>
    invoke('change_audio_source', args),

  getProcessList: (args: { ip: string }) => invoke<ProcessInfo[]>('get_process_list', args),

  updateJitterConfig: (args: { jitterConfig: JitterConfig }) =>
    invoke('update_jitter_config', args),

  changeAudioBitrate: (args: {
    ip: string;
    deviceId: string;
    bitrate: number | null;
    minBitrate: number | null;
  }) => invoke('change_audio_bitrate', args),

  probeStreamer: (args: { ip: string; deviceId: string }) =>
    invoke<{
      deviceId: string;
      streamerName: string;
      isOffline: boolean;
      deviceRegistered?: boolean | null;
    }>('probe_streamer', args),

  startLinkRecovery: (args: { ip: string; deviceId: string }) =>
    invoke('start_link_recovery', args),

  stopLinkRecovery: () => invoke('stop_link_recovery'),

  establishWebsocket: (args: { streamerIp: string; deviceId: string }) =>
    invoke('establish_websocket', args),

  setAudioGain: (args: { gainDb: number }) => invoke('set_audio_gain', args),

  setMatchPcVolume: (args: { enabled: boolean }) => invoke('set_match_pc_volume', args),
  applyPlaybackSettings: (args: { gainDb: number; matchPcVolume: boolean }) =>
    invoke('apply_playback_settings', {
      gainDb: args.gainDb,
      matchPcVolume: args.matchPcVolume,
    }),

  restartSession: (args: { exclusiveMode: boolean }) => invoke('restart_session', args),

  getNetworkLinkPair: () => invoke<NetworkLinkPairInfo | null>('get_network_link_pair'),

  /**
   * Re-measures the phone link and, in Auto, re-derives the jitter window.
   * Unlike `getNetworkLinkPair` this is not a cache read.
   */
  refreshNetworkLinkPair: () => invoke<NetworkLinkPairInfo | null>('refresh_network_link_pair'),

  checkExclusiveSupport: () => invoke<boolean>('check_exclusive_support'),

  /**
   * Live backend session (foreground service survived a WebView reload).
   * `null` when nothing is connected.
   */
  getActiveSession: () => invoke<ActiveSessionSnapshot | null>('get_active_session'),

  requestMicrophonePermission: () => invoke<string>('request_microphone_permission'),

  getMicrophoneCaptureState: () => invoke<MicrophoneCaptureState>('get_microphone_capture_state'),

  startMicrophoneCapture: (args: {
    host: string;
    port?: number;
    gainDb?: number;
    limiter?: boolean;
    noiseSuppression?: boolean;
    agc?: boolean;
    aec?: boolean;
    inputSource?: string;
    autoYield?: boolean;
    autoResume?: boolean;
    preferBluetoothMic?: boolean;
  }) => invoke('start_microphone_capture', args),

  stopMicrophoneCapture: () => invoke('stop_microphone_capture'),

  configureAutoMicrophone: (args: {
    enabled: boolean;
    pcId: string;
    host: string;
    port?: number;
    gainDb?: number;
    limiter?: boolean;
    noiseSuppression?: boolean;
    agc?: boolean;
    aec?: boolean;
    inputSource?: string;
    autoYield?: boolean;
    autoResume?: boolean;
    preferBluetoothMic?: boolean;
  }) => invoke<string>('configure_auto_microphone', { payload: JSON.stringify(args) }),
};

export type MicrophoneCaptureState = {
  permission: string;
  active: boolean;
  yielded: boolean;
  yieldReason: string | null;
  autoResume: boolean;
  peakDb: number;
  rmsDb: number;
  error: string | null;
  noiseSuppression: boolean;
  agc: boolean;
  aec: boolean;
  inputDeviceName: string;
  inputBluetooth: boolean;
  preferBluetoothMic: boolean;
  autoEnabled: boolean;
  autoArmed: boolean;
  autoDemand: boolean;
  autoStarted: boolean;
  autoSuppressed: boolean;
};
