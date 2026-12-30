import { describe, expect, it } from 'bun:test';
import { displayVersion } from './display-version';

describe('displayVersion', () => {
  it('keeps only the two public version parts', () => {
    expect(displayVersion('4.7.0')).toBe('4.7');
    expect(displayVersion('4.6.2')).toBe('4.6');
    expect(displayVersion('4.10.3')).toBe('4.10');
    expect(displayVersion('v4.8.1')).toBe('4.8');
  });

  it('keeps already two-part versions unchanged', () => {
    expect(displayVersion('4.7')).toBe('4.7');
  });

  it('falls back to the raw string when no numeric version is present', () => {
    expect(displayVersion('dev')).toBe('dev');
  });
});
