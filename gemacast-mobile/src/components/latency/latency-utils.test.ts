import { describe, expect, it } from 'bun:test';
import {
  calculatePathLatencyMs,
  knownMinimumLatencyMs,
  measuredPathLatencyMs,
  latencyPolylinePoints,
  validLatencyMs,
} from './latency-utils';

describe('validLatencyMs', () => {
  it('accepts finite non-negative latency readings, including zero', () => {
    expect(validLatencyMs(0)).toBe(0);
    expect(validLatencyMs(12.5)).toBe(12.5);
  });

  it.each([null, -1, Number.NaN, Number.POSITIVE_INFINITY, Number.NEGATIVE_INFINITY])(
    'rejects invalid reading %s',
    (value) => {
      expect(validLatencyMs(value)).toBeNull();
    },
  );
});

describe('latencyPolylinePoints', () => {
  it('returns no line when fewer than two valid samples remain', () => {
    expect(latencyPolylinePoints([])).toBe('');
    expect(latencyPolylinePoints([15])).toBe('');
    expect(latencyPolylinePoints([Number.NaN, -2, 15])).toBe('');
  });

  it('filters invalid samples before calculating the chart geometry', () => {
    expect(latencyPolylinePoints([10, Number.NaN, 30])).toBe('0.0,26.0 120.0,4.0');
  });

  it('keeps a flat series inside the chart bounds', () => {
    expect(latencyPolylinePoints([20, 20])).toBe('0.0,26.0 120.0,26.0');
  });
});

describe('latency calculations', () => {
  it('uses the same unrounded components for the estimate and known minimum', () => {
    expect(knownMinimumLatencyMs(20.4, 8.4)).toBe(28.8);
    expect(knownMinimumLatencyMs(20.4, null)).toBe(20.4);
    expect(knownMinimumLatencyMs(null, 8.4)).toBe(8.4);
    expect(knownMinimumLatencyMs(null, null)).toBeNull();
    expect(calculatePathLatencyMs(20.4, 8.4, 9)).toBe(33);
  });

  it('falls back to the known minimum when RTT is unavailable or invalid', () => {
    expect(calculatePathLatencyMs(20, 8, null)).toBe(28);
    expect(calculatePathLatencyMs(20, 8, Number.NaN)).toBe(28);
  });

  it('does not treat a known minimum as a measured path history sample', () => {
    expect(measuredPathLatencyMs(20, 8, null)).toBeNull();
    expect(measuredPathLatencyMs(20, 8, Number.NaN)).toBeNull();
  });

  it('records a path estimate only when all path components are measured', () => {
    expect(measuredPathLatencyMs(20, 8, 10)).toBe(33);
    expect(measuredPathLatencyMs(Number.NaN, 8, 10)).toBeNull();
  });

  it('returns no estimate when either required buffer measurement is invalid', () => {
    expect(calculatePathLatencyMs(Number.NaN, 8, 10)).toBeNull();
    expect(calculatePathLatencyMs(20, -1, 10)).toBeNull();
  });
});
