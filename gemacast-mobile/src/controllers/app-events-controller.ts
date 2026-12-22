import { listen, type Event as TauriEvent, type UnlistenFn } from '@tauri-apps/api/event';
import { useAppStore } from '../stores/app-store';
import { connectionController } from './connection-controller';
import { playbackController } from './playback-controller';
import { GemaCastError } from '../core/error';
import { framesToPreset } from '../core/auto-preset';
import type { DiscoveredStreamer } from '../core/types';
import { Status } from '../core/types';

export type AppEventListen = <T>(
  eventName: string,
  handler: (event: TauriEvent<T>) => void,
) => Promise<UnlistenFn>;

export class AppEventsController {
  constructor(private readonly listenEvent: AppEventListen = listen) {}

  async start(): Promise<() => void> {
    const unlisteners: Promise<UnlistenFn>[] = [];

    unlisteners.push(
      this.listenEvent<{
        latency: number;
        isActive: boolean;
        jitter: number;
        targetMs?: number;
        lossPct?: number;
        droppedFrames?: number;
        replayedFrames?: number;
      }>('audio-telemetry', (event) => {
        const state = useAppStore.getState();
        state.updateMetrics({
          bufferMs: Math.round(event.payload.latency),
          jitterMs: Math.round(event.payload.jitter),
          lossPct:
            typeof event.payload.lossPct === 'number' && Number.isFinite(event.payload.lossPct)
              ? Math.round(event.payload.lossPct * 10) / 10
              : null,
          // Optional on purpose: an APK built before the counters existed still
          // emits telemetry without them, and must not blank the display.
          droppedFrames: event.payload.droppedFrames ?? 0,
          replayedFrames: event.payload.replayedFrames ?? 0,
        });
        // Auto's live target comes from the Rust 1-frame controller. Keep the
        // badge on the *effective* depth instead of the old coarse tier guess.
        const targetMs = event.payload.targetMs;
        if (
          state.settings.bufferPreset === 'auto' &&
          state.autoResolution &&
          typeof targetMs === 'number' &&
          Number.isFinite(targetMs) &&
          targetMs > 0
        ) {
          const frames = Math.max(2, Math.round(targetMs / 10));
          const presetLabel = `${frames * 10}ms/${frames}帧`;
          if (state.autoResolution.presetLabel !== presetLabel) {
            useAppStore.getState().patch({
              autoResolution: {
                ...useAppStore.getState().autoResolution!,
                presetId: framesToPreset(frames),
                presetLabel,
              },
            });
          }
        }
        playbackController.reportActivity(event.payload.isActive);
      }),
    );

    unlisteners.push(
      this.listenEvent<number | null>('output-buffer-ms', (event) => {
        useAppStore.getState().updateMetrics({
          outputBufferMs:
            typeof event.payload === 'number' && Number.isFinite(event.payload)
              ? Math.round(event.payload * 10) / 10
              : null,
        });
      }),
    );

    unlisteners.push(
      this.listenEvent<number>('network-rtt', (event) => {
        useAppStore.getState().updateMetrics({ networkRttMs: Math.round(event.payload) });
      }),
    );

    unlisteners.push(
      this.listenEvent<number | { level: number; muted?: boolean }>(
        'pc-volume-changed',
        (event) => {
          const payload = event.payload;
          if (typeof payload === 'number') {
            useAppStore.getState().setPcOutputState(payload, false);
            return;
          }

          useAppStore.getState().setPcOutputState(payload.level, payload.muted ?? false);
        },
      ),
    );

    unlisteners.push(
      this.listenEvent<string>('playback-error', (event) => {
        useAppStore.getState().displayError(GemaCastError.playbackError(event.payload));
      }),
    );

    unlisteners.push(
      this.listenEvent<string>('discovery-error', (event) => {
        useAppStore.getState().displayError(GemaCastError.discoveryError(event.payload));
      }),
    );

    const requiredDiscoveryIndex = unlisteners.length;
    const streamerDiscoveredRegistration = this.listenEvent<DiscoveredStreamer>(
      'streamer-discovered',
      (event) => {
        useAppStore.getState().updateDiscoveredStreamer(event.payload);
        if (!event.payload.isOffline) connectionController.scheduleAutoReconnect();
      },
    );
    unlisteners.push(streamerDiscoveredRegistration);

    unlisteners.push(
      this.listenEvent<string>('streamer-timeout', (event) => {
        connectionController.streamerTimedOut(event.payload);
      }),
    );

    unlisteners.push(
      this.listenEvent('force-disconnect', () => {
        const isSuspended = useAppStore.getState().isSuspended;
        connectionController.forceDisconnect(!isSuspended);
      }),
    );

    unlisteners.push(
      this.listenEvent<{ ip: string; streamerDeviceId: string }>('auto-resumed', (event) => {
        connectionController.adoptAutoResumed(event.payload.ip, event.payload.streamerDeviceId);
      }),
    );

    unlisteners.push(
      this.listenEvent('link-lost', () => {
        void connectionController.linkLost();
      }),
    );

    unlisteners.push(
      this.listenEvent<{ deviceRegistered: boolean | null }>('link-recovered', (event) => {
        void connectionController.linkRecovered(event.payload.deviceRegistered);
      }),
    );

    unlisteners.push(
      this.listenEvent('link-recovery-gave-up', () => {
        connectionController.linkRecoveryGaveUp();
      }),
    );

    unlisteners.push(
      this.listenEvent('ws-disconnect', () => {
        const isSuspended = useAppStore.getState().isSuspended;
        connectionController.forceDisconnect(!isSuspended);
      }),
    );

    unlisteners.push(
      this.listenEvent<string>('ws-error', (event) => {
        console.warn('WebSocket control error:', event.payload);
      }),
    );

    unlisteners.push(
      this.listenEvent<string>('service-command', async (event) => {
        const cmd = event.payload;
        if (cmd === 'DISCONNECT') {
          // Keep the remembered PC in memory (suspended, not forgotten):
          // NetworkController.refresh rehydrates a missing lastConnectedStreamer
          // from persistence and clears isSuspended, which would otherwise let
          // the next Presence event silently reconnect right after a user stop.
          await connectionController.disconnect(false);
          connectionController.markUserDisconnected();
        } else if (cmd === 'STOP_STREAM') {
          await playbackController.stop();
        } else if (cmd === 'RESUME') {
          await playbackController.start();
        } else if (cmd === 'TILE_START') {
          await connectionController.reconnectFromTile();
        }
      }),
    );

    // Emitted by the Rust fallback when it had to run a media-key command
    // itself because no WebView existed. The store is the only thing that needs
    // updating here — calling the backend again would resume/stop a second time.
    unlisteners.push(
      this.listenEvent<{ playing: boolean }>('backend-playback-state', (event) => {
        useAppStore
          .getState()
          .setStatus(event.payload.playing ? Status.Playing : Status.Paused);
      }),
    );

    const registrations = await Promise.allSettled(unlisteners);
    const registeredListeners: UnlistenFn[] = [];
    for (const registration of registrations) {
      if (registration.status === 'fulfilled') {
        registeredListeners.push(registration.value);
      } else {
        console.warn('Failed to register an app event listener:', registration.reason);
      }
    }

    const requiredResult = registrations[requiredDiscoveryIndex];
    if (requiredResult?.status === 'rejected') {
      registeredListeners.forEach((unlisten) => unlisten());
      throw new Error(
        `Failed to register required streamer-discovered listener: ${String(requiredResult.reason)}`,
      );
    }

    return () => {
      registeredListeners.forEach((unlisten) => unlisten());
    };
  }
}

export const appEventsController = new AppEventsController();
