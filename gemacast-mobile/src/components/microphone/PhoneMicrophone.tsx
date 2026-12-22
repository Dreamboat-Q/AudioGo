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
  noiseSuppression: false,
  agc: false,
  aec: false,
  inputDeviceName: '手机内置麦克风',
  inputBluetooth: false,
  preferBluetoothMic: true,
};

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
  const [mic, setMic] = useState(INITIAL_STATE);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [gainDb, setGainDb] = useState(0);
  const [limiter, setLimiter] = useState(true);
  const [noiseSuppression, setNoiseSuppression] = useState(true);
  const [agc, setAgc] = useState(false);
  const [aec, setAec] = useState(false);
  const [inputSource, setInputSource] = useState('MIC');
  const [autoYield, setAutoYield] = useState(true);
  const [autoResume, setAutoResume] = useState(true);
  const [preferBluetoothMic, setPreferBluetoothMic] = useState(true);

  const host = useMemo(
    () => hostFromAddr(streamerAddr) ?? hostFromAddr(lastAddr) ?? hostFromAddr(discoveredAddr),
    [streamerAddr, lastAddr, discoveredAddr],
  );

  // 挂载时先拉一次原生状态，即使在通知栏启动的麦克风会话也能在 WebView 重载后接上。
  useEffect(() => {
    let mounted = true;
    tauriBridge
      .getMicrophoneCaptureState()
      .then((next) => {
        if (mounted) {
          setMic(next);
          setPreferBluetoothMic(next.preferBluetoothMic);
        }
      })
      .catch(() => {
        // 非 Android 预览构建没有原生桥接。
      });
    return () => {
      mounted = false;
    };
  }, []);

  // 仅在麦克风开启（或启停请求进行中）时轮询。
  useEffect(() => {
    if (!mic.active && !busy) return;
    let mounted = true;
    const refresh = async () => {
      try {
        const next = await tauriBridge.getMicrophoneCaptureState();
        if (!mounted) return;
        setMic(next);
        if (next.active) setMessage(null);
      } catch {
        // 原生桥接暂时不可用时保留上一次状态。
      }
    };
    void refresh();
    const interval = window.setInterval(() => void refresh(), 400);
    return () => {
      mounted = false;
      window.clearInterval(interval);
    };
  }, [mic.active, busy]);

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
        gainDb,
        limiter,
        noiseSuppression,
        agc,
        aec,
        inputSource,
        autoYield,
        autoResume,
        preferBluetoothMic,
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

  const resumeNow = async () => {
    if (!host) return;
    setBusy(true);
    setMessage(null);
    try {
      await tauriBridge.startMicrophoneCapture({
        host,
        port: 17878,
        gainDb,
        limiter,
        noiseSuppression,
        agc,
        aec,
        inputSource,
        autoYield,
        autoResume,
        preferBluetoothMic,
      });
      setMic((current) => ({ ...current, yielded: false, yieldReason: null, error: null }));
      setMessage('正在重新尝试使用麦克风…');
    } catch (error) {
      setMessage(error instanceof Error ? error.message : String(error));
    } finally {
      setBusy(false);
    }
  };

  const active = mic.active;
  const peak = dbPercent(mic.peakDb);
  const rms = dbPercent(mic.rmsDb);
  const nearClipping = active && !mic.yielded && mic.peakDb >= -1;
  const activeEffects = [
    mic.noiseSuppression ? '降噪' : null,
    mic.agc ? '自动增益' : null,
    mic.aec ? '回声消除' : null,
  ]
    .filter(Boolean)
    .join(' · ');
  const subtitle = !active
    ? '把这部手机当作电脑麦克风（48 kHz 局域网）'
    : mic.yielded
      ? `已暂停：${mic.yieldReason ?? '手机上的应用正在使用麦克风'}`
      : mic.error
        ? mic.error === '正在重连电脑…'
          ? '正在等待电脑虚拟麦克风…'
          : mic.error
        : `正在把${mic.inputDeviceName}的声音发送到电脑`;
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
        <div className="flex shrink-0 items-center gap-2">
          {active && mic.yielded && (
            <button
              type="button"
              onClick={() => void resumeNow()}
              disabled={busy || !host}
              className="rounded-md border border-border px-3 py-2 text-sm font-medium disabled:opacity-50"
            >
              立即恢复
            </button>
          )}
          <button
            type="button"
            onClick={() => void toggle()}
            disabled={busy || (!active && (!host || status === Status.Reconnecting))}
            className="inline-flex shrink-0 items-center gap-2 rounded-md bg-primary px-3 py-2 text-sm font-medium text-primary-foreground disabled:opacity-50"
          >
            {active ? <MicOff size={16} /> : <Mic size={16} />}
            {busy ? '请稍候…' : active ? '停止麦克风' : '开启麦克风'}
          </button>
        </div>
      </div>

      {active && mic.yielded && (
        <div className="rounded-md border border-status-warn/40 bg-status-warn/10 px-3 py-2 text-xs">
          <p className="font-medium">已让给手机上的应用</p>
          <p className="mt-1 text-muted-foreground">
            AudioGo 已释放麦克风，让本机应用获得干净的声音。
            {mic.autoResume
              ? '本地应用用完后会自动恢复。'
              : '自动恢复已关闭——用完后点“立即恢复”。'}
          </p>
          {mic.yieldReason && <p className="mt-1 text-muted-foreground">{mic.yieldReason}</p>}
        </div>
      )}

      {active && !mic.yielded && (
        <div className="flex flex-col gap-2" aria-label="麦克风输入电平">
          <p className="text-xs text-muted-foreground">
            当前输入设备：{mic.inputDeviceName}
          </p>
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
                className={`h-full rounded-full ${nearClipping ? 'bg-status-lost' : 'bg-status-warn'}`}
                style={{ width: `${peak}%` }}
              />
            </div>
            <span className="w-12 text-right tabular-nums">{mic.peakDb.toFixed(0)} dB</span>
          </div>
          {nearClipping && (
            <p role="status" className="text-[11px] font-medium text-status-lost">
              接近爆音——请降低输入增益或切换输入源
            </p>
          )}
        </div>
      )}

      <details className="rounded-md border border-border/60 px-3 py-2">
        <summary className="cursor-pointer text-xs font-medium text-muted-foreground">
          麦克风处理
        </summary>
        <div className="mt-3 flex flex-col gap-3">
          <label className="flex items-center justify-between gap-3 text-xs">
            <span>输入增益</span>
            <span className="tabular-nums">
              {gainDb > 0 ? '+' : ''}
              {gainDb} dB
            </span>
          </label>
          <input
            aria-label="麦克风输入增益"
            type="range"
            min={-12}
            max={20}
            step={1}
            value={gainDb}
            disabled={active || busy}
            onChange={(event) => setGainDb(Number(event.currentTarget.value))}
            className="w-full accent-primary disabled:opacity-50"
          />
          <label className="flex items-center justify-between gap-3 text-xs">
            <span>峰值限幅</span>
            <input
              type="checkbox"
              checked={limiter}
              disabled={active || busy}
              onChange={(event) => setLimiter(event.currentTarget.checked)}
            />
          </label>
          <label className="flex items-center justify-between gap-3 text-xs">
            <span>降噪（Android 系统效果）</span>
            <input
              type="checkbox"
              checked={noiseSuppression}
              disabled={active || busy}
              onChange={(event) => setNoiseSuppression(event.currentTarget.checked)}
            />
          </label>
          <label className="flex items-center justify-between gap-3 text-xs">
            <span>自动增益（Android 系统效果）</span>
            <input
              type="checkbox"
              checked={agc}
              disabled={active || busy}
              onChange={(event) => setAgc(event.currentTarget.checked)}
            />
          </label>
          <label className="flex items-center justify-between gap-3 text-xs">
            <span>回声消除（Android 系统效果）</span>
            <input
              type="checkbox"
              checked={aec}
              disabled={active || busy}
              onChange={(event) => setAec(event.currentTarget.checked)}
            />
          </label>
          <label className="flex items-center justify-between gap-3 text-xs">
            <span>输入源</span>
            <select
              aria-label="麦克风输入源"
              value={inputSource}
              disabled={active || busy}
              onChange={(event) => setInputSource(event.currentTarget.value)}
              className="rounded border border-border bg-background px-2 py-1"
            >
              <option value="MIC">标准麦克风</option>
              <option value="VOICE_COMMUNICATION">语音通话</option>
              <option value="VOICE_RECOGNITION">语音识别</option>
              <option value="CAMCORDER">录像</option>
              <option value="UNPROCESSED">未处理</option>
            </select>
          </label>
          <div className="border-t border-border/60 pt-3">
            <p className="text-xs font-medium">输入设备</p>
            <label className="mt-2 flex items-center justify-between gap-3 text-xs">
              <span>优先使用蓝牙眼镜/耳机麦克风</span>
              <input
                type="checkbox"
                checked={preferBluetoothMic}
                disabled={active || busy}
                onChange={(event) => setPreferBluetoothMic(event.currentTarget.checked)}
              />
            </label>
            <p className="mt-2 text-[11px] text-muted-foreground">
              连接蓝牙眼镜或耳机时自动改用其麦克风，断开后自动切回手机内置麦克风。蓝牙麦克风会自动使用“语音通话”路由，确保眼镜麦克风真正被选中。
            </p>
          </div>
          <div className="border-t border-border/60 pt-3">
            <p className="text-xs font-medium">手机应用优先</p>
            <label className="mt-2 flex items-center justify-between gap-3 text-xs">
              <span>本地应用使用麦克风时自动让出</span>
              <input
                type="checkbox"
                checked={autoYield}
                disabled={active || busy}
                onChange={(event) => setAutoYield(event.currentTarget.checked)}
              />
            </label>
            <label className="mt-2 flex items-center justify-between gap-3 text-xs">
              <span>本地应用用完后自动恢复</span>
              <input
                type="checkbox"
                checked={autoResume}
                disabled={active || busy}
                onChange={(event) => setAutoResume(event.currentTarget.checked)}
              />
            </label>
            <p className="mt-2 text-[11px] text-muted-foreground">
              AudioGo 会检测来电和响铃、语音通话、录音以及任何正在使用麦克风的本机应用（包括输入法语音输入），并主动释放麦克风；本机应用用完后自动切回。恢复通常需要 0.5–2 秒。
            </p>
          </div>
          <p className="text-[11px] text-muted-foreground">
            当前生效的系统效果：{activeEffects || '无'}
          </p>
          <p className="text-[11px] text-muted-foreground">
            Android 的降噪、自动增益和回声消除取决于机型，不支持的效果会自动跳过。Windows 软件里请把麦克风选为“CABLE Output (VB-Audio Virtual Cable)”。
          </p>
        </div>
      </details>

      {(statusLine || mic.yielded) && (
        <p role="status" className="text-xs text-status-warn">
          {statusLine ?? (mic.yielded ? '麦克风已为本地应用暂停' : '')}
        </p>
      )}
    </section>
  );
}