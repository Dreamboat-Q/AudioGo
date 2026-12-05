export function validLatencyMs(value: number | null): number | null {
  return value !== null && Number.isFinite(value) && value >= 0 ? value : null;
}

export function knownMinimumLatencyMs(
  phoneBufferMs: number | null,
  outputBufferMs: number | null,
): number | null {
  const known = [validLatencyMs(phoneBufferMs), validLatencyMs(outputBufferMs)].filter(
    (value): value is number => value !== null,
  );
  if (known.length === 0) return null;
  return Math.round(known.reduce((sum, value) => sum + value, 0) * 10) / 10;
}

export function calculatePathLatencyMs(
  phoneBufferMs: number | null,
  outputBufferMs: number | null,
  networkRttMs: number | null,
): number | null {
  const phone = validLatencyMs(phoneBufferMs);
  const output = validLatencyMs(outputBufferMs);
  if (phone === null || output === null) return null;

  const rtt = validLatencyMs(networkRttMs);
  return Math.round(phone + output + (rtt !== null ? rtt / 2 : 0));
}

/**
 * Returns a path estimate only when the UDP echo RTT is measured. Buffer-only
 * values are a known lower bound, not a latency sample for the history graph.
 */
export function measuredPathLatencyMs(
  phoneBufferMs: number | null,
  outputBufferMs: number | null,
  networkRttMs: number | null,
): number | null {
  if (validLatencyMs(networkRttMs) === null) return null;
  return calculatePathLatencyMs(phoneBufferMs, outputBufferMs, networkRttMs);
}

export function latencyPolylinePoints(values: number[]): string {
  const samples = values.filter((value) => validLatencyMs(value) !== null);
  if (samples.length < 2) return '';

  const minimum = Math.min(...samples);
  const maximum = Math.max(...samples);
  const spread = Math.max(8, maximum - minimum);
  return samples
    .map((value, index) => {
      const x = (index / (samples.length - 1)) * 120;
      const y = 26 - ((value - minimum) / spread) * 22;
      return `${x.toFixed(1)},${y.toFixed(1)}`;
    })
    .join(' ');
}
