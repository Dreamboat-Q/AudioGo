import { describe, it, expect, beforeEach, mock } from 'bun:test';
import { render, screen, cleanup, fireEvent, act } from '@testing-library/react';
import { useAppStore } from '../../stores/app-store';
import { Status } from '../../core/types';
import { ConnectionReadout } from './ConnectionReadout';

beforeEach(() => {
  cleanup();
  // happy-dom ships no top-layer implementation, so the card's `<dialog>` needs
  // both of these stubbed before anything can click the help button.
  HTMLDialogElement.prototype.showModal = mock();
  HTMLDialogElement.prototype.close = mock();
  useAppStore.getState().init({
    deviceId: 'test',
    deviceName: 'Test',
    ip: '127.0.0.1',
  });
});

describe('ConnectionReadout', () => {
  // The pre-session states are the point of the component: it must occupy no
  // space at all rather than render a card holding placeholder text.
  it.each([
    ['Idle', Status.Idle],
    ['Listening', Status.Listening],
    ['Connecting', Status.Connecting],
  ])('renders nothing when %s', (_name, status) => {
    useAppStore.getState().setStatus(status);
    const { container } = render(<ConnectionReadout />);
    expect(container.innerHTML).toBe('');
  });

  it('renders the card with status and metrics when Connected', () => {
    useAppStore.getState().setStatus(Status.Connected);
    useAppStore.getState().updateMetrics({
      bufferMs: 20,
      networkRttMs: 9,
      jitterMs: 4,
      outputBufferMs: 8,
    });
    render(<ConnectionReadout />);
    expect(screen.getByText('已连接')).toBeTruthy();
    expect(screen.getByText('~33')).toBeTruthy();
  });

  it('keeps the card up while Reconnecting so the stall is explained', () => {
    useAppStore.getState().patch({ status: Status.Reconnecting, reconnectAttempts: 2 });
    render(<ConnectionReadout />);
    expect(screen.getByText('正在重连（2/5）…')).toBeTruthy();
    // Metrics are meaningless with the link down, so that row stays hidden.
    expect(screen.queryByLabelText('连接指标')).toBeNull();
  });

  it('joins status and link with a separator only when a link is known', () => {
    useAppStore.getState().setStatus(Status.Connected);
    const { container: withoutLink } = render(<ConnectionReadout />);
    expect(withoutLink.textContent).not.toContain('|');

    cleanup();
    useAppStore.getState().setNetworkLinkPair({
      phone: 'wifi5Ghz',
      pc: 'wifi5Ghz',
      effective: 'wifi5Ghz',
      effectiveLabel: '5 GHz',
    });
    const { container: withLink } = render(<ConnectionReadout />);
    expect(withLink.textContent).toContain('|');
    expect(screen.getByText('5 GHz')).toBeTruthy();
  });

  it.each([
    [
      'a hotspot pair',
      {
        pair: { phone: 'wifiUnknown', pc: 'wifi5Ghz', effective: 'wifi5Ghz' },
        shown: '5 GHz',
        absent: 'Wi-Fi',
        title: '手机：Wi-Fi，电脑：5 GHz — 缓冲按 5 GHz 调整',
      },
    ],
    [
      'a real band split',
      {
        pair: { phone: 'wifi2_4Ghz', pc: 'wifi5Ghz', effective: 'wifi2_4Ghz' },
        shown: '2.4 GHz',
        absent: '5 GHz',
        title: '手机：2.4 GHz，电脑：5 GHz — 缓冲按 2.4 GHz 调整',
      },
    ],
    [
      // `effective_link()` rule 4 answers `WifiUnknown` for this pair, so
      // `effective` is neither side and "the other one" is undefinable.
      'a pair whose effective side is neither',
      {
        pair: { phone: 'unknown', pc: 'ethernet', effective: 'wifiUnknown' },
        shown: 'Wi-Fi',
        absent: '以太网',
        title: '手机：未知，电脑：以太网 — 缓冲按 Wi-Fi 调整',
      },
    ],
  ] as const)('shows only the effective link for %s', (_name, { pair, shown, absent, title }) => {
    useAppStore.getState().setStatus(Status.Connected);
    useAppStore.getState().setNetworkLinkPair({ ...pair, effectiveLabel: shown });
    const { container } = render(<ConnectionReadout />);

    expect(screen.getByText(shown)).toBeTruthy();
    expect(container.textContent).not.toContain('via');
    expect(container.textContent).not.toContain(absent);

    // The dropped side stays reachable by assistive tech, and naming both sides
    // explicitly is what keeps the rule-4 pair correct. The Auto preset appends
    // the resolved window to this tooltip, so only the leading sentence is
    // pinned here.
    const titleAttr = container.querySelector('#network-link-badge')?.getAttribute('title') ?? '';
    expect(titleAttr.startsWith(title)).toBe(true);
  });

  it('explains the metrics on demand, since nothing on the row says what they are', async () => {
    useAppStore.getState().setStatus(Status.Connected);
    render(<ConnectionReadout />);

    // Closed by default — the card must not open with a modal already up.
    expect(screen.queryByText('连接指标')).toBeNull();

    act(() => {
      fireEvent.click(screen.getByLabelText('帮助'));
    });
    expect(screen.getByText('连接指标')).toBeTruthy();
    // Asserting on a phrase from the body proves the right entry was opened,
    // not merely that some dialog rendered.
    expect(screen.getByText(/主数值是路径延迟估算/)).toBeTruthy();
  });

  it('withdraws the help button along with the metrics it explains', () => {
    // The button is mounted inside `ConnectionMetrics` precisely so it shares
    // that row's visibility gate — Reconnecting is the case that proves it.
    useAppStore.getState().patch({ status: Status.Reconnecting, reconnectAttempts: 1 });
    render(<ConnectionReadout />);
    expect(screen.queryByLabelText('连接指标')).toBeNull();
    expect(screen.queryByLabelText('帮助')).toBeNull();
  });
});
