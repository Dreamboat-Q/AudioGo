import { useRef } from 'react';
import { DeviceInfo } from '../device/DeviceInfo';
import { StreamerList } from '../streamers/StreamerList';
import { ManualConnect } from '../streamers/ManualConnect';
import { ConnectionReadout } from '../latency/ConnectionReadout';
import { PhoneMicrophone } from '../microphone/PhoneMicrophone';
import { SettingsDrawer } from '../settings/SettingsDrawer';
import { useWakeLock } from '../../hooks/use-wake-lock';
import { useAppStore } from '../../stores/app-store';

export function AppShell() {
  const keepScreenOn = useAppStore((s) => s.settings.keepScreenOn);
  useWakeLock(keepScreenOn);
  // The whole page is the single scroll container. Previously only the
  // streamer list scrolled while this shell was overflow-hidden, so anything
  // above/below the list was clipped on short screens and drag/wheel events
  // outside the list (especially through desktop mirroring) did nothing.
  const pageScrollRef = useRef<HTMLElement | null>(null);

  return (
    <>
      <SettingsDrawer />

      <main
        ref={pageScrollRef}
        className="mx-auto flex h-dvh max-w-lg flex-col gap-6 px-6 overflow-y-auto overscroll-contain hide-scrollbar"
        style={{
          paddingTop: 'calc(4rem + env(safe-area-inset-top, 0px))',
          paddingBottom: 'calc(2rem + env(safe-area-inset-bottom, 0px))',
        }}
      >
        <DeviceInfo />

        {/* Hidden unless there is a live session to report on. */}
        <ConnectionReadout />

        {/* Independent phone -> PC microphone; hidden until a PC address is known. */}
        <PhoneMicrophone />

        <ManualConnect />
        <StreamerList scrollContainerRef={pageScrollRef} />
      </main>
    </>
  );
}
