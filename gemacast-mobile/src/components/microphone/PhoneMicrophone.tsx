import { useEffect, useMemo, useState } from 'react';
import { Mic, MicOff } from 'lucide-react';
import { Status } from '../../core/types';
import { tauriBridge, type MicrophoneCaptureState } from '../../core/tauri-bridge';
import { useAppStore } from '../../stores/app-store';

const INITIAL_STATE: MicrophoneCaptureState = {
  permission: 'UNKNOWN',
  active: false,
  yielded: false,
  yieldReason: null,
  autoResume: true,
  peakDb: -96,
  rmsDb: -96,
  error: null,
  noiseSuppression: true,
  agc: true,
  aec: false,
  inputDeviceName: '蓝牙眼镜麦克风',
  inputBluetooth: true,
  preferBluetoothMic: true,
  autoEnabled: true,
  autoArmed: false,
  autoDemand: false,
  autoStarted: false,
  autoSuppressed: false,
};

/** 1.4.8: zero-knob profile; native side learns gain/EQ per microphone route. */
const AUTO_MIC_CONFIG = {
  gainDb: 0,
  limiter: true,
  noiseSuppression: true,
  agc: true,
  aec: false,
  inputSource: 'MIC',
  autoYield: true,
  autoResume: true,
  preferBluetoothMic: true,
} as const;

const LEGACY_MIC_SETTINGS_KEY = 'audiogo.mic.settings.v2';

function dbPercent(value: number): number {
  return Math.max(0, Math.min(100, ((value + 60) / 60) * 100));
}

function hostFromAddr(addr?: string | null): string | null {
  if (!addr) return null;
  try {
    const url = new URL(addr.includes('://') ? addr : `tcp://${addr}`);
    return url.hostname || null;
  } catch {
    const host = addr.split(':')[0]?.trim();
    return host || null;
  }
}

export function PhoneMicrophone() {
  const status = useAppStore((state) => state.status);
  const streamerAddr = useAppStore((state) => state.connectedStreamer?.addr);
  const lastAddr = useAppStore((state) => state.lastConnectedStreamer?.addr);
  const discoveredAddr = useAppStore((state) => state.discoveredStreamers[0]?.addr);
  const connectedPcId = useAppStore((state) => state.connectedStreamer?.deviceId);
  const lastPcId = useAppStore((state) => state.lastConnectedStreamer?.deviceId);
  const discoveredPcId = useAppStore((state) => state.discoveredStreamers[0]?.deviceId);
  const microphoneAutoStart = useAppStore((state) => state.settings.microphoneAutoStart);
  const [mic, setMic] = useState(INITIAL_STATE);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [autoResult, setAutoResult] = useState<string | null>(null);

  const host = useMemo(
    () => hostFromAddr(streamerAddr) ?? hostFromAddr(lastAddr) ?? hostFromAddr(discoveredAddr),
    [streamerAddr, lastAddr, discoveredAddr],
  );
  const pcId = connectedPcId ?? lastPcId ?? discoveredPcId ?? '';

  // Remove the old per-knob settings blob once; 1.4.8 ignores it entirely.
  useEffect(() => {
    try {
      window.localStorage.removeItem(LEGACY_MIC_SETTINGS_KEY);
    } catch {
      // localStorage 不可用时忽略。
    }
  }, []);

  // 挂载时先拉一次原生状态，即使在通知栏启动的麦克风会话也能在 WebView 重载后接上。
  useEffect(() => {
    let mounted = true;
    tauriBridge
      .getMicrophoneCaptureState()
      .then((next) => {
        if (mounted) setMic(next);
      })
      .catch(() => {
        // 非 Android 预览构建没有原生桥接。
      });
    return () => {
      mounted = false;
    };
  }, []);

  // 设置里的「自动开启」控制是否后台待命；关闭时也下发 DISARM，停止已有待命。
  useEffect(() => {
    if (mic.permission === 'UNKNOWN') return;
    let cancelled = false;
    const timer = window.setTimeout(() => {
      tauriBridge
        .configureAutoMicrophone({
          enabled: microphoneAutoStart,
          pcId,
          host: host ?? '',
          port: 17878,
          ...AUTO_MIC_CONFIG,
        })
        .then((result) => {
          if (!cancelled) setAutoResult(result);
        })
        .catch(() => {
          if (!cancelled) setAutoResult(null);
        });
    }, 150);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [pcId, host, mic.permission, microphoneAutoStart]);

  // 始终轮询原生状态：自动待命可能在挂载之后才完成，也可能在后台被电脑
  // 自动唤起；只依赖 autoArmed 轮询会让界面永远停在“正在准备自动模式…”。
  useEffect(() => {
    let mounted = true;
    const refresh = async () => {
      try {
        const next = await tauriBridge.getMicrophoneCaptureState();
        if (!mounted) return;
        setMic(next);
        if (next.active) setMessage(null);
      } catch {
        // 非 Android 预览构建没有原生桥接，保留上一次状态。
      }
    };
    void refresh();
    const interval = window.setInterval(() => void refresh(), 200);
    return () => {
      mounted = false;
      window.clearInterval(interval);
    };
  }, []);

  if (!host && !mic.active) return null;

  const toggle = async () => {
    setBusy(true);
    setMessage(null);
    try {
      if (mic.active) {
        await tauriBridge.stopMicrophoneCapture();
        setMic((current) => ({
          ...current,
          active: false,
          yielded: false,
          yieldReason: null,
          peakDb: -96,
          rmsDb: -96,
          error: null,
        }));
        return;
      }
      if (!host) throw new Error('先连接一次电脑，AudioGo 才能记住电脑地址');

      let permission = mic.permission;
      if (permission !== 'GRANTED') {
        permission = await tauriBridge.requestMicrophonePermission();
        if (permission === 'PENDING') {
          for (let attempt = 0; attempt < 300; attempt += 1) {
            await new Promise((resolve) => window.setTimeout(resolve, 100));
            const state = await tauriBridge.getMicrophoneCaptureState();
            permission = state.permission;
            setMic(state);
            if (permission !== 'PENDING') break;
          }
        }
      }
      if (permission !== 'GRANTED') {
        throw new Error(
          permission === 'PENDING'
            ? '麦克风权限请求尚未完成'
            : '麦克风权限被拒绝，请到 Android 应用设置中允许麦克风权限',
        );
      }

      await tauriBridge.startMicrophoneCapture({
        host,
        port: 17878,
        ...AUTO_MIC_CONFIG,
      });
      setMic((current) => ({
        ...current,
        active: true,
        yielded: false,
        yieldReason: null,
        error: null,
        peakDb: -96,
        rmsDb: -96,
      }));
      setMessage('正在连接电脑虚拟麦克风…');
    } catch (error) {
      setMessage(error instanceof Error ? error.message : String(error));
    } finally {
      setBusy(false);
    }
  };

  const active = mic.active;
  const peak = dbPercent(mic.peakDb);
  const rms = dbPercent(mic.rmsDb);
  const subtitle = active
    ? mic.yielded
      ? `已暂停：${mic.yieldReason ?? '手机上的应用正在使用麦克风'}`
      : mic.error
        ? mic.error === '正在重连电脑…'
          ? '正在等待电脑虚拟麦克风…'
          : mic.error
        : `${mic.autoStarted ? '电脑正在用麦克风，已自动连接：' : ''}正在用${mic.inputDeviceName}收音`
    : !microphoneAutoStart
      ? '自动开启已关闭：点“立即开启”可按需使用，需后台自动待命可到设置里打开'
      : mic.autoArmed
        ? '自动待命：电脑一用麦克风就自动连接，停用后自动恢复声音'
        : autoResult === 'NO_PERMISSION'
          ? '先点一次“立即开启”，授予麦克风权限后就会自动待命'
          : autoResult === 'NO_HOST'
            ? '先连接一次电脑，之后会自动待命'
            : '正在准备自动模式…';
  const statusLine = mic.error ?? message;

  return (
    <section
      aria-label="手机麦克风"
      className="surface-card flex flex-col gap-3 rounded-lg px-4 py-3"
    >
      <div className="flex items-center justify-between gap-3">
        <div className="min-w-0">
          <div className="text-sm font-semibold">手机麦克风 → 电脑</div>
          <div className="text-xs text-muted-foreground">{subtitle}</div>
        </div>
        <button
          type="button"
          onClick={() => void toggle()}
          disabled={busy || (!active && (!host || status === Status.Reconnecting))}
          className="inline-flex shrink-0 items-center gap-2 rounded-md bg-primary px-3 py-2 text-sm font-medium text-primary-foreground disabled:opacity-50"
        >
          {active ? <MicOff size={16} /> : <Mic size={16} />}
          {busy ? '请稍候…' : active ? '停止麦克风' : '立即开启'}
        </button>
      </div>

      <div className="rounded-md border border-border/60 bg-muted/30 px-3 py-2 text-[11px] leading-relaxed text-muted-foreground">
        全自动，不需要调参数：设置里的「手机麦克风自动开启」打开时，电脑上的微信、输入法语音输入或会议软件一用麦克风，AudioGo 会自动切到眼镜麦克风；想省电或不想后台待命，可以在设置里关掉自动开启，首页仍可用“立即开启”手动开麦。
        眼镜里听到一声轻巧的上行水滴提示音，就表示麦克风已就绪，可以说话；结束时响一声短促的下行水滴声，手机声音自动恢复。
        收音期间手机声音会暂时静音，摘掉眼镜会自动改用手机麦克风，增益和清晰度会按你的说话声自动学习。
      </div>

      {mic.autoArmed && !active && microphoneAutoStart && (
        <div className="text-[11px] text-muted-foreground">
          后台待命中，没有在录音；通知栏会保留一条“自动待命”通知。
        </div>
      )}

      {active && mic.yielded && (
        <div className="rounded-md border border-status-warn/40 bg-status-warn/10 px-3 py-2 text-xs">
          <p className="font-medium">已让给手机上的应用</p>
          <p className="mt-1 text-muted-foreground">
            AudioGo 已暂时释放麦克风；本地应用用完后会自动恢复。
          </p>
          {mic.yieldReason && <p className="mt-1 text-muted-foreground">{mic.yieldReason}</p>}
        </div>
      )}

      {active && !mic.yielded && (
        <div className="flex flex-col gap-2" aria-label="麦克风输入电平">
          <p className="text-xs text-muted-foreground">当前输入设备：{mic.inputDeviceName}</p>
          <div className="flex items-center gap-2 text-xs">
            <span className="w-14 text-muted-foreground">平均电平</span>
            <div className="h-1.5 flex-1 overflow-hidden rounded-full bg-muted">
              <div className="h-full rounded-full bg-status-ok" style={{ width: `${rms}%` }} />
            </div>
            <span className="w-12 text-right tabular-nums">{mic.rmsDb.toFixed(0)} dB</span>
          </div>
          <div className="flex items-center gap-2 text-xs">
            <span className="w-14 text-muted-foreground">峰值</span>
            <div className="h-1.5 flex-1 overflow-hidden rounded-full bg-muted">
              <div
                className="h-full rounded-full bg-status-warn"
                style={{ width: `${peak}%` }}
              />
            </div>
            <span className="w-12 text-right tabular-nums">{mic.peakDb.toFixed(0)} dB</span>
          </div>
          <p className="text-[11px] text-muted-foreground">
            手机声音已为收音让路并暂时静音；停止麦克风后会自动恢复播放。
          </p>
        </div>
      )}

      {statusLine && (
        <p role="status" className="text-xs text-status-warn">
          {statusLine}
        </p>
      )}
    </section>
  );
}