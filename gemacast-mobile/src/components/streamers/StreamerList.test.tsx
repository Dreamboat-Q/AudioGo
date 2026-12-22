import { describe, it, expect, beforeEach } from 'bun:test';
import { render, screen, cleanup } from '@testing-library/react';
import { useAppStore } from '../../stores/app-store';
import { Status } from '../../core/types';
import { StreamerList } from './StreamerList';

beforeEach(() => {
  cleanup();
  useAppStore.getState().init({
    deviceId: 'test',
    deviceName: 'Test',
    ip: '127.0.0.1',
  });
});

describe('StreamerList', () => {
  it('shows empty state when scanning with no streamers', () => {
    useAppStore.getState().setStatus(Status.Listening);
    render(<StreamerList />);
    expect(screen.getByText(/正在扫描局域网中的电脑/i)).toBeTruthy();
  });

  it('renders streamer cards', () => {
    useAppStore.getState().setStatus(Status.Listening);
    useAppStore.getState().setDiscoveredStreamers([
      { deviceId: 'pc-1', deviceName: 'Desktop PC', addr: '192.168.1.10:9000', isOffline: false },
      { deviceId: 'pc-2', deviceName: 'Laptop', addr: '192.168.1.11:9000', isOffline: false },
    ]);
    render(<StreamerList />);
    expect(screen.getByText('Desktop PC')).toBeTruthy();
    expect(screen.getByText('Laptop')).toBeTruthy();
  });

  it('shows connect button for each streamer', () => {
    useAppStore.getState().setStatus(Status.Listening);
    useAppStore
      .getState()
      .setDiscoveredStreamers([
        { deviceId: 'pc-1', deviceName: 'My PC', addr: '192.168.1.10:9000', isOffline: false },
      ]);
    render(<StreamerList />);
    expect(screen.getByText('连接')).toBeTruthy();
  });

  it('shows disconnect for connected streamer', () => {
    const streamer = {
      deviceId: 'pc-1',
      deviceName: 'My PC',
      addr: '192.168.1.10:9000',
      isOffline: false,
    };
    useAppStore.getState().patch({
      status: Status.Connected,
      connectedStreamer: streamer,
      discoveredStreamers: [streamer],
    });
    render(<StreamerList />);
    expect(screen.getByText('断开')).toBeTruthy();
  });

  it('shows Pause button when status is Playing', () => {
    const streamer = {
      deviceId: 'pc-1',
      deviceName: 'My PC',
      addr: '192.168.1.10:9000',
      isOffline: false,
    };
    useAppStore.getState().patch({
      status: Status.Playing,
      connectedStreamer: streamer,
      discoveredStreamers: [streamer],
    });
    render(<StreamerList />);
    expect(screen.getByRole('button', { name: /暂停/i })).toBeTruthy();
  });

  it('shows Resume button when status is Paused', () => {
    const streamer = {
      deviceId: 'pc-1',
      deviceName: 'My PC',
      addr: '192.168.1.10:9000',
      isOffline: false,
    };
    useAppStore.getState().patch({
      status: Status.Paused,
      connectedStreamer: streamer,
      discoveredStreamers: [streamer],
    });
    render(<StreamerList />);
    expect(screen.getByRole('button', { name: /继续播放/i })).toBeTruthy();
  });

  it('does not create a nested scroll container that traps page scrolling', () => {
    useAppStore.getState().setStatus(Status.Listening);
    render(<StreamerList />);
    const listShell = screen.getByLabelText('发现的电脑').closest('.hide-scrollbar');
    // The page shell owns the only vertical scroller now; the list must not
    // swallow wheel/touch scrolling by exposing its own overflow-y-auto.
    expect(listShell).toBeTruthy();
    expect(listShell?.className).not.toContain('overflow-y-auto');
    expect(listShell?.className).not.toContain('overflow-hidden');
  });
});
