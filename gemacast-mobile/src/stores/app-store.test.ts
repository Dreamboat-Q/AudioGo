import { describe, it, expect, beforeEach } from 'bun:test';
import { makeDeviceInfo, makeDiscoveredStreamer } from '../__tests__/setup';
import { useAppStore } from './app-store';
import { Status } from '../core/types';
import { GemaCastError, ErrorCode } from '../core/error';

beforeEach(() => {
  useAppStore.getState().init(makeDeviceInfo());
});

describe('app-store — initialization', () => {
  it('initializes with Idle status', () => {
    expect(useAppStore.getState().status).toBe(Status.Idle);
  });

  it('stores device info', () => {
    expect(useAppStore.getState().deviceInfo.deviceName).toBe('Test Phone');
    expect(useAppStore.getState().deviceInfo.ip).toBe('192.168.1.100');
  });

  it('starts with null connected streamer', () => {
    expect(useAppStore.getState().connectedStreamer).toBeNull();
  });
});

describe('app-store — PC output state', () => {
  it('stores PC level and mute state atomically', () => {
    useAppStore.getState().setPcOutputState(0.42, true);
    expect(useAppStore.getState().pcOutputVolume).toBe(0.42);
    expect(useAppStore.getState().pcOutputMuted).toBe(true);
  });

  it('treats legacy volume-only updates as unmuted', () => {
    useAppStore.getState().setPcOutputState(0.42, true);
    useAppStore.getState().setPcOutputVolume(0.42);
    expect(useAppStore.getState().pcOutputMuted).toBe(false);
  });
});

describe('app-store — status transitions', () => {
  it('transitions to Listening', () => {
    useAppStore.getState().setStatus(Status.Listening);
    expect(useAppStore.getState().status).toBe(Status.Listening);
  });

  it('transitions through Connecting → Connected', () => {
    useAppStore.getState().setStatus(Status.Connecting);
    expect(useAppStore.getState().status).toBe(Status.Connecting);
    useAppStore.getState().setStatus(Status.Connected);
    expect(useAppStore.getState().status).toBe(Status.Connected);
  });
});

describe('app-store — discovered streamers', () => {
  it('adds a new streamer', () => {
    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().updateDiscoveredStreamer(streamer);
    expect(useAppStore.getState().discoveredStreamers).toHaveLength(1);
    expect(useAppStore.getState().discoveredStreamers[0].deviceId).toBe(streamer.deviceId);
  });

  it('updates an existing streamer', () => {
    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().updateDiscoveredStreamer(streamer);
    const updated = { ...streamer, deviceName: 'New Name' };
    useAppStore.getState().updateDiscoveredStreamer(updated);
    expect(useAppStore.getState().discoveredStreamers).toHaveLength(1);
    expect(useAppStore.getState().discoveredStreamers[0].deviceName).toBe('New Name');
  });

  it('updates a known PC to its newly discovered DHCP address', () => {
    const saved = makeDiscoveredStreamer({ deviceId: 'pc-1', addr: '192.168.0.31:23556' });
    useAppStore.getState().patch({
      status: Status.Listening,
      lastConnectedStreamer: saved,
      isSuspended: false,
    });

    const fresh = { ...saved, addr: '192.168.0.86:23556' };
    const reconnectTarget = useAppStore.getState().updateDiscoveredStreamer(fresh);

    expect(reconnectTarget?.addr).toBe('192.168.0.86:23556');
    expect(useAppStore.getState().discoveredStreamers[0].addr).toBe('192.168.0.86:23556');
  });

  it('removes an offline streamer', () => {
    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().updateDiscoveredStreamer(streamer);
    useAppStore.getState().updateDiscoveredStreamer({ ...streamer, isOffline: true });
    expect(useAppStore.getState().discoveredStreamers).toHaveLength(0);
  });

  it('clears connected streamer when it goes offline', () => {
    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().setConnectedStreamer(streamer);
    useAppStore.getState().updateDiscoveredStreamer(streamer);
    useAppStore.getState().updateDiscoveredStreamer({ ...streamer, isOffline: true });
    expect(useAppStore.getState().connectedStreamer).toBeNull();
    expect(useAppStore.getState().status).toBe(Status.Listening);
  });

  it('returns auto-reconnect target when last connected streamer reappears', () => {
    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().patch({
      status: Status.Listening,
      lastConnectedStreamer: streamer,
      isSuspended: false,
    });
    const result = useAppStore.getState().updateDiscoveredStreamer(streamer);
    expect(result?.deviceId).toBe(streamer.deviceId);
  });

  it('does not auto-reconnect when suspended', () => {
    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().patch({
      status: Status.Listening,
      lastConnectedStreamer: streamer,
      isSuspended: true,
    });
    const result = useAppStore.getState().updateDiscoveredStreamer(streamer);
    expect(result).toBeNull();
  });

  it('does not auto-reconnect when the toggle is off', () => {
    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().patch({
      status: Status.Listening,
      lastConnectedStreamer: streamer,
      isSuspended: false,
      settings: { ...useAppStore.getState().settings, autoReconnect: false },
    });
    const result = useAppStore.getState().updateDiscoveredStreamer(streamer);
    expect(result).toBeNull();
  });

  it('does not auto-reconnect after an explicit disconnect cleared the target', () => {
    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().patch({
      status: Status.Listening,
      lastConnectedStreamer: null,
      isSuspended: false,
    });
    const result = useAppStore.getState().updateDiscoveredStreamer(streamer);
    expect(result).toBeNull();
  });
});

describe('app-store — error handling', () => {
  it('displays a GemaCastError', () => {
    const error = GemaCastError.streamerTimeout();
    useAppStore.getState().displayError(error);
    expect(useAppStore.getState().error?.code).toBe(ErrorCode.NETWORK_STREAMER_TIMEOUT);
  });

  it('displays a string error by wrapping it', () => {
    useAppStore.getState().displayError('something broke');
    expect(useAppStore.getState().error).toBeInstanceOf(GemaCastError);
    expect(useAppStore.getState().error?.code).toBe(ErrorCode.UNKNOWN_ERROR);
  });

  it('dismisses error', () => {
    useAppStore.getState().displayError(GemaCastError.streamerTimeout());
    useAppStore.getState().dismissError();
    expect(useAppStore.getState().error).toBeNull();
  });
});

describe('app-store — metrics', () => {
  it('updates metrics by patch', () => {
    useAppStore.getState().updateMetrics({ bufferMs: 50, jitterMs: 4, outputBufferMs: 9 });
    const { metrics } = useAppStore.getState();
    expect(metrics.bufferMs).toBe(50);
    expect(metrics.jitterMs).toBe(4);
    expect(metrics.outputBufferMs).toBe(9);
  });

  it('merges successive metric patches', () => {
    useAppStore.getState().updateMetrics({ bufferMs: 50 });
    useAppStore.getState().updateMetrics({ networkRttMs: 18, outputBufferMs: 6 });
    const { metrics } = useAppStore.getState();
    expect(metrics.bufferMs).toBe(50);
    expect(metrics.networkRttMs).toBe(18);
    expect(metrics.outputBufferMs).toBe(6);
  });

  it('resets metrics', () => {
    useAppStore.getState().updateMetrics({ bufferMs: 50, networkRttMs: 18, jitterMs: 4 });
    useAppStore.getState().resetMetrics();
    const { metrics } = useAppStore.getState();
    expect(metrics.bufferMs).toBeNull();
    expect(metrics.networkRttMs).toBeNull();
    expect(metrics.jitterMs).toBeNull();
    expect(metrics.outputBufferMs).toBeNull();
  });
});

describe('app-store — settings', () => {
  it('updates settings and persists', () => {
    useAppStore.getState().updateSettings({ bitratePreset: '256' });
    expect(useAppStore.getState().settings.bitratePreset).toBe('256');
    const saved = JSON.parse(localStorage.getItem('gemacast_settings')!);
    expect(saved.bitratePreset).toBe('256');
  });
});
