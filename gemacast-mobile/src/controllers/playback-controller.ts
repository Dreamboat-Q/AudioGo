import { GemaCastError } from '../core/error';
import { err, ok, Status, type Result } from '../core/types';
import { tauriBridge } from '../core/tauri-bridge';
import { useAppStore } from '../stores/app-store';

export class PlaybackController {
  private startInFlight: Promise<Result<true, GemaCastError>> | null = null;

  /**
   * Coalesce concurrent start requests. A notification-card tap can trigger
   * reconnectFromTile() through both the IPC replay and Android's own
   * visibility resume; both must observe one native resume instead of racing.
   */
  async start(): Promise<Result<true, GemaCastError>> {
    if (this.startInFlight) return this.startInFlight;
    const pending = this.startOnce();
    this.startInFlight = pending;
    try {
      return await pending;
    } finally {
      if (this.startInFlight === pending) this.startInFlight = null;
    }
  }

  private async startOnce(): Promise<Result<true, GemaCastError>> {
    const currentStatus = useAppStore.getState().status;
    if (currentStatus === Status.Playing || currentStatus === Status.Connected) return ok(true);

    useAppStore.getState().setLoading(true);
    try {
      const state = useAppStore.getState();
      const resolvedIp = await tauriBridge.startAudioPlayback({
        ip: state.connectedStreamer?.addr.split(':')[0] ?? null,
        deviceId: state.deviceInfo.deviceId,
        deviceName: state.deviceInfo.deviceName,
      });
      const current = useAppStore.getState();
      if (current.connectedStreamer) {
        current.patch({ status: Status.Connected, isLoading: false });
      } else if (current.lastConnectedStreamer && typeof resolvedIp === 'string' && resolvedIp) {
        // The backend rebuilt the session from its remembered route after link
        // loss (PC reboot / DHCP change) while the WebView was frozen. Re-attach
        // the store to the resolved address so the UI and later IPC match it.
        const streamer = {
          ...current.lastConnectedStreamer,
          addr: current.lastConnectedStreamer.addr.replace(/^[^:]+/, resolvedIp),
        };
        const discovered = current.discoveredStreamers.some(
          (candidate) => candidate.deviceId === streamer.deviceId,
        )
          ? current.discoveredStreamers
          : [...current.discoveredStreamers, streamer];
        current.patch({
          connectedStreamer: streamer,
          discoveredStreamers: discovered,
          status: Status.Connected,
          connectionHealth: 'ok',
          isLoading: false,
        });
      } else {
        current.patch({ isLoading: false });
      }
      return ok(true);
    } catch (cause) {
      const error = GemaCastError.failedToStartPlayback(cause);
      // The Android service may have optimistically flipped its MediaSession
      // and notification to PLAYING before this invocation (glasses double-tap
      // / notification play). Mirror the failure back so the panel returns to
      // PAUSED and the next toggle sends RESUME instead of another STOP.
      try {
        await tauriBridge.syncNativePlaybackPaused();
      } catch (syncCause) {
        console.warn('Failed to sync native paused state:', syncCause);
      }
      useAppStore.getState().patch({ error, isLoading: false });
      return err(error);
    }
  }

  async stop(): Promise<Result<true, GemaCastError>> {
    if (useAppStore.getState().status === Status.Paused) return ok(true);

    useAppStore.getState().setLoading(true);
    try {
      const state = useAppStore.getState();
      await tauriBridge.stopAudioPlayback({
        ip: state.connectedStreamer?.addr.split(':')[0] ?? null,
        deviceId: state.deviceInfo.deviceId,
      });
      state.patch({ status: Status.Paused, isLoading: false });
      return ok(true);
    } catch (cause) {
      const error = GemaCastError.failedToStopPlayback(cause);
      useAppStore.getState().patch({ error, isLoading: false });
      return err(error);
    }
  }

  reportActivity(isActive: boolean): void {
    const state = useAppStore.getState();
    if (state.status === Status.Paused) return;
    if (state.status === Status.Playing || state.status === Status.Connected) {
      state.setStatus(isActive ? Status.Playing : Status.Connected);
    }
  }
}

export const playbackController = new PlaybackController();
