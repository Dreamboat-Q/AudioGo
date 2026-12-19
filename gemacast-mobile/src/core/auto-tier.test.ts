import { describe, expect, it } from 'bun:test';
import { autoTierFor, formatAutoTier } from './auto-tier';

/**
 * These numbers are copied from `JitterConfig::for_link_pair`
 * (`gemacast-core/src/domain/types.rs`). If the Rust table moves, this test is
 * where the drift surfaces — the UI would otherwise advertise a window the
 * buffer is not actually allowed to use.
 */
describe('autoTierFor', () => {
  it('matches the backend window for every link type', () => {
    expect(autoTierFor('ethernet')).toMatchObject({ minMs: 5, capMs: 200 });
    expect(autoTierFor('wifi5Ghz')).toMatchObject({ minMs: 30, capMs: 400 });
    expect(autoTierFor('wifi2_4Ghz')).toMatchObject({ minMs: 30, capMs: 800 });
    expect(autoTierFor('wifiUnknown')).toMatchObject({ minMs: 30, capMs: 1000 });
    expect(autoTierFor('unknown')).toMatchObject({ minMs: 30, capMs: 1000 });
  });

  it('never advertises a floor below one and a half Opus frames', () => {
    for (const link of [
      'ethernet',
      'wifi5Ghz',
      'wifi2_4Ghz',
      'wifiUnknown',
      'unknown',
    ] as const) {
      expect(autoTierFor(link).minMs).toBeGreaterThanOrEqual(5);
      expect(autoTierFor(link).capMs).toBeGreaterThan(autoTierFor(link).minMs);
    }
  });

  it('falls back to the unknown tier for an unrecognised value', () => {
    // Defensive: a newer backend link variant must not blank the readout.
    expect(autoTierFor('wifi6Ghz' as never)).toMatchObject({ minMs: 30, capMs: 1000 });
  });

  it('formats the summary the readout shows', () => {
    expect(formatAutoTier(autoTierFor('wifi5Ghz'))).toBe('自动 · 5 GHz 30–400 ms');
  });
});
