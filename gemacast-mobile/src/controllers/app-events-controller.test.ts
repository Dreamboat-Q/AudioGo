import { describe, expect, it } from 'bun:test';
import type { Event as TauriEvent, UnlistenFn } from '@tauri-apps/api/event';
import { AppEventsController, type AppEventListen } from './app-events-controller';

describe('AppEventsController', () => {
  it('waits until every native event listener is registered before resolving', async () => {
    const pending: Array<(unlisten: UnlistenFn) => void> = [];
    const eventNames: string[] = [];

    function listenEvent<T>(
      eventName: string,
      _handler: (event: TauriEvent<T>) => void,
    ): Promise<UnlistenFn> {
      eventNames.push(eventName);
      return new Promise((resolve) => {
        pending.push(resolve);
      });
    }

    const controller = new AppEventsController(listenEvent as AppEventListen);
    let ready = false;
    let cleanupCalls = 0;

    const starting = controller.start().then((stop) => {
      ready = true;
      return stop;
    });

    await Promise.resolve();
    expect(ready).toBe(false);
    expect(eventNames).toHaveLength(15);

    const unlisten = () => {
      cleanupCalls += 1;
    };
    pending.forEach((resolve) => resolve(unlisten));

    const stop = await starting;
    expect(ready).toBe(true);
    stop();
    expect(cleanupCalls).toBe(15);
  });
});
