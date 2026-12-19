import type { NetworkLink } from './types';

/**
 * The window "自动" actually runs in, per effective link.
 *
 * This mirrors `JitterConfig::for_link_pair` in
 * `gemacast-core/src/domain/types.rs` one-for-one. It exists only so the UI can
 * tell the user *which* tier Auto picked and how deep the buffer is allowed to
 * go — the backend stays the single source of truth for the values that are
 * actually applied. `auto-tier.test.ts` pins the two together.
 */
export type AutoTier = {
  link: NetworkLink;
  /** Short label for the picked tier, e.g. "5 GHz". */
  label: string;
  minMs: number;
  capMs: number;
};

const TIERS: Record<NetworkLink, Omit<AutoTier, 'link'>> = {
  ethernet: { label: '以太网', minMs: 5, capMs: 200 },
  wifi5Ghz: { label: '5 GHz', minMs: 30, capMs: 400 },
  wifi2_4Ghz: { label: '2.4 GHz', minMs: 30, capMs: 800 },
  wifiUnknown: { label: 'Wi-Fi', minMs: 30, capMs: 1000 },
  unknown: { label: '未知网络', minMs: 30, capMs: 1000 },
};

export function autoTierFor(link: NetworkLink): AutoTier {
  const tier = TIERS[link] ?? TIERS.unknown;
  return { link, ...tier };
}

/** One-line summary for the readout, e.g. "自动 · 5 GHz 30–400 ms". */
export function formatAutoTier(tier: AutoTier): string {
  return `自动 · ${tier.label} ${tier.minMs}–${tier.capMs} ms`;
}
