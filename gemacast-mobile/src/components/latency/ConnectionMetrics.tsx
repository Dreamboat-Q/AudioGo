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
  const lossPct =
    typeof metrics.lossPct === 'number' && Number.isFinite(metrics.lossPct)
      ? Math.max(0, metrics.lossPct)
      : null;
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
    estimatedPath !== null ? '路径估算' : knownMinimum !== null ? '已知最低值' : '延迟';
  const networkOneWay = networkRttMs === null ? null : Math.round((networkRttMs / 2) * 10) / 10;
  const phoneBufferValue = phoneBufferMs === null ? '--' : `${phoneBufferMs} ms`;
  const networkOneWayValue = networkOneWay === null ? '--' : `~${networkOneWay} ms`;
  const outputQueueValue = outputBufferMs === null ? '不可用' : `${outputBufferMs} ms`;
  const networkRttValue = networkRttMs === null ? '无数据' : `${networkRttMs} ms`;
  const jitterValue = jitterMs === null ? '--' : `${jitterMs} ms`;
  const lossValue = lossPct === null ? '--' : `${lossPct.toFixed(1)} %`;
  // Session totals, in seconds: 10ms per frame. These are the two things you
  // actually hear as a glitch — a syllable that vanished (frames dropped) and
  // one that repeated (frames played twice).
  const droppedMs = (metrics.droppedFrames ?? 0) * 10;
  const replayedMs = (metrics.replayedFrames ?? 0) * 10;
  const continuityClean = droppedMs === 0 && replayedMs === 0;
  const continuityValue = continuityClean
    ? '0 次'
    : `丢 ${(droppedMs / 1000).toFixed(1)}s / 重 ${(replayedMs / 1000).toFixed(1)}s`;

  return (
    <div
      className="mt-2.5 flex w-full flex-col gap-2 animate-[fade-in_200ms_ease-out]"
      role="group"
      aria-label="连接指标"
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
        <div className="flex items-center gap-2" aria-label="近期延迟趋势">
          <svg
            className="h-7 min-w-0 flex-1 text-primary"
            viewBox="0 0 120 28"
            role="img"
            aria-label="近期延迟读数"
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
          延迟构成
        </summary>
        <div className="mt-2 grid grid-cols-2 gap-x-4 gap-y-2 text-xs">
          <div className="flex justify-between gap-2">
            <span className="text-muted-foreground">手机缓冲</span>
            <span className="tabular-nums">{phoneBufferValue}</span>
          </div>
          <div className="flex justify-between gap-2">
            <span className="text-muted-foreground">网络单向延迟</span>
            <span className="tabular-nums">{networkOneWayValue}</span>
          </div>
          <div className="flex justify-between gap-2">
            <span className="text-muted-foreground">Android 输出队列</span>
            <span className="tabular-nums">{outputQueueValue}</span>
          </div>
          <div className="flex justify-between gap-2">
            <span className="text-muted-foreground">网络往返时间</span>
            <span className="tabular-nums">{networkRttValue}</span>
          </div>
          <div className="flex justify-between gap-2">
            <span className="text-muted-foreground">抖动</span>
            <span className="tabular-nums">{jitterValue}</span>
          </div>
          <div className="flex justify-between gap-2">
            <span className="text-muted-foreground">丢包</span>
            <span className="tabular-nums">{lossValue}</span>
          </div>
          <div className="col-span-2 flex justify-between gap-2 border-t border-border/40 pt-2">
            <span className="text-muted-foreground">播放不连续（本次连接）</span>
            <span
              className={`tabular-nums ${
                continuityClean ? 'text-status-ok' : 'text-status-warn'
              }`}
            >
              {continuityValue}
            </span>
          </div>
        </div>
        <p className="mt-2 text-[10px] leading-relaxed text-muted-foreground">
          该估算由手机缓冲驻留时间、实测网络往返时间的一半，以及 Android 输出队列组成。
          它不包含电脑端采集/编码延迟，也不包含最终 DAC
          或蓝牙编解码延迟，因此不是经过校准的实际听感延迟。 显示 ≥ 时，仅代表已知部分之和。
          「播放不连续」统计本次连接中被丢弃和重复播放的音频时长，是吞字、叠字的客观依据。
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
