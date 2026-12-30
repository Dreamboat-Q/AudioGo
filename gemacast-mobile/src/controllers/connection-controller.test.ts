import { describe, it, expect, beforeEach } from 'bun:test';
import {
  setupInvokeMock,
  invokeCalls,
  makeDeviceInfo,
  makeDiscoveredStreamer,
} from '../__tests__/setup';
import { useAppStore } from '../stores/app-store';
import { Status } from '../core/types';
import {
  connectionController,
  getPairingDecisionWarning,
  isTerminalConnectError,
} from './connection-controller';
import { ErrorCode } from '../core/error';
import { manualConnectionController } from './manual-connection-controller';

const connectToStreamer = connectionController.connect.bind(connectionController);
const disconnect = connectionController.disconnect.bind(connectionController);
const handleStreamerTimeout = connectionController.streamerTimedOut.bind(connectionController);
const handleForceDisconnect = connectionController.forceDisconnect.bind(connectionController);
const handleLinkLost = connectionController.linkLost.bind(connectionController);
const handleLinkRecovered = connectionController.linkRecovered.bind(connectionController);
const changeAudioSource = connectionController.changeAudioSource.bind(connectionController);
const reconnectOnAppOpen = connectionController.reconnectOnAppOpen.bind(connectionController);
const reconnectFromTile = connectionController.reconnectFromTile.bind(connectionController);

beforeEach(() => {
  localStorage.clear();
  setupInvokeMock({
    connect_to_streamer: undefined,
    disconnect_from_streamer: undefined,
    kill_playback: undefined,
    enter_pc_reconnect: undefined,
    notify_streaming_stopped: undefined,
    get_audio_sources: [[], { supportsProcessCapture: false }],
    get_process_list: [],
    probe_streamer: undefined,
    establish_websocket: undefined,
    change_audio_source: undefined,
    start_link_recovery: undefined,
    stop_link_recovery: undefined,
    apply_playback_settings: undefined,
  });
  useAppStore.getState().init(makeDeviceInfo());
  useAppStore.getState().setStatus(Status.Listening);
});

function setupPairedProbe(deviceId: string) {
  setupInvokeMock({
    connect_to_streamer: undefined,
    disconnect_from_streamer: undefined,
    kill_playback: undefined,
    enter_pc_reconnect: undefined,
    notify_streaming_stopped: undefined,
    get_audio_sources: [[], { supportsProcessCapture: false }],
    get_process_list: [],
    get_paired_pc_ids: [deviceId],
    probe_streamer: {
      deviceId,
      streamerName: 'Desktop PC',
      isOffline: false,
      deviceRegistered: true,
    },
    establish_websocket: undefined,
    apply_playback_settings: undefined,
  });
}

describe('connectToStreamer', () => {
  it('classifies pairing decisions as terminal', () => {
    expect(isTerminalConnectError('streamer rejected the request (pairing_rejected)')).toBe(true);
    expect(isTerminalConnectError(new Error('HTTP request failed'))).toBe(false);
  });

  it('maps pairing decisions to concise warnings', () => {
    expect(getPairingDecisionWarning('streamer rejected the request (pairing_rejected)')).toBe(
      '电脑端已拒绝配对请求',
    );
    expect(getPairingDecisionWarning(new Error('pairing was cancelled on the phone'))).toBe(
      '手机端已取消配对',
    );
    expect(getPairingDecisionWarning('HTTP request failed')).toBeNull();
  });

  it('transitions through Connecting → Connected on success', async () => {
    const streamer = makeDiscoveredStreamer();
    const result = await connectToStreamer(streamer);
    expect(result.ok).toBe(true);
    expect(useAppStore.getState().status).toBe(Status.Connected);
    expect(useAppStore.getState().connectedStreamer?.deviceId).toBe(streamer.deviceId);
    expect(useAppStore.getState().isLoading).toBe(false);
  });

  it('invokes connect_to_streamer with the LAN address without a mode selector', async () => {
    await connectToStreamer(makeDiscoveredStreamer({ addr: '10.0.0.1:9000' }));
    const call = invokeCalls.find((c) => c.cmd === 'connect_to_streamer');
    expect(call).toBeTruthy();
    expect((call?.args as Record<string, unknown>).ip).toBe('10.0.0.1');
    expect((call?.args as Record<string, unknown>).mode).toBeUndefined();
  });

  it('restores persisted gain and PC-volume matching after every connection', async () => {
    useAppStore.getState().updateSettings({ gainDb: -6, matchPcVolume: true });

    const result = await connectToStreamer(makeDiscoveredStreamer());

    expect(result.ok).toBe(true);
    const call = invokeCalls.find((c) => c.cmd === 'apply_playback_settings');
    expect(call?.args).toEqual({ gainDb: -6, matchPcVolume: true });
    const connectIndex = invokeCalls.findIndex((c) => c.cmd === 'connect_to_streamer');
    const settingsIndex = invokeCalls.findIndex((c) => c.cmd === 'apply_playback_settings');
    expect(settingsIndex).toBeGreaterThanOrEqual(0);
    expect(settingsIndex).toBeLessThan(connectIndex);
  });

  it('restores unity gain and matching-off after settings changed while disconnected', async () => {
    useAppStore.getState().updateSettings({ gainDb: 0, matchPcVolume: false });

    const result = await connectToStreamer(makeDiscoveredStreamer());

    expect(result.ok).toBe(true);
    const call = invokeCalls.find((c) => c.cmd === 'apply_playback_settings');
    expect(call?.args).toEqual({ gainDb: 0, matchPcVolume: false });
  });

  it('saves lastConnectedStreamer on connect', async () => {
    const streamer = makeDiscoveredStreamer();
    await connectToStreamer(streamer);
    expect(useAppStore.getState().lastConnectedStreamer?.deviceId).toBe(streamer.deviceId);
  });

  it('does not start playback when persisted volume settings cannot be restored', async () => {
    setupInvokeMock({
      apply_playback_settings: () => {
        throw new Error('volume state unavailable');
      },
    });

    const result = await connectToStreamer(makeDiscoveredStreamer());

    expect(result.ok).toBe(false);
    expect(invokeCalls.find((c) => c.cmd === 'apply_playback_settings')).toBeDefined();
    expect(invokeCalls.find((c) => c.cmd === 'connect_to_streamer')).toBeUndefined();
    expect(useAppStore.getState().status).toBe(Status.Listening);
  });

  it('returns err and reverts to Listening on IPC failure', async () => {
    setupInvokeMock({
      connect_to_streamer: () => {
        throw new Error('refused');
      },
    });
    const result = await connectToStreamer(makeDiscoveredStreamer());
    expect(result.ok).toBe(false);
    expect(useAppStore.getState().status).toBe(Status.Listening);
    expect(useAppStore.getState().error).not.toBeNull();
  });

  it('does not retry a rejected LAN pairing', async () => {
    let attempts = 0;
    setupInvokeMock({
      connect_to_streamer: () => {
        attempts += 1;
        throw new Error('streamer rejected the request (pairing_rejected)');
      },
    });

    await connectToStreamer(makeDiscoveredStreamer());

    expect(attempts).toBe(1);
  });

  it('stores the PC pairing rejection as an error', async () => {
    setupInvokeMock({
      connect_to_streamer: () => {
        throw new Error('streamer rejected the request (pairing_rejected)');
      },
    });

    const result = await connectToStreamer(makeDiscoveredStreamer());

    expect(result.ok).toBe(false);
    expect(useAppStore.getState().error?.userMessage).toBe('电脑端已拒绝配对请求');
  });

  it('stores phone-side pairing cancellation as an error', async () => {
    setupInvokeMock({
      connect_to_streamer: () => {
        throw new Error('PC identity confirmation was cancelled on the phone');
      },
    });

    const result = await connectToStreamer(makeDiscoveredStreamer());

    expect(result.ok).toBe(false);
    expect(useAppStore.getState().error?.userMessage).toBe('手机端已取消配对');
  });

  it('resets reconnectAttempts to 0 on connect', async () => {
    useAppStore.getState().patch({ reconnectAttempts: 3 });
    await connectToStreamer(makeDiscoveredStreamer());
    expect(useAppStore.getState().reconnectAttempts).toBe(0);
  });
});

describe('disconnect', () => {
  it('transitions to Listening and clears connectedStreamer', async () => {
    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().patch({
      connectedStreamer: streamer,
      status: Status.Connected,
    });
    const result = await disconnect();
    expect(result.ok).toBe(true);
    expect(useAppStore.getState().connectedStreamer).toBeNull();
    expect(useAppStore.getState().status).toBe(Status.Listening);
  });

  it('invokes disconnect_from_streamer IPC', async () => {
    useAppStore.getState().patch({
      connectedStreamer: makeDiscoveredStreamer({ addr: '10.0.0.2:9000' }),
      status: Status.Connected,
    });
    await disconnect();
    expect(invokeCalls.some((c) => c.cmd === 'disconnect_from_streamer')).toBe(true);
  });

  it('still succeeds when no streamer is connected', async () => {
    const result = await disconnect();
    expect(result.ok).toBe(true);
  });

  it('resets metrics to all-null', async () => {
    useAppStore.getState().patch({
      connectedStreamer: makeDiscoveredStreamer(),
      status: Status.Connected,
    });
    useAppStore.getState().updateMetrics({ bufferMs: 10, networkRttMs: 12, jitterMs: 5 });
    await disconnect();
    const { metrics } = useAppStore.getState();
    expect(metrics.bufferMs).toBeNull();
    expect(metrics.networkRttMs).toBeNull();
    expect(metrics.jitterMs).toBeNull();
  });

  function disconnectWithPresenceMidFlight(streamer: ReturnType<typeof makeDiscoveredStreamer>) {
    const seen: Array<unknown> = [];
    setupInvokeMock({
      disconnect_from_streamer: () => {
        seen.push(useAppStore.getState().updateDiscoveredStreamer(streamer));
        return undefined;
      },
      kill_playback: undefined,
      notify_streaming_stopped: undefined,
      get_audio_sources: [[], { supportsProcessCapture: false }],
      get_process_list: [],
    });
    return seen;
  }

  it('does not auto-reconnect when a presence packet lands mid-disconnect', async () => {
    const streamer = makeDiscoveredStreamer({ deviceId: 'pc-1' });
    useAppStore.getState().patch({
      connectedStreamer: streamer,
      lastConnectedStreamer: streamer,
      status: Status.Connected,
      isSuspended: false,
    });

    const targets = disconnectWithPresenceMidFlight(streamer);
    await disconnect(true);

    expect(targets).toHaveLength(1);
    expect(targets[0]).toBeNull();
    expect(useAppStore.getState().lastConnectedStreamer).toBeNull();
    expect(useAppStore.getState().status).toBe(Status.Listening);
  });

  it('does not auto-reconnect a suspended session when a presence packet lands mid-disconnect', async () => {
    const streamer = makeDiscoveredStreamer({ deviceId: 'pc-1' });
    useAppStore.getState().patch({
      connectedStreamer: streamer,
      lastConnectedStreamer: streamer,
      status: Status.Connected,
      isSuspended: false,
    });

    const targets = disconnectWithPresenceMidFlight(streamer);
    // forgetStreamer=false keeps the streamer on purpose, so `isSuspended` is the
    // only thing holding the gate shut — it has to be set before the await too.
    await disconnect(false);

    expect(targets).toHaveLength(1);
    expect(targets[0]).toBeNull();
    expect(useAppStore.getState().lastConnectedStreamer?.deviceId).toBe(streamer.deviceId);
    expect(useAppStore.getState().isSuspended).toBe(true);
  });

  it('still auto-reconnects a genuine link drop, which the gate exists for', () => {
    const streamer = makeDiscoveredStreamer({ deviceId: 'pc-1' });
    useAppStore.getState().patch({
      connectedStreamer: null,
      lastConnectedStreamer: streamer,
      status: Status.Listening,
      isSuspended: false,
    });

    expect(useAppStore.getState().updateDiscoveredStreamer(streamer)).toMatchObject({
      deviceId: 'pc-1',
    });
  });
});

describe('reconnectOnAppOpen', () => {
  const WIFI_AVAILABLE = true;

  function mockBridge(wifiAvailable: boolean, pairedIds = ['pc-1']) {
    setupInvokeMock({
      get_connection_status: wifiAvailable,
      connect_to_streamer: undefined,
      disconnect_from_streamer: undefined,
      establish_websocket: undefined,
      kill_playback: undefined,
      notify_streaming_stopped: undefined,
      get_audio_sources: [[], { supportsProcessCapture: false }],
      get_process_list: [],
      get_paired_pc_ids: pairedIds,
      probe_streamer: {
        deviceId: 'pc-1',
        streamerName: 'Desktop PC',
        isOffline: false,
        deviceRegistered: true,
      },
    });
  }

  async function connectThenDisconnect(streamer: ReturnType<typeof makeDiscoveredStreamer>) {
    useAppStore.getState().setDiscoveredStreamers([streamer]);
    await connectToStreamer(streamer);
    await disconnect(true);
  }

  it('does nothing when no PC has ever been connected', async () => {
    mockBridge(WIFI_AVAILABLE, []);
    useAppStore.getState().setDiscoveredStreamers([makeDiscoveredStreamer({ deviceId: 'pc-1' })]);

    await reconnectOnAppOpen();

    expect(invokeCalls.some((c) => c.cmd === 'connect_to_streamer')).toBe(false);
    expect(useAppStore.getState().lastConnectedStreamer).toBeNull();
  });

  it('reconnects to an already-paired PC even without a saved last PC', async () => {
    mockBridge(WIFI_AVAILABLE);
    const streamer = makeDiscoveredStreamer({ deviceId: 'pc-1' });
    useAppStore.getState().setDiscoveredStreamers([streamer]);

    await reconnectOnAppOpen();

    expect(useAppStore.getState().status).toBe(Status.Connected);
    expect(useAppStore.getState().connectedStreamer?.deviceId).toBe('pc-1');
  });

  it('reconnects to the saved PC after an explicit disconnect and reopen', async () => {
    const streamer = makeDiscoveredStreamer({ deviceId: 'pc-1' });
    mockBridge(WIFI_AVAILABLE);
    await connectThenDisconnect(streamer);
    expect(useAppStore.getState().lastConnectedStreamer).toBeNull();

    mockBridge(WIFI_AVAILABLE);
    await reconnectOnAppOpen();

    expect(useAppStore.getState().status).toBe(Status.Connected);
    expect(useAppStore.getState().connectedStreamer?.deviceId).toBe('pc-1');
  });

  it('does not reconnect when Wi-Fi/LAN is unavailable', async () => {
    const streamer = makeDiscoveredStreamer({ deviceId: 'pc-1' });
    mockBridge(WIFI_AVAILABLE);
    await connectThenDisconnect(streamer);

    mockBridge(false);
    await reconnectOnAppOpen();

    expect(invokeCalls.some((c) => c.cmd === 'connect_to_streamer')).toBe(false);
    expect(useAppStore.getState().status).toBe(Status.Listening);
  });

  it('does nothing when the toggle is off', async () => {
    const streamer = makeDiscoveredStreamer({ deviceId: 'pc-1' });
    mockBridge(WIFI_AVAILABLE);
    await connectThenDisconnect(streamer);
    useAppStore.getState().updateSettings({ autoReconnect: false });

    mockBridge(WIFI_AVAILABLE);
    await reconnectOnAppOpen();

    expect(invokeCalls.some((c) => c.cmd === 'connect_to_streamer')).toBe(false);
    expect(useAppStore.getState().lastConnectedStreamer).toBeNull();
  });

  it('does nothing while a session is live', async () => {
    const streamer = makeDiscoveredStreamer({ deviceId: 'pc-1' });
    mockBridge(WIFI_AVAILABLE);
    useAppStore.getState().setDiscoveredStreamers([streamer]);
    await connectToStreamer(streamer);

    mockBridge(WIFI_AVAILABLE);
    await reconnectOnAppOpen();

    expect(invokeCalls.some((c) => c.cmd === 'connect_to_streamer')).toBe(false);
  });

  it('adopts a live backend session instead of reconnecting after a WebView reload', async () => {
    setupInvokeMock({
      get_connection_status: WIFI_AVAILABLE,
      get_active_session: {
        deviceId: 'pc-1',
        targetIp: '192.168.1.10',
        isPlaying: true,
        exclusiveMode: false,
        exclusiveGranted: false,
        bitrate: null,
        networkLink: 'WiFi 5 GHz',
      },
      get_network_link_pair: null,
      get_audio_sources: [[], { supportsProcessCapture: false }],
      get_process_list: [],
      connect_to_streamer: undefined,
      kill_playback: undefined,
    });
    // Fresh page state after the WebView was recreated (lock screen).
    useAppStore.getState().init(makeDeviceInfo());

    await reconnectOnAppOpen();

    const state = useAppStore.getState();
    expect(state.status).toBe(Status.Playing);
    expect(state.connectedStreamer?.deviceId).toBe('pc-1');
    expect(state.connectedStreamer?.addr.split(':')[0]).toBe('192.168.1.10');
    expect(invokeCalls.some((c) => c.cmd === 'connect_to_streamer')).toBe(false);
    expect(invokeCalls.some((c) => c.cmd === 'kill_playback')).toBe(false);
  });
  it('adopts a paused backend session as Paused so a notification tap can resume it', async () => {
    setupInvokeMock({
      get_connection_status: WIFI_AVAILABLE,
      get_active_session: {
        deviceId: 'pc-1',
        targetIp: '192.168.1.10',
        isPlaying: false,
        exclusiveMode: false,
        exclusiveGranted: false,
        bitrate: null,
        networkLink: 'WiFi 5 GHz',
      },
      get_network_link_pair: null,
      get_audio_sources: [[], { supportsProcessCapture: false }],
      get_process_list: [],
      start_audio_playback: '192.168.1.10',
      connect_to_streamer: undefined,
      kill_playback: undefined,
    });
    useAppStore.getState().init(makeDeviceInfo());

    await reconnectOnAppOpen();

    const state = useAppStore.getState();
    expect(state.status).toBe(Status.Paused);
    expect(state.connectedStreamer?.deviceId).toBe('pc-1');

    await reconnectFromTile();

    expect(invokeCalls.some((c) => c.cmd === 'start_audio_playback')).toBe(true);
    expect(useAppStore.getState().status).not.toBe(Status.Paused);
  });
});

describe('reconnectFromTile', () => {
  it('resumes a paused dormant stream instead of ignoring the tap', async () => {
    const streamer = makeDiscoveredStreamer({ deviceId: 'pc-1' });
    setupInvokeMock({
      start_audio_playback: '192.168.1.10',
      kill_playback: undefined,
      notify_streaming_stopped: undefined,
      get_audio_sources: [[], { supportsProcessCapture: false }],
      get_process_list: [],
    });
    useAppStore.getState().patch({
      status: Status.Paused,
      connectedStreamer: streamer,
      lastConnectedStreamer: streamer,
    });

    await reconnectFromTile();

    expect(invokeCalls.some((c) => c.cmd === 'start_audio_playback')).toBe(true);
    expect(useAppStore.getState().status).not.toBe(Status.Paused);
    expect(useAppStore.getState().connectedStreamer?.deviceId).toBe('pc-1');
  });
});

describe('manual connection identity persistence', () => {
  it('stores the real PC device ID so a later DHCP address change can be rediscovered', async () => {
    setupInvokeMock({
      probe_streamer: {
        deviceId: 'pc-stable-id',
        streamerName: 'Desk PC',
        isOffline: false,
        deviceRegistered: true,
      },
      get_paired_pc_ids: ['pc-stable-id'],
      get_connection_status: true,
      connect_to_streamer: undefined,
      disconnect_from_streamer: undefined,
      kill_playback: undefined,
      notify_streaming_stopped: undefined,
      get_audio_sources: [[], { supportsProcessCapture: false }],
      get_process_list: [],
      establish_websocket: undefined,
      apply_playback_settings: undefined,
    });

    expect(await manualConnectionController.connect('192.168.0.31')).toBe(true);
    expect(useAppStore.getState().lastConnectedStreamer).toMatchObject({
      deviceId: 'pc-stable-id',
      deviceName: 'Desk PC',
      addr: '192.168.0.31:23556',
    });

    // Simulate the next launch after DHCP changes the PC's address.
    invokeCalls.splice(0, invokeCalls.length);
    useAppStore.getState().patch({
      status: Status.Listening,
      lastConnectedStreamer: null,
      discoveredStreamers: [
        {
          deviceId: 'pc-stable-id',
          deviceName: 'Desk PC',
          addr: '192.168.0.86:23556',
          isOffline: false,
        },
      ],
    });

    await reconnectOnAppOpen();

    const call = invokeCalls.find((entry) => entry.cmd === 'connect_to_streamer');
    expect(call).toBeTruthy();
    expect((call!.args as Record<string, unknown>).ip).toBe('192.168.0.86');
  });
});

describe('handleStreamerTimeout', () => {
  it('removes the timed-out streamer from the list', () => {
    const streamer = makeDiscoveredStreamer({ deviceId: 'gone' });
    useAppStore.getState().setDiscoveredStreamers([streamer]);
    handleStreamerTimeout('gone');
    expect(useAppStore.getState().discoveredStreamers).toHaveLength(0);
  });

  it('routes a connected PC timeout through hot reconnect instead of pausing', () => {
    const streamer = makeDiscoveredStreamer({ deviceId: 'pc-1' });
    useAppStore.getState().patch({
      connectedStreamer: streamer,
      lastConnectedStreamer: streamer,
      discoveredStreamers: [streamer],
      status: Status.Playing,
    });
    handleStreamerTimeout('pc-1');
    expect(useAppStore.getState().status).toBe(Status.Reconnecting);
    expect(useAppStore.getState().connectedStreamer).toBeNull();
    expect(useAppStore.getState().lastConnectedStreamer?.deviceId).toBe('pc-1');
    expect(invokeCalls.find((c) => c.cmd === 'enter_pc_reconnect')).toBeTruthy();
    expect(invokeCalls.find((c) => c.cmd === 'kill_playback')).toBeUndefined();
  });

  it('still surfaces a timeout for a non-playing session', () => {
    const streamer = makeDiscoveredStreamer({ deviceId: 'pc-1' });
    useAppStore.getState().patch({
      connectedStreamer: streamer,
      discoveredStreamers: [streamer],
      status: Status.Paused,
    });
    handleStreamerTimeout('pc-1');
    expect(useAppStore.getState().error?.code).toBe(ErrorCode.NETWORK_STREAMER_TIMEOUT);
  });
});

describe('handleForceDisconnect', () => {
  it('clears connectedStreamer and moves to Listening', () => {
    useAppStore.getState().patch({
      connectedStreamer: makeDiscoveredStreamer(),
      status: Status.Playing,
    });
    handleForceDisconnect();
    expect(useAppStore.getState().connectedStreamer).toBeNull();
    expect(useAppStore.getState().status).toBe(Status.Listening);
  });

  it('forgets lastConnectedStreamer when forgetStreamer=true', () => {
    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().patch({
      lastConnectedStreamer: streamer,
      status: Status.Connected,
    });
    handleForceDisconnect(true);
    expect(useAppStore.getState().lastConnectedStreamer).toBeNull();
  });

  it('retains lastConnectedStreamer when forgetStreamer=false', () => {
    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().patch({
      connectedStreamer: streamer,
      lastConnectedStreamer: streamer,
      status: Status.Connected,
    });
    handleForceDisconnect(false);
    expect(useAppStore.getState().lastConnectedStreamer?.deviceId).toBe(streamer.deviceId);
  });
});

describe('handleLinkLost', () => {
  it('starts link recovery for the streamer that was lost', async () => {
    const streamer = makeDiscoveredStreamer({ addr: '10.0.0.7:9000' });
    useAppStore.getState().patch({ connectedStreamer: streamer, status: Status.Playing });

    await handleLinkLost();

    const call = invokeCalls.find((c) => c.cmd === 'start_link_recovery');
    expect(call).toBeTruthy();
    expect((call?.args as Record<string, unknown>).ip).toBe('10.0.0.7');
  });

  it('keeps the native session hot and never auto-pauses on a PC-only link loss', async () => {
    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().patch({
      connectedStreamer: streamer,
      lastConnectedStreamer: streamer,
      status: Status.Playing,
    });

    await handleLinkLost();

    expect(useAppStore.getState().connectedStreamer).toBeNull();
    expect(useAppStore.getState().lastConnectedStreamer?.deviceId).toBe(streamer.deviceId);
    expect(useAppStore.getState().status).toBe(Status.Reconnecting);
    expect(useAppStore.getState().isSuspended).toBe(false);
    expect(useAppStore.getState().discoveredStreamers).toHaveLength(0);
    expect(invokeCalls.find((c) => c.cmd === 'enter_pc_reconnect')).toBeTruthy();
    expect(invokeCalls.find((c) => c.cmd === 'kill_playback')).toBeUndefined();
  });

  it('still tears the session down into dormant Listening when Wi-Fi itself drops', async () => {
    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().patch({
      connectedStreamer: streamer,
      lastConnectedStreamer: streamer,
      status: Status.Playing,
    });

    await handleLinkLost('wifi');

    expect(useAppStore.getState().connectedStreamer).toBeNull();
    expect(useAppStore.getState().lastConnectedStreamer?.deviceId).toBe(streamer.deviceId);
    expect(useAppStore.getState().status).toBe(Status.Listening);
    expect(useAppStore.getState().isSuspended).toBe(false);
    expect(invokeCalls.find((c) => c.cmd === 'kill_playback')).toBeTruthy();
    expect(invokeCalls.find((c) => c.cmd === 'enter_pc_reconnect')).toBeUndefined();
  });

  it('tears the session down before arming the prober', async () => {
    useAppStore
      .getState()
      .patch({ connectedStreamer: makeDiscoveredStreamer(), status: Status.Playing });

    await handleLinkLost();

    // enter_pc_reconnect cancels recovery on the Rust side, so a prober armed
    // before it would be aborted by the very teardown it followed.
    const teardownIndex = invokeCalls.findIndex((c) => c.cmd === 'enter_pc_reconnect');
    const startIndex = invokeCalls.findIndex((c) => c.cmd === 'start_link_recovery');
    expect(teardownIndex).toBeGreaterThanOrEqual(0);
    expect(startIndex).toBeGreaterThan(teardownIndex);
  });

  it('does nothing when there was no live session to lose', async () => {
    useAppStore.getState().patch({ connectedStreamer: null, status: Status.Listening });

    await handleLinkLost();

    expect(invokeCalls.find((c) => c.cmd === 'start_link_recovery')).toBeUndefined();
  });

  it('ignores a duplicate PC link-lost while already reconnecting', async () => {
    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().patch({
      lastConnectedStreamer: streamer,
      status: Status.Reconnecting,
    });

    await handleLinkLost('pc');

    expect(invokeCalls.find((c) => c.cmd === 'enter_pc_reconnect')).toBeUndefined();
  });
});

describe('handleLinkRecovered', () => {
  it('reconnects using the freshly discovered DHCP address, not the saved IP', async () => {
    setupPairedProbe('pc-1');
    const saved = makeDiscoveredStreamer({ deviceId: 'pc-1', addr: '192.168.0.31:23556' });
    const fresh = { ...saved, addr: '192.168.0.86:23556' };
    useAppStore.getState().patch({
      lastConnectedStreamer: saved,
      discoveredStreamers: [fresh],
      status: Status.Listening,
      isSuspended: false,
    });

    await handleLinkRecovered(true);
    await new Promise((resolve) => setTimeout(resolve, 20));

    expect(useAppStore.getState().status).toBe(Status.Connected);
    const call = invokeCalls.find((c) => c.cmd === 'connect_to_streamer');
    expect((call?.args as Record<string, unknown>).ip).toBe('192.168.0.86');
  });

  it('waits for a fresh discovery instead of trying a stale saved IP', async () => {
    const saved = makeDiscoveredStreamer({ deviceId: 'pc-1', addr: '192.168.0.31:23556' });
    useAppStore.getState().patch({
      lastConnectedStreamer: saved,
      discoveredStreamers: [],
      status: Status.Listening,
      isSuspended: false,
    });

    await handleLinkRecovered(true);

    expect(invokeCalls.find((c) => c.cmd === 'connect_to_streamer')).toBeUndefined();
    expect(useAppStore.getState().lastConnectedStreamer?.addr).toBe('192.168.0.31:23556');
    expect(useAppStore.getState().isSuspended).toBe(false);
  });

  it('reconnects the same way whether or not the PC still had us registered', async () => {
    setupPairedProbe('pc-1');
    const streamer = makeDiscoveredStreamer({ deviceId: 'pc-1', addr: '192.168.0.86:23556' });
    useAppStore.getState().patch({
      lastConnectedStreamer: { ...streamer, addr: '192.168.0.31:23556' },
      discoveredStreamers: [streamer],
      status: Status.Listening,
    });
    await handleLinkRecovered(false);
    await new Promise((resolve) => setTimeout(resolve, 20));

    // `deviceRegistered` is observability only today: both answers take the
    // full handshake, so neither can skip it.
    expect(invokeCalls.filter((c) => c.cmd === 'connect_to_streamer')).toHaveLength(1);
    const call = invokeCalls.find((c) => c.cmd === 'connect_to_streamer');
    expect((call?.args as Record<string, unknown>).ip).toBe('192.168.0.86');
    expect(useAppStore.getState().status).toBe(Status.Connected);
  });

  it('does not reconnect when automatic reconnection is disabled', async () => {
    const streamer = makeDiscoveredStreamer({ deviceId: 'pc-1' });
    useAppStore.getState().patch({
      lastConnectedStreamer: streamer,
      discoveredStreamers: [streamer],
      status: Status.Listening,
      settings: { ...useAppStore.getState().settings, autoReconnect: false },
    });

    await handleLinkRecovered(true);

    expect(invokeCalls.find((c) => c.cmd === 'connect_to_streamer')).toBeUndefined();
  });

  it('does not override an intentional suspended session', async () => {
    const streamer = makeDiscoveredStreamer({ deviceId: 'pc-1' });
    useAppStore.getState().patch({
      lastConnectedStreamer: streamer,
      discoveredStreamers: [streamer],
      status: Status.Listening,
      isSuspended: true,
    });

    await handleLinkRecovered(true);

    expect(invokeCalls.find((c) => c.cmd === 'connect_to_streamer')).toBeUndefined();
  });

  it('does not reconnect on top of a session the user already restored', async () => {
    useAppStore.getState().patch({
      lastConnectedStreamer: makeDiscoveredStreamer(),
      connectedStreamer: makeDiscoveredStreamer(),
      status: Status.Connected,
    });

    await handleLinkRecovered(true);

    expect(invokeCalls.find((c) => c.cmd === 'connect_to_streamer')).toBeUndefined();
  });
});

describe('changeAudioSource', () => {
  it('returns err when no streamer connected', async () => {
    const result = await changeAudioSource({ type: 'desktop' });
    expect(result.ok).toBe(false);
  });

  it('invokes change_audio_source IPC on success', async () => {
    setupInvokeMock({ change_audio_source: undefined });
    useAppStore.getState().patch({
      connectedStreamer: makeDiscoveredStreamer({ addr: '10.0.0.5:9000' }),
      status: Status.Connected,
    });
    const result = await changeAudioSource({ type: 'desktop' });
    expect(result.ok).toBe(true);
    const call = invokeCalls.find((c) => c.cmd === 'change_audio_source');
    expect(call).toBeTruthy();
    expect((call?.args as Record<string, unknown>).ip).toBe('10.0.0.5');
  });

  it('returns err on IPC failure', async () => {
    setupInvokeMock({
      change_audio_source: () => {
        throw new Error('denied');
      },
    });
    useAppStore.getState().patch({
      connectedStreamer: makeDiscoveredStreamer(),
      status: Status.Connected,
    });
    const result = await changeAudioSource({ type: 'desktop' });
    expect(result.ok).toBe(false);
  });
});

describe('automatic paired-server selection', () => {
  const slow = makeDiscoveredStreamer({
    deviceId: 'pc-slow',
    addr: '192.168.1.10:23556',
  });
  const fast = makeDiscoveredStreamer({
    deviceId: 'pc-fast',
    addr: '192.168.1.20:23556',
  });
  const unpaired = makeDiscoveredStreamer({
    deviceId: 'pc-unpaired',
    addr: '192.168.1.30:23556',
  });

  function prepareCandidates(
    lastConnectedStreamer: ReturnType<typeof makeDiscoveredStreamer> | null = slow,
  ) {
    useAppStore.getState().patch({
      status: Status.Listening,
      lastConnectedStreamer,
      discoveredStreamers: [slow, fast, unpaired],
      isSuspended: false,
    });
  }

  it('selects the lowest measured probe RTT among paired PCs only', async () => {
    prepareCandidates();
    setupInvokeMock({
      get_paired_pc_ids: ['pc-slow', 'pc-fast'],
      probe_streamer: async (args: unknown) => {
        const ip = (args as { ip: string }).ip;
        await new Promise((resolve) => setTimeout(resolve, ip.endsWith('.10') ? 30 : 5));
        return {
          deviceId: ip.endsWith('.10') ? 'pc-slow' : 'pc-fast',
          streamerName: ip.endsWith('.10') ? 'Slow PC' : 'Fast PC',
          isOffline: false,
          deviceRegistered: true,
        };
      },
      connect_to_streamer: undefined,
      apply_playback_settings: undefined,
      establish_websocket: undefined,
      get_audio_sources: [[], { supportsProcessCapture: false }],
      get_process_list: [],
    });

    await connectionController.reconnectToBestPairedStreamer();

    const connectCall = invokeCalls.find((call) => call.cmd === 'connect_to_streamer');
    expect(connectCall).toBeTruthy();
    expect((connectCall!.args as Record<string, unknown>).ip).toBe('192.168.1.20');
    expect(invokeCalls.filter((call) => call.cmd === 'probe_streamer')).toHaveLength(2);
    expect(useAppStore.getState().connectedStreamer?.deviceId).toBe('pc-fast');
  });

  it('reconnects to a paired PC after its live session registry was reset', async () => {
    prepareCandidates();
    setupInvokeMock({
      get_paired_pc_ids: ['pc-slow'],
      probe_streamer: async () => ({
        deviceId: 'pc-slow',
        streamerName: 'Slow PC',
        isOffline: false,
        // The PC's runtime session registry is empty after restart, while its
        // persistent trusted-device record can still authorize this phone.
        deviceRegistered: false,
      }),
      connect_to_streamer: undefined,
      apply_playback_settings: undefined,
      establish_websocket: undefined,
      get_audio_sources: [[], { supportsProcessCapture: false }],
      get_process_list: [],
    });

    await connectionController.reconnectToBestPairedStreamer();

    const connectCall = invokeCalls.find((call) => call.cmd === 'connect_to_streamer');
    expect(connectCall).toBeTruthy();
    expect((connectCall!.args as Record<string, unknown>).ip).toBe('192.168.1.10');
    expect(useAppStore.getState().connectedStreamer?.deviceId).toBe('pc-slow');
  });

  it('selects the lowest measured probe RTT when no last PC is saved', async () => {
    prepareCandidates(null);
    setupInvokeMock({
      get_paired_pc_ids: ['pc-slow', 'pc-fast'],
      probe_streamer: async (args: unknown) => {
        const ip = (args as { ip: string }).ip;
        await new Promise((resolve) => setTimeout(resolve, ip.endsWith('.10') ? 30 : 5));
        return {
          deviceId: ip.endsWith('.10') ? 'pc-slow' : 'pc-fast',
          streamerName: ip.endsWith('.10') ? 'Slow PC' : 'Fast PC',
          isOffline: false,
          deviceRegistered: true,
        };
      },
      connect_to_streamer: undefined,
      apply_playback_settings: undefined,
      establish_websocket: undefined,
      get_audio_sources: [[], { supportsProcessCapture: false }],
      get_process_list: [],
    });

    await connectionController.reconnectToBestPairedStreamer();

    const connectCall = invokeCalls.find((call) => call.cmd === 'connect_to_streamer');
    expect(connectCall).toBeTruthy();
    expect((connectCall!.args as Record<string, unknown>).ip).toBe('192.168.1.20');
  });

  it('falls back to the next measured paired PC when the fastest server disappears', async () => {
    prepareCandidates();
    let connectAttempts = 0;
    setupInvokeMock({
      get_paired_pc_ids: ['pc-slow', 'pc-fast'],
      probe_streamer: async (args: unknown) => {
        const ip = (args as { ip: string }).ip;
        await new Promise((resolve) => setTimeout(resolve, ip.endsWith('.10') ? 20 : 1));
        return {
          deviceId: ip.endsWith('.10') ? 'pc-slow' : 'pc-fast',
          streamerName: ip.endsWith('.10') ? 'Slow PC' : 'Fast PC',
          isOffline: false,
          deviceRegistered: true,
        };
      },
      connect_to_streamer: async (args: unknown) => {
        connectAttempts += 1;
        if ((args as { ip: string }).ip === '192.168.1.20') {
          throw new Error('server disappeared after probe');
        }
      },
      apply_playback_settings: undefined,
      establish_websocket: undefined,
      get_audio_sources: [[], { supportsProcessCapture: false }],
      get_process_list: [],
    });

    await connectionController.reconnectToBestPairedStreamer();

    expect(connectAttempts).toBe(2);
    expect(useAppStore.getState().connectedStreamer?.deviceId).toBe('pc-slow');
  });

  it('does not probe or connect to an unpaired discovered PC', async () => {
    prepareCandidates();
    setupInvokeMock({
      get_paired_pc_ids: [],
      probe_streamer: async () => {
        throw new Error('must not probe unpaired devices');
      },
      connect_to_streamer: undefined,
    });

    await connectionController.reconnectToBestPairedStreamer();

    expect(invokeCalls.some((call) => call.cmd === 'probe_streamer')).toBe(false);
    expect(invokeCalls.some((call) => call.cmd === 'connect_to_streamer')).toBe(false);
  });
});
