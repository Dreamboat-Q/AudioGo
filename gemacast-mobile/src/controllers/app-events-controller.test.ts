import { describe, expect, it } from 'bun:test';
import type { Event as TauriEvent, UnlistenFn } from '@tauri-apps/api/event';
import { AppEventsController, type AppEventListen } from './app-events-controller';

/**
 * How many native events `start()` subscribes to. Named rather than inlined so
 * adding a listener touches one place instead of three assertions.
 */
const NATIVE_LISTENER_COUNT = 16;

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
    expect(eventNames).toHaveLength(NATIVE_LISTENER_COUNT);

    const unlisten = () => {
      cleanupCalls += 1;
    };
    pending.forEach((resolve) => resolve(unlisten));

    const stop = await starting;
    expect(ready).toBe(true);
    stop();
    expect(cleanupCalls).toBe(NATIVE_LISTENER_COUNT);
  });

  it('cleans up partial listeners and fails closed when discovery subscription fails', async () => {
    let registered = 0;
    let cleanedUp = 0;

    async function listenEvent<T>(
      eventName: string,
      _handler: (event: TauriEvent<T>) => void,
    ): Promise<UnlistenFn> {
      registered += 1;
      if (eventName === 'streamer-discovered') {
        throw new Error('native event bridge unavailable');
      }
      return () => {
        cleanedUp += 1;
      };
    }

    const controller = new AppEventsController(listenEvent as AppEventListen);
    let startError: unknown;

    try {
      await controller.start();
    } catch (error) {
      startError = error;
    }

    expect(registered).toBe(NATIVE_LISTENER_COUNT);
    expect(startError).toBeInstanceOf(Error);
    expect((startError as Error).message).toContain('streamer-discovered');
    expect(cleanedUp).toBe(NATIVE_LISTENER_COUNT - 1);
  });
});
