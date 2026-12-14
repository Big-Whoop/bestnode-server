import { useEffect, useSyncExternalStore } from 'react';

/**
 * Whether a page asks for the game page's width (F26): the live boards widen the games and tournaments pages while
 * they are shown.
 */
let wanted = 0;
const listeners = new Set<() => void>();

function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

function change(by: number) {
  wanted += by;
  listeners.forEach((listener) => listener());
}

/** Whether something on the page wants it wide. */
export function useWide(): boolean {
  return useSyncExternalStore(subscribe, () => wanted > 0);
}

/** Asks for the wide page while `on` holds. */
export function useWidePage(on: boolean): void {
  useEffect(() => {
    if (!on) {
      return;
    }
    change(1);
    return () => change(-1);
  }, [on]);
}
