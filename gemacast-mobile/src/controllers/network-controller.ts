import { tauriBridge } from '../core/tauri-bridge';
import { loadLastStreamer } from '../core/persistence';
import { Status } from '../core/types';
import { useAppStore } from '../stores/app-store';
import { connectionController } from './connection-controller';
import { discoveryController } from './discovery-controller';

const NETWORK_POLL_MS = 3000;

function hasActiveSession(status: Status): boolean {
  return [Status.Connected, Status.Playing, Status.Paused, Status.Reconnecting].includes(status);
}

type NetworkInformation = EventTarget;

export class NetworkController {
  private networkId = '';
  private hasNetworkSnapshot = false;
  private pollTimer: ReturnType<typeof setInterval> | null = null;
  private networkInformation: NetworkInformation | null = null;

  start(): () => void {
    void this.refresh();
    if (document.visibilityState === 'visible') this.startPolling();

    window.addEventListener('online', this.handleOnline);
    window.addEventListener('offline', this.handleOffline);
    document.addEventListener('visibilitychange', this.handleVisibilityChange);

    const navigatorWithConnection = navigator as Navigator & {
      connection?: NetworkInformation;
      mozConnection?: NetworkInformation;
      webkitConnection?: NetworkInformation;
    };
    this.networkInformation =
      navigatorWithConnection.connection ??
      navigatorWithConnection.mozConnection ??
      navigatorWithConnection.webkitConnection ??
      null;
    this.networkInformation?.addEventListener('change', this.refresh);

    return () => this.stop();
  }

  stop(): void {
    this.stopPolling();
    window.removeEventListener('online', this.handleOnline);
    window.removeEventListener('offline', this.handleOffline);
    document.removeEventListener('visibilitychange', this.handleVisibilityChange);
    this.networkInformation?.removeEventListener('change', this.refresh);
    this.networkInformation = null;
  }

  readonly refresh = async (): Promise<void> => {
    try {
      const network = await tauriBridge.getNetworkState();
      const state = useAppStore.getState();

      if (!this.hasNetworkSnapshot) {
        // The first read establishes a baseline; it is not a network transition.
        // Discovery binds to 0.0.0.0 and refreshes interfaces itself, so an
        // initial IP sync must not stop/restart the listener we are starting.
        this.hasNetworkSnapshot = true;
        this.networkId = network.networkId;
        if (state.deviceInfo.ip !== network.localIp) {
          useAppStore.getState().setDeviceInfo({ ip: network.localIp });
        }
      } else if (state.deviceInfo.ip !== network.localIp || this.networkId !== network.networkId) {
        this.networkId = network.networkId;
        await this.handleNetworkChange(network.localIp);
      }

      useAppStore.getState().setWifiAvailable(network.wifiAvailable);
      const current = useAppStore.getState();
      if (network.wifiAvailable && !current.lastConnectedStreamer && !current.isSuspended) {
        const savedStreamer = loadLastStreamer();
        if (savedStreamer) {
          current.patch({ lastConnectedStreamer: savedStreamer, isSuspended: false });
        }
      }
      if (!network.wifiAvailable && hasActiveSession(current.status)) {
        // Treat Wi-Fi loss as link loss rather than a user disconnect: this keeps
        // the remembered PC and the play intent so returning home auto-resumes.
        await connectionController.linkLost();
      }
    } catch {
      // A later poll retries transient platform failures.
    }
  };

  private async handleNetworkChange(localIp: string): Promise<void> {
    const state = useAppStore.getState();
    const active = hasActiveSession(state.status);
    if (!active) connectionController.killPlayback();
    useAppStore.getState().dismissError();
    if (active) {
      // A live Rust session survives an interface/IP change on its own: the PC's
      // next Presence triggers a background rebind (or the receive timeout
      // triggers link loss + auto-resume). Keep the session/status intact so a
      // returning Wi-Fi does not tear down a session auto-resume just rebuilt.
      useAppStore.getState().patch({
        deviceInfo: { ...state.deviceInfo, ip: localIp },
        discoveredStreamers: [],
      });
    } else {
      useAppStore.getState().patch({
        deviceInfo: { ...state.deviceInfo, ip: localIp },
        discoveredStreamers: [],
        connectedStreamer: null,
        lastConnectedStreamer: state.lastConnectedStreamer ?? state.connectedStreamer,
        status: Status.Listening,
        isSuspended: false,
      });
    }
    await discoveryController.stop();
    void discoveryController.start();
  }

  private readonly handleOnline = (): void => {
    const state = useAppStore.getState();
    state.dismissError();
    state.setNetworkAvailable(true);
    this.networkId = '';
    void this.refresh();
  };

  private readonly handleOffline = (): void => {
    const state = useAppStore.getState();
    this.networkId = '';
    state.patch({
      isNetworkAvailable: false,
      connectionHealth: 'lost',
      discoveredStreamers: [],
      isSuspended: true,
    });
    if (
      state.connectedStreamer ||
      state.status === Status.Playing ||
      state.status === Status.Paused
    ) {
      state.patch({ status: Status.Listening, connectedStreamer: null });
      state.resetMetrics();
      connectionController.killPlayback();
    }
  };

  private readonly handleVisibilityChange = (): void => {
    if (document.visibilityState === 'visible') {
      void this.refresh();
      this.startPolling();
    } else {
      this.stopPolling();
    }
  };

  private startPolling(): void {
    this.pollTimer ??= setInterval(() => void this.refresh(), NETWORK_POLL_MS);
  }

  private stopPolling(): void {
    if (this.pollTimer === null) return;
    clearInterval(this.pollTimer);
    this.pollTimer = null;
  }
}

export const networkController = new NetworkController();
