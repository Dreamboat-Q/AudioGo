import { describe, it, expect, beforeEach } from 'bun:test';
import { render, screen, cleanup, act, fireEvent } from '@testing-library/react';
import { useAppStore } from '../../stores/app-store';
import { SettingsDrawer } from './SettingsDrawer';

const panel = () => document.querySelector('[role="dialog"][aria-label="设置"]')!;
const scroller = () => panel().querySelector(':scope > .overflow-y-auto')!;

beforeEach(() => {
  cleanup();
  window.location.hash = '';
  useAppStore.getState().init({
    deviceId: 'test',
    deviceName: 'Test',
    ip: '127.0.0.1',
  });
});

describe('SettingsDrawer', () => {
  it('renders settings button', () => {
    render(<SettingsDrawer />);
    expect(screen.getByLabelText('打开设置')).toBeTruthy();
  });

  it('renders Buffer Preset label', () => {
    render(<SettingsDrawer />);
    expect(screen.getAllByText('缓冲预设').length).toBeGreaterThanOrEqual(1);
  });

  it('renders Audio Bitrate label', () => {
    render(<SettingsDrawer />);
    expect(screen.getAllByText('音频码率与音质').length).toBeGreaterThanOrEqual(1);
  });

  it('does not expose a phone-to-PC transport mode selector', () => {
    render(<SettingsDrawer />);
    expect(screen.queryByText('Mode', { exact: true })).toBeNull();
  });

  it('no longer exposes exclusive mode, PC volume sync or keep-screen-on', () => {
    render(<SettingsDrawer />);
    for (const removed of ['独占模式', '与电脑音量同步', '保持屏幕常亮']) {
      expect(screen.queryByText(removed)).toBeNull();
    }
  });

  it('no longer exposes an in-app update prompt', () => {
    render(<SettingsDrawer />);
    expect(screen.queryByText(/检查更新|发现新版本/)).toBeNull();
  });

  it('anchors to every viewport edge and keeps all settings in one bounded scroller', () => {
    render(<SettingsDrawer />);

    expect(panel().className).toContain('inset-0');
    expect(panel().className).not.toContain('h-dvh');
    expect(scroller().className).toContain('min-h-0');
    expect(scroller().className).toContain('overflow-y-auto');
    expect(scroller().className).toContain('overscroll-contain');
  });

  describe('sliding', () => {
    it('keeps a closed drawer off-screen and inert, so it cannot swallow taps', () => {
      render(<SettingsDrawer />);
      expect(panel().className).toContain('-translate-x-full');
      expect(panel().hasAttribute('inert')).toBe(true);
    });

    it('slides in and becomes interactive when opened', () => {
      render(<SettingsDrawer />);
      fireEvent.click(screen.getByLabelText('打开设置'));
      expect(panel().className).toContain('translate-x-0');
      expect(panel().className).not.toContain('-translate-x-full');
      expect(panel().hasAttribute('inert')).toBe(false);
    });

    it('closes when a back navigation leaves the settings hash', () => {
      render(<SettingsDrawer />);
      fireEvent.click(screen.getByLabelText('打开设置'));
      expect(panel().hasAttribute('inert')).toBe(false);

      act(() => {
        window.location.hash = '';
        window.dispatchEvent(new Event('popstate'));
      });

      expect(panel().className).toContain('-translate-x-full');
      expect(panel().hasAttribute('inert')).toBe(true);
    });
  });
});
