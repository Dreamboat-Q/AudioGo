import type { AppSettings, DiscoveredStreamer, JitterConfig, SavedPreset } from './types';
import { JITTER_PRESETS } from './presets';

const LS_LAST_STREAMER = 'gemacast_last_streamer';
const LS_SETTINGS = 'gemacast_settings';
const LS_DEVICE_ID = 'gemacast_device_id';
const LS_PC_NAMES = 'gemacast_pc_names';
const LS_VOLUME_CALIBRATION = 'gemacast_volume_calibration';
const VOLUME_CALIBRATION_VERSION = '3';

/**
 * Cap on the remembered-name cache. Bounded because every manually-entered IP
 * also lands here, and the map is otherwise append-only for the life of the
 * install. Oldest insertions are evicted first.
 */
const MAX_REMEMBERED_PC_NAMES = 64;

/** Playback gain limits, mirrored by the Rust side (commands.rs). */
export const MIN_GAIN_DB = -20;
export const MAX_GAIN_DB = 20;

const DEFAULT_AUTO_CONFIG = JITTER_PRESETS.find((p) => p.id === 'auto')!.config!;

export const DEFAULT_SETTINGS: AppSettings = {
  theme: 'dark',
  // Exclusive mode and keep-screen-on were removed in 1.2.0: the former was
  // inaudible in practice, the latter was pointless for a screen-off use case.
  exclusiveMode: false,
  keepScreenOn: false,
  autoReconnect: true,
  microphoneAutoStart: true,
  bufferPreset: 'auto',
  customJitterConfig: DEFAULT_AUTO_CONFIG,
  savedPresets: [],
  bitratePreset: '128',
  customBitrateKbps: 128,
  // Quality floor in Kbps (0 = no floor). Sent to the PC so its adaptive
  // encoder never drops below this under CPU pressure.
  minBitrateKbps: 0,
  gainDb: 0,
  // PC and phone volume must stay mutually influential (stacking like
  // audio-share). The PC already levels its loopback capture with
  // AutoMakeupGain; the phone multiplies its gain by the Windows volume
  // normalized to a 33% reference (see VolumeMix::effective), so PC 30–35% +
  // phone 3 steps + 0 dB lands on the calibrated loudness while moving the PC
  // slider up/down still raises/lowers the phone and glasses.
  matchPcVolume: true,
};

function sanitizeJitterConfig(value: unknown, fallback: JitterConfig): JitterConfig {
  if (!value || typeof value !== 'object') return { ...fallback };
  const config = value as Partial<JitterConfig>;
  const staticTargetMs = config.staticTargetMs;
  if (
    staticTargetMs != null &&
    (!Number.isInteger(staticTargetMs) || staticTargetMs < 0 || staticTargetMs > 5000)
  ) {
    return { ...fallback };
  }
  return { ...fallback, ...config };
}

function sanitizeSettings(value: unknown): AppSettings {
  if (!value || typeof value !== 'object') return { ...DEFAULT_SETTINGS };
  const incoming = value as Partial<AppSettings>;
  const customBitrateKbps =
    Number.isInteger(incoming.customBitrateKbps) &&
    incoming.customBitrateKbps! >= 6 &&
    incoming.customBitrateKbps! <= 512
      ? incoming.customBitrateKbps!
      : DEFAULT_SETTINGS.customBitrateKbps;
  const minBitrateKbps =
    Number.isInteger(incoming.minBitrateKbps) &&
    incoming.minBitrateKbps! >= 0 &&
    incoming.minBitrateKbps! <= 512
      ? incoming.minBitrateKbps!
      : DEFAULT_SETTINGS.minBitrateKbps;
  const gainDb =
    typeof incoming.gainDb === 'number' && Number.isFinite(incoming.gainDb)
      ? Math.min(MAX_GAIN_DB, Math.max(MIN_GAIN_DB, incoming.gainDb))
      : DEFAULT_SETTINGS.gainDb;
  // Hard-forced on: PC volume and phone/glasses volume must keep affecting each
  // other. The Windows level is normalized around the 33% calibration anchor in
  // Rust so it scales the stream proportionally like audio-share instead of
  // applying a raw second attenuation on top of AutoMakeupGain.
  const matchPcVolume = true;
  const savedPresets = Array.isArray(incoming.savedPresets)
    ? incoming.savedPresets
        .filter((preset): preset is SavedPreset => Boolean(preset?.name && preset.config))
        .map((preset) => ({
          ...preset,
          config: sanitizeJitterConfig(preset.config, DEFAULT_AUTO_CONFIG),
        }))
    : [];
  const normalizedIncoming = { ...incoming };
  delete (normalizedIncoming as Partial<AppSettings> & { mode?: unknown }).mode;
  return {
    ...DEFAULT_SETTINGS,
    ...normalizedIncoming,
    // Hard-forced: the settings no longer exist in the UI, so a value left over
    // from an older install must not keep exclusive mode / screen wake active.
    exclusiveMode: false,
    keepScreenOn: false,
    microphoneAutoStart:
      typeof incoming.microphoneAutoStart === 'boolean'
        ? incoming.microphoneAutoStart
        : DEFAULT_SETTINGS.microphoneAutoStart,
    customBitrateKbps,
    minBitrateKbps,
    gainDb,
    matchPcVolume,
    customJitterConfig: sanitizeJitterConfig(incoming.customJitterConfig, DEFAULT_AUTO_CONFIG),
    savedPresets,
  };
}

export function loadLastStreamer(): DiscoveredStreamer | null {
  try {
    const raw = localStorage.getItem(LS_LAST_STREAMER);
    return raw ? (JSON.parse(raw) as DiscoveredStreamer) : null;
  } catch {
    return null;
  }
}

export function saveLastStreamer(streamer: DiscoveredStreamer | null) {
  if (streamer) {
    localStorage.setItem(LS_LAST_STREAMER, JSON.stringify(streamer));
  } else {
    localStorage.removeItem(LS_LAST_STREAMER);
  }
}

export function loadSettings(): AppSettings {
  try {
    localStorage.removeItem('gemacast_last_mode');
    const raw = localStorage.getItem(LS_SETTINGS);
    if (raw) {
      const parsed = JSON.parse(raw);
      // Earlier builds calibrated the manual gain slider with a raw PC-volume
      // multiplier. The PC capture side now runs AutoMakeupGain and the phone
      // uses a reference-normalized PC multiplier, so reset the slider to 0 dB
      // once on the first load to land on the "phone 3 steps + ~22 dB equivalent
      // at PC 30–35%" level without carrying an old +10/+24 dB offset.
      const needsCalibration =
        localStorage.getItem(LS_VOLUME_CALIBRATION) !== VOLUME_CALIBRATION_VERSION;
      const migrated =
        needsCalibration && parsed && typeof parsed === 'object'
          ? { ...(parsed as Partial<AppSettings>), gainDb: 0 }
          : parsed;
      const settings = sanitizeSettings(migrated);
      if (needsCalibration) {
        localStorage.setItem(LS_SETTINGS, JSON.stringify(settings));
        localStorage.setItem(LS_VOLUME_CALIBRATION, VOLUME_CALIBRATION_VERSION);
      }
      return settings;
    }
    localStorage.setItem(LS_VOLUME_CALIBRATION, VOLUME_CALIBRATION_VERSION);
  } catch {
    // Ignore JSON parse errors
  }
  return DEFAULT_SETTINGS;
}

function readPcNames(): Record<string, string> {
  try {
    const raw = localStorage.getItem(LS_PC_NAMES);
    if (!raw) return {};
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return {};
    const entries = Object.entries(parsed as Record<string, unknown>).filter(
      (entry): entry is [string, string] => typeof entry[1] === 'string' && entry[1].length > 0,
    );
    return Object.fromEntries(entries);
  } catch {
    return {};
  }
}

export function loadPcNames(): Record<string, string> {
  return readPcNames();
}

/**
 * Cache one PC's display name. No-ops when the name carries no information
 * (empty, or identical to the id we would fall back to anyway), so a streamer
 * discovered without a name cannot overwrite a good cached one.
 */
export function rememberPcName(deviceId: string, deviceName: string) {
  if (!deviceId || !deviceName || deviceName === deviceId) return;

  const names = readPcNames();
  if (names[deviceId] === deviceName) return;

  // Re-insert last so eviction below drops the least recently written.
  delete names[deviceId];
  names[deviceId] = deviceName;

  const keys = Object.keys(names);
  const pruned =
    keys.length > MAX_REMEMBERED_PC_NAMES
      ? Object.fromEntries(
          keys.slice(keys.length - MAX_REMEMBERED_PC_NAMES).map((k) => [k, names[k]]),
        )
      : names;

  try {
    localStorage.setItem(LS_PC_NAMES, JSON.stringify(pruned));
  } catch {
    // A full quota must not break a connection.
  }
}

/** Drop a cached name — paired with forgetting the PC's identity natively. */
export function forgetPcName(deviceId: string) {
  const names = readPcNames();
  if (!(deviceId in names)) return;
  delete names[deviceId];
  try {
    localStorage.setItem(LS_PC_NAMES, JSON.stringify(names));
  } catch {
    // Ignore quota errors.
  }
}

export function saveSettings(settings: AppSettings) {
  localStorage.setItem(LS_SETTINGS, JSON.stringify(settings));
  localStorage.setItem(LS_VOLUME_CALIBRATION, VOLUME_CALIBRATION_VERSION);
}

export function generateUuid(): string {
  if (typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const arr = new Uint8Array(1);
    const r = crypto.getRandomValues
      ? (crypto.getRandomValues(arr), arr[0] % 16)
      : (Math.random() * 16) | 0;
    const v = c === 'x' ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

export function getOrCreateDeviceId(): string {
  let deviceId = localStorage.getItem(LS_DEVICE_ID);
  if (!deviceId) {
    deviceId = generateUuid();
    localStorage.setItem(LS_DEVICE_ID, deviceId);
  }
  return deviceId;
}
