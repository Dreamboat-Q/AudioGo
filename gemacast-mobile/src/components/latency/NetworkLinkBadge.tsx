import { Globe, HelpCircle, Wifi, type LucideIcon } from 'lucide-react';
import { Status, type AutoResolution, type NetworkLink, type NetworkLinkPairInfo } from '../../core/types';
import { autoTierFor, formatAutoTier } from '../../core/auto-tier';
import { useAppStore } from '../../stores/app-store';

type LinkMeta = {
  icon: LucideIcon;
  label: string;
  color: string;
};

function getLinkMeta(link: NetworkLink): LinkMeta {
  switch (link) {
    case 'wifi5Ghz':
      return { icon: Wifi, label: '5 GHz', color: 'text-accent-aqua' };
    case 'wifi2_4Ghz':
      return { icon: Wifi, label: '2.4 GHz', color: 'text-accent-yellow' };
    case 'ethernet':
      return { icon: Globe, label: '以太网', color: 'text-accent-aqua' };
    case 'wifiUnknown':
      return { icon: Wifi, label: 'Wi-Fi', color: 'text-muted-foreground' };
    default:
      return { icon: HelpCircle, label: '未知', color: 'text-muted-foreground/60' };
  }
}

type NetworkLinkBadgeViewProps = {
  linkPair: NetworkLinkPairInfo | null;
  withLeadingSeparator?: boolean;
  /** When the buffer preset is "auto", also show the window Auto resolved to. */
  autoPreset?: boolean;
  /**
   * What Auto actually decided from measurements. When present it replaces the
   * band-derived tier text, because it is the real decision (and carries the
   * jitter figure that produced it).
   */
  autoResolution?: AutoResolution | null;
};

export function NetworkLinkBadgeView({
  linkPair,
  withLeadingSeparator = false,
  autoPreset = false,
  autoResolution = null,
}: NetworkLinkBadgeViewProps) {
  if (!linkPair) return null;
  const effective = getLinkMeta(linkPair.effective);
  const phone = getLinkMeta(linkPair.phone);
  const pc = getLinkMeta(linkPair.pc);
  const EffectiveIcon = effective.icon;
  // Auto is not "low latency" or "fast": it is a *window* chosen from the
  // measured link. Showing the numbers makes a later re-measure (the phone
  // sliding onto 2.4 GHz) visible instead of silently re-buffering.
  const tier = autoTierFor(linkPair.effective);
  const tierText = autoResolution
    ? `→ ${autoResolution.presetLabel}`
    : formatAutoTier(tier);
  const baseTitle =
    linkPair.phone === linkPair.pc
      ? `连接方式：${effective.label}`
      : `手机：${phone.label}，电脑：${pc.label} — 缓冲按 ${effective.label} 调整`;
  const title = autoPreset
    ? autoResolution
      ? `${baseTitle}\n${autoResolution.reason}`
      : `${baseTitle}\n自动档：${tier.label}，缓冲在 ${tier.minMs}–${tier.capMs} ms 之间自适应`
    : baseTitle;

  return (
    <div
      id="network-link-badge"
      className="inline-flex min-w-0 items-center gap-1.5 text-[11px] font-medium"
      title={title}
    >
      {withLeadingSeparator && (
        <span aria-hidden="true" className="text-muted-foreground/40">
          |
        </span>
      )}
      <EffectiveIcon size={12} className={`shrink-0 ${effective.color}`} aria-hidden="true" />
      <span className={`truncate ${effective.color}`}>{effective.label}</span>
      {autoPreset && (
        <span id="auto-tier-badge" className="truncate text-muted-foreground/70">
          {tierText}
        </span>
      )}
    </div>
  );
}

type NetworkLinkBadgeProps = {
  withLeadingSeparator?: boolean;
};

export function NetworkLinkBadge({ withLeadingSeparator = false }: NetworkLinkBadgeProps = {}) {
  const linkPair = useAppStore((state) => state.networkLinkPair);
  const status = useAppStore((state) => state.status);
  const bufferPreset = useAppStore((state) => state.settings.bufferPreset);
  const autoResolution = useAppStore((state) => state.autoResolution);
  const visible = [Status.Connected, Status.Playing, Status.Paused].includes(status);
  return (
    <NetworkLinkBadgeView
      linkPair={visible ? linkPair : null}
      withLeadingSeparator={withLeadingSeparator}
      autoPreset={bufferPreset === 'auto'}
      autoResolution={bufferPreset === 'auto' ? autoResolution : null}
    />
  );
}

