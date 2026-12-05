import { useEffect, useState } from 'react';
import {
  measuredPathLatencyMs,
  latencyPolylinePoints,
  knownMinimumLatencyMs,
  validLatencyMs,
} from './latency-utils';
import type { Metrics } from '../../core/types';
import { Status } from '../../core/types';
import { useAppStore } from '../../stores/app-store';

function bandColor(ms: number | null, warn: number, lost: number): string {
  if (ms === null) return 'text-muted-foreground/50';
  if (ms <= warn) return 'text-status-ok';
  if (ms <= lost) return 'text-status-warn';
  return 'text-status-lost';
}

type ConnectionMetricsViewProps = {
  metrics: Metrics;
  visible: boolean;
  renderHelpButton?: (key: string) => React.ReactNode;
  history?: number[];
};

export function ConnectionMetricsView({
  metrics,
  visible,
  renderHelpButton,
  history = [],
}: ConnectionMetricsViewProps) {
  if (!visible) return null;

  const phoneBufferMs = validLatencyMs(metrics.bufferMs);
  const outputBufferMs = validLatencyMs(metrics.outputBufferMs);
  const networkRttMs = validLatencyMs(metrics.networkRttMs);
  const jitterMs = validLatencyMs(metrics.jitterMs);
  const validHistory = history.filter((value) => validLatencyMs(value) !== null);
  const knownMinimum = knownMinimumLatencyMs(metrics.bufferMs, metrics.outputBufferMs);
  const estimatedPath = measuredPathLatencyMs(
    metrics.bufferMs,
    metrics.outputBufferMs,
    networkRttMs,
  );
  const mainValue =
    estimatedPath !== null
      ? `~${estimatedPath}`
      : knownMinimum !== null
        ? `≥${knownMinimum}`
        : '--';
  const mainTone = bandColor(estimatedPath ?? knownMinimum, 50, 100);
  const mainLabel =
    estimatedPath !== null ? 'Path estimate' : knownMinimum !== null ? 'Known minimum' : 'Latency';
  const networkOneWay = networkRttMs === null ? null : Math.round((networkRttMs / 2) * 10) / 10;
  const phoneBufferValue = phoneBufferMs === null ? '--' : `${phoneBufferMs} ms`;
  const networkOneWayValue = networkOneWay === null ? '--' : `~${networkOneWay} ms`;
  const outputQueueValue = outputBufferMs === null ? 'unavailable' : `${outputBufferMs} ms`;
  const networkRttValue = networkRttMs === null ? 'n/a' : `${networkRttMs} ms`;
  const jitterValue = jitterMs === null ? '--' : `${jitterMs} ms`;

  return (
    <div
      className="mt-2.5 flex w-full flex-col gap-2 animate-[fade-in_200ms_ease-out]"
      role="group"
      aria-label="Connection metrics"
    >
      <div className="flex items-center justify-between gap-3">
        <div className="flex min-w-0 items-baseline gap-2">
          <span className={`text-[25px] font-semibold leading-none tabular-nums ${mainTone}`}>
            {mainValue}
            {mainValue !== '--' && (
              <span className="ml-1 text-[11px] font-medium text-muted-foreground">ms</span>
            )}
          </span>
          <span className="text-[10px] font-medium uppercase tracking-wider text-muted-foreground">
            {mainLabel}
          </span>
        </div>
        {renderHelpButton?.('connection-metrics')}
      </div>

      {validHistory.length > 1 && (
        <div className="flex items-center gap-2" aria-label="Recent latency trend">
          <svg
            className="h-7 min-w-0 flex-1 text-primary"
            viewBox="0 0 120 28"
            role="img"
            aria-label="Recent latency readings"
            preserveAspectRatio="none"
          >
            <polyline
              points={latencyPolylinePoints(validHistory)}
              fill="none"
              stroke="currentColor"
              strokeWidth="2"
              strokeLinecap="round"
              strokeLinejoin="round"
              vectorEffect="non-scaling-stroke"
            />
          </svg>
          <span className="shrink-0 text-[10px] tabular-nums text-muted-foreground">
            {Math.min(...validHistory)}–{Math.max(...validHistory)} ms
          </span>
        </div>
      )}

      <details className="rounded-md border border-border/50 px-3 py-2">
        <summary className="cursor-pointer text-[11px] font-medium text-muted-foreground">
          Latency breakdown
        </summary>
        <div className="mt-2 grid grid-cols-2 gap-x-4 gap-y-2 text-xs">
          <div className="flex justify-between gap-2">
            <span className="text-muted-foreground">Phone buffer</span>
            <span className="tabular-nums">{phoneBufferValue}</span>
          </div>
          <div className="flex justify-between gap-2">
            <span className="text-muted-foreground">Network one-way</span>
            <span className="tabular-nums">{networkOneWayValue}</span>
          </div>
          <div className="flex justify-between gap-2">
            <span className="text-muted-foreground">Android output queue</span>
            <span className="tabular-nums">{outputQueueValue}</span>
          </div>
          <div className="flex justify-between gap-2">
            <span className="text-muted-foreground">Network RTT</span>
            <span className="tabular-nums">{networkRttValue}</span>
          </div>
          <div className="flex justify-between gap-2">
            <span className="text-muted-foreground">Jitter</span>
            <span className="tabular-nums">{jitterValue}</span>
          </div>
        </div>
        <p className="mt-2 text-[10px] leading-relaxed text-muted-foreground">
          The estimate combines phone buffer residence, half the measured round-trip time, and the
          granted Android output queue. It excludes PC capture/encoding and final DAC or Bluetooth
          latency, so it is not a calibrated ear-to-ear measurement. A ≥ value is only the sum of
          known components.
        </p>
      </details>
    </div>
  );
}

type ConnectionMetricsProps = {
  renderHelpButton?: (key: string) => React.ReactNode;
};

export function ConnectionMetrics({ renderHelpButton }: ConnectionMetricsProps = {}) {
  const metrics = useAppStore((state) => state.metrics);
  const status = useAppStore((state) => state.status);
  const visible = [Status.Connected, Status.Playing, Status.Paused].includes(status);

  if (!visible) return null;

  return <VisibleConnectionMetrics metrics={metrics} renderHelpButton={renderHelpButton} />;
}

function VisibleConnectionMetrics({
  metrics,
  renderHelpButton,
}: {
  metrics: Metrics;
  renderHelpButton?: (key: string) => React.ReactNode;
}) {
  const [history, setHistory] = useState<number[]>(() => {
    const state = useAppStore.getState();
    const initial = measuredPathLatencyMs(
      state.metrics.bufferMs,
      state.metrics.outputBufferMs,
      state.metrics.networkRttMs,
    );
    return initial === null ? [] : [initial];
  });

  useEffect(() => {
    const sample = () => {
      const state = useAppStore.getState();
      const value = measuredPathLatencyMs(
        state.metrics.bufferMs,
        state.metrics.outputBufferMs,
        state.metrics.networkRttMs,
      );
      if (value !== null) {
        setHistory((previous) => [...previous.slice(-59), value]);
      }
    };
    const interval = window.setInterval(sample, 1_000);
    return () => window.clearInterval(interval);
  }, []);

  return (
    <ConnectionMetricsView
      metrics={metrics}
      visible
      renderHelpButton={renderHelpButton}
      history={history}
    />
  );
}
