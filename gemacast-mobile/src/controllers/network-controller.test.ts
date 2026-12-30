import { beforeEach, describe, expect, it } from 'bun:test';
import {
  setupInvokeMock,
  makeDeviceInfo,
  makeDiscoveredStreamer,
  invokeCalls,
} from '../__tests__/setup';
import { Status } from '../core/types';
import { useAppStore } from '../stores/app-store';
import { saveLastStreamer } from '../core/persistence';
import { NetworkController } from './network-controller';

let wifiAvailable = true;
let networkId = 'wifi-test-network';

beforeEach(() => {
  localStorage.clear();
  wifiAvailable = true;
  networkId = 'wifi-test-network';
  const deviceInfo = makeDeviceInfo();
  setupInvokeMock({
    get_connection_status: () => wifiAvailable,
    get_network_state: () => ({
      localIp: deviceInfo.ip,
      networkId,
      wifiAvailable,
    }),
    start_listening_for_streamers: undefined,
    stop_listening_for_streamers: undefined,
    disconnect_from_streamer: undefined,
    kill_playback: undefined,
    enter_pc_reconnect: undefined,
    notify_streaming_stopped: undefined,
  });
  useAppStore.getState().init(deviceInfo);
  useAppStore.getState().patch({
    settings: {
      ...useAppStore.getState().settings,
      autoReconnect: true,
    },
  });
});

describe('NetworkController', () => {
  it('records the initial network snapshot without restarting discovery', async () => {
    setupInvokeMock({
      get_network_state: () => ({
        localIp: '192.168.42.10',
        networkId: 'first-wifi-network',
        wifiAvailable: true,
      }),
    });
    const controller = new NetworkController();

    await controller.refresh();

    const commands = invokeCalls.map((call) => call.cmd);
    expect(commands).not.toContain('stop_listening_for_streamers');
    expect(commands).not.toContain('start_listening_for_streamers');
    expect(useAppStore.getState().deviceInfo.ip).toBe('192.168.42.10');
  });

  it('rebinds discovery after a link cycle even when the same network returns', async () => {
    const controller = new NetworkController();
    await controller.refresh();
    await new Promise((resolve) => setTimeout(resolve, 0));

    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().patch({
      status: Status.Connected,
      connectedStreamer: streamer,
      lastConnectedStreamer: streamer,
      isSuspended: false,
    });

    invokeCalls.length = 0;
    (controller as unknown as { handleOffline: () => void }).handleOffline();
    await controller.refresh();

    const commands = invokeCalls.map((call) => call.cmd);
    expect(commands).toContain('stop_listening_for_streamers');
    expect(commands).toContain('start_listening_for_streamers');
    expect(useAppStore.getState().lastConnectedStreamer?.deviceId).toBe(streamer.deviceId);
    expect(useAppStore.getState().status).toBe(Status.Listening);
    expect(useAppStore.getState().isSuspended).toBe(false);
  });

  it('rebinds discovery when the active network changes but the local IP is reused', async () => {
    const controller = new NetworkController();
    await controller.refresh();
    await new Promise((resolve) => setTimeout(resolve, 0));

    invokeCalls.length = 0;
    networkId = 'wifi-test-network-2';
    await controller.refresh();

    const commands = invokeCalls.map((call) => call.cmd);
    expect(commands).toContain('stop_listening_for_streamers');
    expect(commands).toContain('start_listening_for_streamers');
    expect(useAppStore.getState().deviceInfo.ip).toBe(makeDeviceInfo().ip);
  });

  it('restores the saved PC when Wi-Fi returns after the app opened offline', async () => {
    const streamer = makeDiscoveredStreamer({ deviceId: 'pc-1' });
    saveLastStreamer(streamer);
    wifiAvailable = false;

    const controller = new NetworkController();
    await controller.refresh();
    expect(useAppStore.getState().lastConnectedStreamer).toBeNull();

    wifiAvailable = true;
    networkId = 'wifi-test-network-2';
    await controller.refresh();

    expect(useAppStore.getState().lastConnectedStreamer?.deviceId).toBe('pc-1');
  });

  it('preserves the auto-reconnect target after temporary Wi-Fi loss', async () => {
    const controller = new NetworkController();
    await controller.refresh();
    await new Promise((resolve) => setTimeout(resolve, 0));

    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().patch({
      status: Status.Connected,
      connectedStreamer: streamer,
      lastConnectedStreamer: streamer,
      isSuspended: false,
    });

    wifiAvailable = false;
    await controller.refresh();

    const state = useAppStore.getState();
    expect(state.status).toBe(Status.Listening);
    expect(state.connectedStreamer).toBeNull();
    expect(state.lastConnectedStreamer?.deviceId).toBe(streamer.deviceId);
    expect(state.isSuspended).toBe(false);
    expect(state.updateDiscoveredStreamer(streamer)?.deviceId).toBe(streamer.deviceId);
  });

  it('does not auto-pause a hot-reconnecting session while Wi-Fi is still up', async () => {
    const controller = new NetworkController();
    await controller.refresh();
    await new Promise((resolve) => setTimeout(resolve, 0));

    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().patch({
      status: Status.Reconnecting,
      connectedStreamer: null,
      lastConnectedStreamer: streamer,
      isSuspended: false,
    });
    invokeCalls.length = 0;

    await controller.refresh();

    expect(useAppStore.getState().status).toBe(Status.Reconnecting);
    expect(invokeCalls.find((c) => c.cmd === 'kill_playback')).toBeUndefined();
  });

  it('closes a hot-reconnecting session only when Wi-Fi drops', async () => {
    const controller = new NetworkController();
    await controller.refresh();
    await new Promise((resolve) => setTimeout(resolve, 0));

    const streamer = makeDiscoveredStreamer();
    useAppStore.getState().patch({
      status: Status.Reconnecting,
      connectedStreamer: null,
      lastConnectedStreamer: streamer,
      isSuspended: false,
    });
    invokeCalls.length = 0;
    wifiAvailable = false;

    await controller.refresh();

    expect(useAppStore.getState().status).toBe(Status.Listening);
    expect(useAppStore.getState().lastConnectedStreamer?.deviceId).toBe(streamer.deviceId);
    expect(invokeCalls.find((c) => c.cmd === 'kill_playback')).toBeTruthy();
    expect(invokeCalls.find((c) => c.cmd === 'enter_pc_reconnect')).toBeUndefined();
  });
});
