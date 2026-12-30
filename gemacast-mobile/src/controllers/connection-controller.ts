import { useAppStore } from '../stores/app-store';
import { playbackController } from './playback-controller';
import { tauriBridge, resolveBitrate, type ActiveSessionSnapshot } from '../core/tauri-bridge';
import { GemaCastError } from '../core/error';
import { getPresetConfig } from '../core/presets';
import { AutoPresetSelector } from '../core/auto-preset';
import { loadLastStreamer, rememberPcName, saveLastStreamer } from '../core/persistence';
import { Status } from '../core/types';
import type { AudioSource, DiscoveredStreamer, Result } from '../core/types';
import { ok, err } from '../core/types';

const store = useAppStore;

const AUTO_RECONNECT_DISCOVERY_SETTLE_MS = 1800;

/**
 * How often Auto re-measures the link while connected. Long enough to cost
 * nothing (one local Wi-Fi band read, no traffic), short enough to catch a
 * band change while the user is still watching the same video.
 */
const LINK_REFRESH_INTERVAL_MS = 120_000;

/**
 * How often Auto re-scores the preset from measured jitter. This is a pure
 * in-memory read of the metrics the receive path already publishes — no probe,
 * no traffic — so it can run often enough to react to a link that degrades
 * mid-video without waiting for the next full re-measure.
 *
 * Five seconds, not fifteen: with the selector's three-sample confirmation this
 * is the shortest reaction that still averages over a burst, and the whole
 * "Auto never comes down" report was measured in tens of seconds.
 */
const AUTO_PRESET_INTERVAL_MS = 5_000;

const TERMINAL_CONNECT_ERROR_CODES = [
  'pairing_cancelled',
  'pairing_rejected',
  'pairing_expired',
  'authentication_failed',
  'pairing_capacity_exhausted',
  'pairing_persistence_failed',
  'unauthorized',
  'streamer_offline',
];

export function isTerminalConnectError(error: unknown): boolean {
  const message = error instanceof Error ? error.message : String(error);
  const normalized = message.toLowerCase();
  return TERMINAL_CONNECT_ERROR_CODES.some((code) => normalized.includes(code));
}

export function getPairingDecisionWarning(error: unknown): string | null {
  const message = error instanceof Error ? error.message : String(error);
  const normalized = message.toLowerCase();
  if (normalized.includes('pairing_cancelled') || normalized.includes('cancelled on the phone')) {
    return '手机端已取消配对';
  }
  if (normalized.includes('pairing_rejected') || normalized.includes('rejected on the pc')) {
    return '电脑端已拒绝配对请求';
  }
  return null;
}

async function connectWithRetry(
  args: Parameters<typeof tauriBridge.connectToStreamer>[0],
  maxRetries: number,
  delayMs: number,
): Promise<void> {
  let lastError: unknown;
  for (let attempt = 0; attempt <= maxRetries; attempt++) {
    try {
      await tauriBridge.connectToStreamer(args);
      return;
    } catch (e) {
      lastError = e;
      if (isTerminalConnectError(e)) throw e;
      if (attempt < maxRetries) {
        console.warn(`Connection attempt ${attempt + 1} failed, retrying in ${delayMs}ms...`, e);
        await new Promise((r) => setTimeout(r, delayMs));
      }
    }
  }
  throw lastError;
}

export class ConnectionController {
  private disconnecting = false;

  /**
   * Auto preset re-evaluation timer.
   *
   * "Auto" used to be resolved once, from the link pair cached at connect time,
   * so a phone that moved onto a worse band kept the old window forever. While
   * connected we keep asking the backend to re-measure; a non-Auto preset is a
   * no-op on the Rust side, so this is safe to run unconditionally.
   */
  private linkRefreshTimer: ReturnType<typeof setInterval> | null = null;
  private autoPresetTimer: ReturnType<typeof setInterval> | null = null;
  private autoSelector = new AutoPresetSelector();
  private linkRefreshInFlight = false;

  private startLinkRefresh() {
    this.stopLinkRefresh();
    this.linkRefreshTimer = setInterval(() => {
      void this.refreshLinkPair();
    }, LINK_REFRESH_INTERVAL_MS);
    this.autoPresetTimer = setInterval(() => {
      void this.resolveAutoPreset();
    }, AUTO_PRESET_INTERVAL_MS);
  }

  private stopLinkRefresh() {
    if (this.linkRefreshTimer !== null) {
      clearInterval(this.linkRefreshTimer);
      this.linkRefreshTimer = null;
    }
    if (this.autoPresetTimer !== null) {
      clearInterval(this.autoPresetTimer);
      this.autoPresetTimer = null;
    }
    this.autoSelector.reset();
    this.linkRefreshInFlight = false;
  }

  /**
   * Auto preset resolution: score the measured link, pick the lowest-latency
   * window that can still cover it, and publish *why* to the home screen.
   *
   * Only runs while the preset is `auto`; any explicit preset owns the config
   * and this must not fight it.
   */
  private async resolveAutoPreset() {
    const state = store.getState();
    if (![Status.Connected, Status.Playing, Status.Paused].includes(state.status)) return;
    if (state.settings.bufferPreset !== 'auto') {
      this.autoSelector.reset();
      if (state.autoResolution !== null) store.getState().patch({ autoResolution: null });
      return;
    }
    const pair = state.networkLinkPair;
    if (!pair) return;

    const jitterMs = state.metrics.jitterMs ?? 0;
    // Loss comes from the receive path's sequence-gap estimate. Unknown (null)
    // is treated as zero rather than as a reason to widen the window: a link
    // that has not reported loss yet is not a link that is losing audio.
    const lossPct = state.metrics.lossPct ?? 0;
    const decision = this.autoSelector.decide(
      { link: pair.effective, jitterMs, lossPct },
      Date.now(),
    );
    // Seed the badge with the band floor when Auto starts or its floor changes;
    // afterwards playback telemetry drives the label with the live effective
    // target, so the 5 s selector tick must not overwrite it with the floor.
    if (decision.changed || state.autoResolution === null) {
      store.getState().patch({
        autoResolution: {
          presetId: decision.presetId,
          presetLabel: `${decision.targetMs}ms/${decision.targetFrames}帧`,
          reason: decision.reason,
        },
      });
    }

    if (!decision.changed) return;
    try {
      await tauriBridge.updateJitterConfig({ jitterConfig: decision.config });
      console.info(
        '[Auto] depth →',
        `${decision.targetMs}ms`,
        `(${decision.targetFrames} frames, needed ${decision.requiredMs}ms)`,
        decision.reason,
      );
    } catch (error) {
      console.warn('Failed to apply auto preset', error);
    }
  }

  private async refreshLinkPair() {
    const state = store.getState();
    if (
      this.linkRefreshInFlight ||
      ![Status.Connected, Status.Playing, Status.Paused].includes(state.status)
    ) {
      return;
    }
    this.linkRefreshInFlight = true;
    try {
      const pair = await tauriBridge.refreshNetworkLinkPair();
      if (pair) store.getState().setNetworkLinkPair(pair);
    } catch (e) {
      console.warn('Failed to refresh network link pair:', e);
    } finally {
      this.linkRefreshInFlight = false;
    }
  }
  private autoReconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private autoReconnectInProgress = false;
  private autoReconnectGeneration = 0;
  private autoReconnectNextAttemptAt = 0;
  /**
   * Sticky in-memory stop latch for an explicit user disconnect (tile or
   * notification). Store fields like isSuspended can be rehydrated by the
   * periodic network refresh or visibility events; this latch cannot, and is
   * only cleared by an explicit start (tile tap / manual connect). A fresh
   * WebView gets a fresh latch, matching "opening the app auto-connects".
   */
  private userStopped = false;

  private cancelScheduledAutoReconnect(): void {
    this.autoReconnectGeneration += 1;
    if (this.autoReconnectTimer !== null) clearTimeout(this.autoReconnectTimer);
    this.autoReconnectTimer = null;
    this.autoReconnectNextAttemptAt = 0;
  }

  /**
   * Batch initial presence announcements, then choose among already-paired
   * PCs using measured HTTPS probe RTT. Unknown PCs are never auto-paired.
   */
  scheduleAutoReconnect(delayMs = AUTO_RECONNECT_DISCOVERY_SETTLE_MS): void {
    if (this.userStopped) return;
    const state = store.getState();
    if (
      !state.settings.autoReconnect ||
      state.isSuspended ||
      (state.status !== Status.Listening && state.status !== Status.Idle)
    ) {
      return;
    }

    if (this.autoReconnectInProgress) return;
    if (Date.now() < this.autoReconnectNextAttemptAt) return;
    if (this.autoReconnectTimer !== null) return;

    this.autoReconnectTimer = setTimeout(
      () => {
        this.autoReconnectTimer = null;
        void this.reconnectToBestPairedStreamer();
      },
      Math.max(0, delayMs),
    );
  }

  async reconnectToBestPairedStreamer(): Promise<void> {
    if (this.userStopped) return;
    if (this.autoReconnectInProgress) return;
    const initial = store.getState();
    if (
      !initial.settings.autoReconnect ||
      initial.isSuspended ||
      (initial.status !== Status.Listening && initial.status !== Status.Idle)
    ) {
      return;
    }

    this.autoReconnectInProgress = true;
    const generation = this.autoReconnectGeneration;
    const previousId = initial.lastConnectedStreamer?.deviceId ?? null;
    let foundCandidates = false;
    try {
      // Restrict automatic selection to identities that the phone has already
      // paired. First-time pairing must continue to require explicit approval.
      const pairedIds = await tauriBridge.getPairedPcIds().catch(() => []);
      const state = store.getState();
      if (
        generation !== this.autoReconnectGeneration ||
        !state.settings.autoReconnect ||
        state.isSuspended ||
        (state.status !== Status.Listening && state.status !== Status.Idle)
      ) {
        return;
      }

      const paired = new Set(pairedIds);
      const candidates = state.discoveredStreamers.filter(
        (streamer) => !streamer.isOffline && paired.has(streamer.deviceId),
      );
      foundCandidates = candidates.length > 0;
      if (!foundCandidates) return;

      // Probe candidates concurrently. The subsequent connect still enforces
      // the persisted PC certificate pin before a session can be established.
      const measured = await Promise.all(
        candidates.map(async (streamer) => {
          const ip = streamer.addr.split(':')[0];
          const startedAt = performance.now();
          try {
            const presence = await tauriBridge.probeStreamer({
              ip,
              deviceId: state.deviceInfo.deviceId,
            });
            const rttMs = Math.max(0, performance.now() - startedAt);
            // The probe's deviceRegistered field reflects the PC's transient
            // active-session registry, not its persisted pairing trust. A PC
            // restart or expired session can legitimately return false for a
            // phone that is still trusted. The local paired-ID allowlist limits
            // candidates; connect() re-verifies the pinned PC identity.
            if (presence.deviceId !== streamer.deviceId || presence.isOffline) {
              return null;
            }
            return {
              streamer: {
                ...streamer,
                deviceName: presence.streamerName || streamer.deviceName,
              },
              rttMs,
            };
          } catch {
            return null;
          }
        }),
      );

      const validCandidates = measured.filter((candidate) => candidate !== null);
      const ranked = validCandidates.sort((a, b) => {
        const latencyDifference = a.rttMs - b.rttMs;
        if (latencyDifference !== 0) return latencyDifference;
        if (previousId && a.streamer.deviceId === previousId) return -1;
        if (previousId && b.streamer.deviceId === previousId) return 1;
        return a.streamer.deviceId.localeCompare(b.streamer.deviceId);
      });

      // A candidate can disappear between probe and connect. Try the next
      // measured server silently instead of surfacing a transient error popup.
      for (const candidate of ranked) {
        const current = store.getState();
        if (
          generation !== this.autoReconnectGeneration ||
          !current.settings.autoReconnect ||
          current.isSuspended ||
          (current.status !== Status.Listening && current.status !== Status.Idle)
        ) {
          return;
        }
        const result = await this.connect(candidate.streamer, { silent: true });
        if (result.ok) return;
      }
    } finally {
      this.autoReconnectInProgress = false;
      const shouldBackoff =
        foundCandidates &&
        generation === this.autoReconnectGeneration &&
        store.getState().status !== Status.Connected;
      if (shouldBackoff) this.autoReconnectNextAttemptAt = Date.now() + 3000;
    }
  }

  async connect(
    streamer: DiscoveredStreamer,
    options: { silent?: boolean } = {},
  ): Promise<Result<true, GemaCastError>> {
    if (!options.silent) {
      this.userStopped = false;
      this.cancelScheduledAutoReconnect();
    }
    store.getState().patch({
      isLoading: true,
      status: Status.Connecting,
      isSuspended: false,
      connectingStreamerId: streamer.deviceId,
    });

    try {
      const state = store.getState();
      const ip = streamer.addr.split(':')[0];
      const settings = state.settings;
      const config = getPresetConfig(settings.bufferPreset, settings.customJitterConfig);

      // The only supported phone-to-PC transport is wireless Wi-Fi/LAN.
      const args = {
        ip,
        deviceId: state.deviceInfo.deviceId,
        deviceName: state.deviceInfo.deviceName,
        streamerDeviceId: streamer.deviceId,
        streamerDeviceName: streamer.deviceName,
        exclusiveMode: settings.exclusiveMode,
        jitterConfig: config,
        bitratePreset: settings.bitratePreset,
        customBitrateKbps: settings.customBitrateKbps,
      };

      // Seed the backend's in-memory mix before the output stream is created.
      // This restores persisted gain/matching on app-open and link-loss reconnect,
      // and ensures initial_volume uses the user's actual saved playback settings.
      await tauriBridge.applyPlaybackSettings({
        gainDb: settings.gainDb,
        matchPcVolume: settings.matchPcVolume,
      });

      await connectWithRetry(args, 0, 300);

      // Apply the saved quality floor right after the session exists. The floor
      // is not part of the connect payload (it belongs to the bitrate control
      // path), so a fresh session would otherwise run unfloored until the user
      // touched the bitrate setting.
      if (settings.minBitrateKbps > 0) {
        tauriBridge
          .changeAudioBitrate({
            ip,
            deviceId: state.deviceInfo.deviceId,
            bitrate: resolveBitrate(settings.bitratePreset, settings.customBitrateKbps),
            minBitrate: settings.minBitrateKbps * 1000,
          })
          .catch((e) => console.warn('Failed to apply quality floor:', e));
      }

      tauriBridge
        .establishWebsocket({ streamerIp: ip, deviceId: state.deviceInfo.deviceId })
        .catch((e) => console.warn('WebSocket setup failed (non-fatal):', e));

      saveLastStreamer(streamer);
      rememberPcName(streamer.deviceId, streamer.deviceName);

      store.getState().dismissError();
      store.getState().patch({
        connectedStreamer: streamer,
        connectingStreamerId: null,
        lastConnectedStreamer: streamer,
        status: Status.Connected,
        connectionHealth: 'ok',
        reconnectAttempts: 0,
        isLoading: false,
      });

      void this.fetchAudioSources(streamer);
      void this.refreshProcessList(streamer);

      tauriBridge
        .getNetworkLinkPair()
        .then((pair) => {
          store.getState().setNetworkLinkPair(pair);
          // Resolve Auto right away, so the first seconds of playback already
          // run on the scored preset instead of the generic window.
          void this.resolveAutoPreset();
        })
        .catch((e) => console.warn('Failed to fetch network link pair:', e));

      this.startLinkRefresh();

      return ok(true);
    } catch (e) {
      const pairingWarning = getPairingDecisionWarning(e);
      const error = pairingWarning
        ? GemaCastError.from(pairingWarning)
        : GemaCastError.failedToStartPlayback(e);
      if (!options.silent) store.getState().displayError(error);
      store.getState().patch({
        isLoading: false,
        status: Status.Listening,
        connectingStreamerId: null,
        lastConnectedStreamer: isTerminalConnectError(e)
          ? null
          : store.getState().lastConnectedStreamer,
      });
      return err(error);
    }
  }

  async disconnect(forgetStreamer = true): Promise<Result<true, GemaCastError>> {
    if (forgetStreamer) this.cancelScheduledAutoReconnect();
    const state = store.getState();

    if (state.status === Status.Listening || state.status === Status.Idle || this.disconnecting) {
      return ok(true);
    }

    this.disconnecting = true;
    this.stopLinkRefresh();

    const streamer = state.connectedStreamer;
    const retainedStreamer = streamer ?? state.lastConnectedStreamer;

    store.getState().patch({
      status: Status.Listening,
      lastConnectedStreamer: forgetStreamer ? null : retainedStreamer,
      isSuspended: !forgetStreamer,
    });
    store.getState().setLoading(true);

    try {
      if (!streamer) {
        store.getState().patch({
          connectedStreamer: null,
          lastConnectedStreamer: forgetStreamer ? null : retainedStreamer,
          status: Status.Listening,
          connectionHealth: 'ok',
          reconnectAttempts: 0,
          isLoading: false,
          isSuspended: !forgetStreamer,
          networkLinkPair: null,
          pcOutputVolume: null,
          pcOutputMuted: null,
        });
        store.getState().resetMetrics();
        tauriBridge.notifyStreamingStopped().catch(console.warn);
        return ok(true);
      }

      try {
        const ip = streamer.addr.split(':')[0];
        await tauriBridge.disconnectFromStreamer({
          ip,
          deviceId: state.deviceInfo.deviceId,
        });
        await new Promise((r) => setTimeout(r, 150));
        tauriBridge.killPlayback().catch(console.warn);
      } catch (e) {
        console.warn('disconnect_from_streamer IPC failed:', e);
        await new Promise((r) => setTimeout(r, 150));
        tauriBridge.killPlayback().catch(console.warn);
      }

      store.getState().patch({
        connectedStreamer: null,
        lastConnectedStreamer: forgetStreamer ? null : retainedStreamer,
        status: Status.Listening,
        connectionHealth: 'ok',
        reconnectAttempts: 0,
        isLoading: false,
        isSuspended: !forgetStreamer,
        audioSources: [],
        currentAudioSource: { type: 'desktop' },
        streamerCapabilities: null,
        processList: [],
        networkLinkPair: null,
        pcOutputVolume: null,
        pcOutputMuted: null,
      });
      store.getState().resetMetrics();
      return ok(true);
    } finally {
      this.disconnecting = false;
    }
  }

  streamerTimedOut(deviceId: string) {
    const state = store.getState();
    const list = state.discoveredStreamers.filter((s) => s.deviceId !== deviceId);
    store.getState().setDiscoveredStreamers(list);

    if (state.connectedStreamer?.deviceId === deviceId) {
      // A connected PC timing out on Presence while Wi-Fi is up is the same
      // PC-only loss as a playback timeout (PC reboot / app restart). Route it
      // through hot reconnect instead of kill_playback so it never auto-pauses.
      if (state.status === Status.Connected || state.status === Status.Playing) {
        void this.linkLost('pc');
        return;
      }
      store.getState().displayError(GemaCastError.streamerTimeout());
      store.getState().patch({
        connectionHealth: 'lost',
        status: Status.Listening,
        connectedStreamer: null,
      });
      store.getState().resetMetrics();
      tauriBridge.killPlayback().catch(console.warn);
    }
  }

  forceDisconnect(forgetStreamer = true) {
    if (forgetStreamer) this.cancelScheduledAutoReconnect();
    const state = store.getState();
    if (
      state.status === Status.Listening ||
      state.status === Status.Idle ||
      state.status === Status.Connecting
    ) {
      return;
    }

    store.getState().patch({
      connectedStreamer: null,
      lastConnectedStreamer: forgetStreamer ? null : state.lastConnectedStreamer,
      status: Status.Listening,
      connectionHealth: 'ok',
      reconnectAttempts: 0,
      isSuspended: !forgetStreamer,
    });
    store.getState().resetMetrics();
    tauriBridge.notifyStreamingStopped().catch(console.warn);
    tauriBridge.killPlayback().catch(console.warn);
  }

  /**
   * An explicit user stop (tile or notification Disconnect) must stay stopped
   * even while the background WebView is still alive. Without this, the next
   * periodic `streamer-discovered` event sees a paired PC and auto-reconnects
   * a few seconds after the user turned streaming off.
   */
  markUserDisconnected(): void {
    this.userStopped = true;
    this.cancelScheduledAutoReconnect();
    store.getState().patch({ isSuspended: true });
  }

  async reconnectFromTile(): Promise<void> {
    const state = store.getState();
    // Paused is dormant, not offline: a paused stream keeps its notification and
    // media session alive precisely so a tile tap can wake it. Treating Paused
    // like Connected here made the tile a silent no-op whenever the WebView was
    // still alive in the background.
    if (state.status === Status.Paused) {
      this.userStopped = false;
      store.getState().patch({ isSuspended: false });
      await playbackController.start();
      return;
    }
    if (
      state.status === Status.Connecting ||
      state.status === Status.Connected ||
      state.status === Status.Playing ||
      state.status === Status.Reconnecting
    ) {
      return;
    }
    // Tile tap is an explicit user start; clear the suspension left by a
    // previous tile/notification stop so reconnectOnAppOpen and the fallback
    // scheduleAutoReconnect are both eligible again.
    this.userStopped = false;
    store.getState().patch({ isSuspended: false });
    await this.reconnectOnAppOpen().catch(console.warn);
    const after = store.getState();
    if (after.status === Status.Listening || after.status === Status.Idle) {
      this.scheduleAutoReconnect(0);
    }
  }

  async reconnectOnAppOpen() {
    if (this.userStopped) return;
    const state = store.getState();
    if (!state.settings.autoReconnect) return;
    if (state.status !== Status.Listening && state.status !== Status.Idle) return;

    // The Rust side runs in a foreground service and can outlive the WebView:
    // locking the phone may destroy/recreate the page while the audio session
    // keeps playing. Ask the backend first — a live session is adopted as-is
    // instead of being torn down and reconnected over.
    const active = await tauriBridge.getActiveSession().catch((error) => {
      console.warn('Failed to query active session:', error);
      return null;
    });
    const afterQuery = store.getState();
    if (afterQuery.status !== Status.Listening && afterQuery.status !== Status.Idle) return;
    if (active && this.adoptActiveSession(active)) return;

    const streamer = loadLastStreamer();

    const wifiAvailable = await tauriBridge.getConnectionStatus().catch(() => state.wifiAvailable);
    if (!wifiAvailable) return;

    if (streamer) {
      store.getState().patch({
        lastConnectedStreamer: streamer,
        isSuspended: false,
      });
    }

    // If there is no cached last-PC record, the already-paired identity list is
    // still authoritative. Discover and probe those PCs; never auto-pair unknown IDs.
    if (state.discoveredStreamers.some((candidate) => !candidate.isOffline)) {
      await this.reconnectToBestPairedStreamer();
    }
  }

  /**
   * Re-attach the UI to a backend session that is still alive.
   *
   * Returns false when the live session cannot be matched to a known PC (no
   * discovered/cached record and no target IP), so the caller can fall through
   * to the normal discovery/reconnect path.
   */
  private adoptActiveSession(session: ActiveSessionSnapshot): boolean {
    const state = store.getState();
    const lastStreamer = state.lastConnectedStreamer ?? loadLastStreamer();
    const known =
      [state.connectedStreamer, lastStreamer, ...state.discoveredStreamers].find(
        (candidate): candidate is DiscoveredStreamer =>
          !!candidate && candidate.deviceId === session.deviceId,
      ) ?? undefined;

    const fallbackIp = session.targetIp ?? null;
    if (!known && !fallbackIp) return false;

    const knownIp = known?.addr ? known.addr.split(':')[0] : null;
    const ip = fallbackIp ?? knownIp;
    if (!ip) return false;

    const streamer: DiscoveredStreamer = {
      deviceId: session.deviceId,
      deviceName: known?.deviceName ?? session.deviceId,
      addr: knownIp === ip && known ? known.addr : `${ip}:0`,
      isOffline: false,
    };

    const discovered = state.discoveredStreamers.some((s) => s.deviceId === streamer.deviceId)
      ? state.discoveredStreamers.map((s) => (s.deviceId === streamer.deviceId ? streamer : s))
      : [...state.discoveredStreamers, streamer];

    store.getState().patch({
      connectedStreamer: streamer,
      lastConnectedStreamer: streamer,
      connectingStreamerId: null,
      discoveredStreamers: discovered,
      status: session.isPlaying ? Status.Playing : Status.Connected,
      connectionHealth: 'ok',
      reconnectAttempts: 0,
      isLoading: false,
      isSuspended: false,
    });
    console.info('[Session] Adopted live backend session for', streamer.deviceName);
    saveLastStreamer(streamer);
    rememberPcName(streamer.deviceId, streamer.deviceName);

    void this.fetchAudioSources(streamer);
    void this.refreshProcessList(streamer);

    tauriBridge
      .getNetworkLinkPair()
      .then((pair) => {
        store.getState().setNetworkLinkPair(pair);
        void this.resolveAutoPreset();
      })
      .catch((e) => console.warn('Failed to fetch network link pair:', e));

    this.startLinkRefresh();
    return true;
  }

  /**
   * Re-attach the UI to the session Rust rebuilt and resumed by itself when the
   * phone came back onto the home Wi-Fi. Cancels any JS auto-reconnect timer
   * that was queued by the same Presence frame, so both paths don't race.
   */
  adoptAutoResumed(ip: string, streamerDeviceId: string): void {
    const state = store.getState();
    if (state.status === Status.Connected || state.status === Status.Playing) return;

    const matched =
      state.lastConnectedStreamer?.deviceId === streamerDeviceId
        ? state.lastConnectedStreamer
        : state.discoveredStreamers.find((candidate) => candidate.deviceId === streamerDeviceId);
    const base = matched ?? state.lastConnectedStreamer;
    if (!base) return;

    this.cancelScheduledAutoReconnect();
    this.autoReconnectNextAttemptAt = 0;

    const port = base.addr.includes(':') ? base.addr.slice(base.addr.indexOf(':')) : ':0';
    const streamer: DiscoveredStreamer = {
      ...base,
      deviceId: streamerDeviceId || base.deviceId,
      deviceName:
        state.discoveredStreamers.find((candidate) => candidate.deviceId === streamerDeviceId)
          ?.deviceName ?? base.deviceName,
      addr: `${ip}${port}`,
      isOffline: false,
    };
    const discovered = state.discoveredStreamers.some(
      (candidate) => candidate.deviceId === streamer.deviceId,
    )
      ? state.discoveredStreamers.map((candidate) =>
          candidate.deviceId === streamer.deviceId ? streamer : candidate,
        )
      : [...state.discoveredStreamers, streamer];

    store.getState().patch({
      connectedStreamer: streamer,
      lastConnectedStreamer: streamer,
      connectingStreamerId: null,
      discoveredStreamers: discovered,
      status: Status.Playing,
      connectionHealth: 'ok',
      reconnectAttempts: 0,
      isLoading: false,
      isSuspended: false,
    });
    console.info('[Session] Auto-resumed background playback for', streamer.deviceName, 'at', ip);
    saveLastStreamer(streamer);
    rememberPcName(streamer.deviceId, streamer.deviceName);

    void this.fetchAudioSources(streamer);
    void this.refreshProcessList(streamer);
    tauriBridge
      .getNetworkLinkPair()
      .then((pair) => {
        store.getState().setNetworkLinkPair(pair);
        void this.resolveAutoPreset();
      })
      .catch((e) => console.warn('Failed to fetch network link pair:', e));
    this.startLinkRefresh();
  }

  /**
   * Link loss reason. `wifi` is leaving the LAN (allowed to auto-pause/sleep
   * until the home network returns). `pc` is the PC rebooting/restarting while
   * Wi-Fi is still up: keep the native session hot and PLAYING so it does not
   * auto-pause and resumes as soon as the PC reappears, even with the screen off.
   */
  async linkLost(reason: 'pc' | 'wifi' = 'pc') {
    const state = store.getState();
    if (
      state.status === Status.Listening ||
      state.status === Status.Idle ||
      state.status === Status.Connecting
    ) {
      return;
    }
    if (reason === 'pc' && state.status === Status.Reconnecting) return;

    const streamer = state.connectedStreamer ?? state.lastConnectedStreamer;
    const keepHot =
      reason === 'pc' && (state.status === Status.Playing || state.status === Status.Connected);

    store.getState().patch({
      connectedStreamer: null,
      lastConnectedStreamer: streamer,
      // Drop the cached address. A fresh Presence event for this stable device ID
      // must supply the current DHCP address before reconnecting.
      discoveredStreamers: streamer
        ? state.discoveredStreamers.filter((candidate) => candidate.deviceId !== streamer.deviceId)
        : state.discoveredStreamers,
      status: keepHot ? Status.Reconnecting : Status.Listening,
      connectionHealth: 'lost',
      reconnectAttempts: 0,
      // Link loss is not an intentional user suspension. Keep auto-discovery
      // eligible so a PC that reappears at a new DHCP address can reconnect.
      isSuspended: false,
    });
    store.getState().resetMetrics();

    if (keepHot) {
      // Never call kill_playback here: that syncs PAUSED/dormant and drops the
      // wake lock, so a PC reboot auto-pauses the phone and the returning PC
      // is not heard until the user wakes the screen. `enter_pc_reconnect`
      // tears down only the dead stream and keeps the native session hot.
      await tauriBridge.enterPcReconnect().catch(console.warn);
    } else {
      // Wi-Fi loss / explicit pause: remember the PC but allow the native
      // session to go dormant (PAUSED) until the home Wi-Fi returns.
      await tauriBridge.killPlayback().catch(console.warn);
    }

    if (!streamer) return;

    const ip = streamer.addr.split(':')[0];
    await tauriBridge
      .startLinkRecovery({ ip, deviceId: state.deviceInfo.deviceId })
      .catch((e) => console.warn('Failed to start link recovery:', e));
  }

  async linkRecovered(deviceRegistered: boolean | null) {
    if (this.userStopped) return;
    const state = store.getState();
    if (
      state.status === Status.Connected ||
      state.status === Status.Connecting ||
      state.status === Status.Playing ||
      state.status === Status.Paused
    ) {
      return;
    }

    const lastStreamer = state.lastConnectedStreamer;
    if (!lastStreamer || !state.settings.autoReconnect || state.isSuspended) return;

    // Never reconnect with the persisted IP: DHCP may have changed it while
    // the link was down. linkLost removes the old entry, so this match can only
    // be a fresh Presence/mDNS discovery carrying the current address.
    const discoveredStreamer = state.discoveredStreamers.find(
      (candidate) => candidate.deviceId === lastStreamer.deviceId && !candidate.isOffline,
    );
    if (!discoveredStreamer) {
      // Keep listening. The next discovery event will trigger the normal
      // auto-reconnect path using the newly advertised address. Preserve the
      // hot-reconnect status so the UI never falls back to a paused/dormant card.
      store.getState().patch({
        status: state.status === Status.Reconnecting ? Status.Reconnecting : Status.Listening,
        isSuspended: false,
      });
      console.info('Link recovered; waiting for fresh PC discovery before reconnecting');
      return;
    }

    console.info(`Link recovered (PC still had us registered: ${deviceRegistered})`);
    this.autoReconnectNextAttemptAt = 0;
    if (state.status === Status.Reconnecting) {
      // scheduleAutoReconnect() only drives Listening/Idle; step through
      // Listening for this JS-side fallback. Rust's own auto-resume remains
      // the primary path, and connect_to_streamer is idempotent if both race.
      store.getState().patch({ status: Status.Listening });
    }
    this.scheduleAutoReconnect(0);
  }

  linkRecoveryGaveUp() {
    store.getState().patch({ connectionHealth: 'lost' });
  }

  async changeAudioSource(source: AudioSource): Promise<Result<true, GemaCastError>> {
    const state = store.getState();
    const streamer = state.connectedStreamer;
    if (!streamer) return err(GemaCastError.from('No streamer connected'));

    try {
      const ip = streamer.addr.split(':')[0];
      await tauriBridge.changeAudioSource({
        ip,
        deviceId: state.deviceInfo.deviceId,
        source,
      });
      store.getState().setCurrentAudioSource(source);
      return ok(true);
    } catch (e) {
      console.error('Failed to change source:', e);
      return err(GemaCastError.from(e));
    }
  }

  killPlayback() {
    tauriBridge.killPlayback().catch(console.warn);
  }

  private async fetchAudioSources(streamer: DiscoveredStreamer) {
    try {
      const ip = streamer.addr.split(':')[0];
      const result = await tauriBridge.getAudioSources({ ip });
      store.getState().patch({
        audioSources: result[0],
        streamerCapabilities: result[1],
      });
    } catch (e) {
      console.warn('Failed to fetch audio sources:', e);
      store.getState().patch({
        audioSources: [{ type: 'desktop' }],
        streamerCapabilities: { supportsProcessCapture: false, supportsVolumeSync: false },
      });
    }
  }

  async refreshProcessList(streamer: DiscoveredStreamer) {
    try {
      const ip = streamer.addr.split(':')[0];
      const processes = await tauriBridge.getProcessList({ ip });
      store.getState().setProcessList(processes);
    } catch (e) {
      console.warn('Failed to fetch process list:', e);
      store.getState().setProcessList([]);
    }
  }
}

export const connectionController = new ConnectionController();
