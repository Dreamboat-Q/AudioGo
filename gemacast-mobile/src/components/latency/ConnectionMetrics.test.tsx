import { describe, it, expect, beforeEach } from 'bun:test';
import { render, screen, cleanup, fireEvent } from '@testing-library/react';
import { useAppStore } from '../../stores/app-store';
import { Status } from '../../core/types';
import { ConnectionMetrics, ConnectionMetricsView } from './ConnectionMetrics';
import { latencyPolylinePoints } from './latency-utils';

beforeEach(() => {
  cleanup();
  useAppStore.getState().init({
    deviceId: 'test',
    deviceName: 'Test',
    ip: '127.0.0.1',
  });
});

describe('ConnectionMetrics', () => {
  it('builds a normalized sparkline across the supplied readings', () => {
    expect(latencyPolylinePoints([])).toBe('');
    expect(latencyPolylinePoints([15])).toBe('');
    expect(latencyPolylinePoints([10, 20, 15])).toBe('0.0,26.0 60.0,4.0 120.0,15.0');
  });

  it('ignores invalid metric values and history samples instead of displaying NaN or Infinity', () => {
    render(
      <ConnectionMetricsView
        metrics={{
          bufferMs: Number.NaN,
          networkRttMs: -10,
          jitterMs: Number.POSITIVE_INFINITY,
          outputBufferMs: 5,
          lossPct: 0,
          droppedFrames: 0,
          replayedFrames: 0,
        }}
        visible
        history={[30, Number.NaN, -1, 35]}
      />,
    );

    expect(screen.getAllByText('--').length).toBeGreaterThanOrEqual(2);
    expect(screen.getByText('无数据')).toBeTruthy();
    expect(screen.getByText('5 ms')).toBeTruthy();
    expect(screen.getByText('30–35 ms')).toBeTruthy();
    expect(screen.queryByText(/NaN|Infinity/)).toBeNull();
    expect(screen.getByRole('img', { name: '近期延迟读数' })).toBeTruthy();
  });

  it('renders recent latency history separately from the primary reading', () => {
    render(
      <ConnectionMetricsView
        metrics={{
          bufferMs: 20,
          networkRttMs: 10,
          jitterMs: 2,
          outputBufferMs: 5,
          lossPct: 0,
          droppedFrames: 0,
          replayedFrames: 0,
        }}
        visible
        history={[30, 35, 32]}
      />,
    );

    expect(screen.getByRole('img', { name: '近期延迟读数' })).toBeTruthy();
    expect(screen.getByText('30–35 ms')).toBeTruthy();
    expect(screen.getByText('~30')).toBeTruthy();
  });

  it('renders nothing when Idle', () => {
    useAppStore.getState().setStatus(Status.Idle);
    const { container } = render(<ConnectionMetrics />);
    expect(container.innerHTML).toBe('');
  });

  it('renders nothing when Listening', () => {
    useAppStore.getState().setStatus(Status.Listening);
    const { container } = render(<ConnectionMetrics />);
    expect(container.innerHTML).toBe('');
  });

  it('shows a single path estimate as the primary metric', () => {
    useAppStore.getState().setStatus(Status.Connected);
    useAppStore.getState().updateMetrics({
      bufferMs: 42,
      networkRttMs: 18,
      jitterMs: 3,
      outputBufferMs: 8,
    });
    render(<ConnectionMetrics />);

    // 42 ms phone buffer + 9 ms estimated one-way network + 8 ms output queue.
    expect(screen.getByText('~59')).toBeTruthy();
    expect(screen.getByText('路径估算')).toBeTruthy();
    expect(screen.getAllByText('ms')).toHaveLength(1);
    expect(screen.queryByText('Buffer')).toBeNull();
    expect(screen.queryByText('RTT')).toBeNull();
  });

  it('shows a known lower bound when the network one-way component is unavailable', () => {
    useAppStore.getState().setStatus(Status.Connected);
    useAppStore.getState().updateMetrics({
      bufferMs: 8,
      networkRttMs: null,
      outputBufferMs: 4,
      jitterMs: 1,
    });
    render(<ConnectionMetrics />);

    expect(screen.getByText('≥12')).toBeTruthy();
    expect(screen.getByText('已知最低值')).toBeTruthy();
  });

  it('expands the detailed component breakdown', () => {
    useAppStore.getState().setStatus(Status.Playing);
    useAppStore.getState().updateMetrics({
      bufferMs: 20,
      networkRttMs: 16,
      jitterMs: 2,
      outputBufferMs: 6,
    });
    render(<ConnectionMetrics />);

    fireEvent.click(screen.getByText('延迟构成'));
    expect(screen.getByText('手机缓冲')).toBeTruthy();
    expect(screen.getByText('网络单向延迟')).toBeTruthy();
    expect(screen.getByText('Android 输出队列')).toBeTruthy();
    expect(screen.getByText('网络往返时间')).toBeTruthy();
    expect(screen.getByText('抖动')).toBeTruthy();
    expect(screen.getByText(/不是经过校准的实际听感延迟/)).toBeTruthy();
  });

  it('shows a lower bound from the available phone buffer when the output queue is unavailable', () => {
    useAppStore.getState().setStatus(Status.Connected);
    useAppStore.getState().updateMetrics({
      bufferMs: 12,
      networkRttMs: 10,
      jitterMs: 1,
    });
    render(<ConnectionMetrics />);

    expect(screen.getByText('≥12')).toBeTruthy();
    expect(screen.getByText('已知最低值')).toBeTruthy();
  });

  it('tints the primary estimate by its health band', () => {
    useAppStore.getState().setStatus(Status.Connected);
    useAppStore.getState().updateMetrics({
      bufferMs: 70,
      networkRttMs: 40,
      jitterMs: 10,
      outputBufferMs: 20,
    });
    render(<ConnectionMetrics />);

    // 70 + 20 + 20 = 110 ms, beyond the lost threshold.
    expect(screen.getByText('~110').className).toContain('text-status-lost');
  });

  it('renders no help affordance unless the caller supplies one', () => {
    useAppStore.getState().setStatus(Status.Connected);
    render(<ConnectionMetrics />);
    expect(screen.queryByLabelText('帮助')).toBeNull();
  });

  it('asks for help on the metrics key', () => {
    useAppStore.getState().setStatus(Status.Connected);
    render(
      <ConnectionMetrics renderHelpButton={(key) => <button aria-label="帮助">{key}</button>} />,
    );
    expect(screen.getByLabelText('帮助').textContent).toBe('connection-metrics');
  });
});
