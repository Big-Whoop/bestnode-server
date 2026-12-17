/**
 * Brings a page back after the server restarted (an update, a crash): Peter's wish that the site refreshes itself.
 *
 * A browser's `EventSource` reconnects by itself only after a network error. While the server restarts behind a
 * proxy, the reconnect gets an error status (502) instead, and the browser gives the stream up for good. So once a
 * stream that had delivered data is closed, the page asks the server, ever less often, whether it is back, and then
 * reloads: the reload opens every stream again and loads the frontend of the version that now runs.
 *
 * A game page learns of a normal restart earlier: the server interrupts its games while it stops, so the stream
 * ends with an interrupted `gameEnded` while the server still answers. That page waits until the server has been
 * away once, and after the reload it moves on to the replacement game as soon as there is one (F06).
 */

/** What a page says while it waits for the server to come back. */
export const LOST = 'The connection to the server was lost. The page reloads once the server is back.';

/** The first wait before asking again; it doubles after each miss, up to {@link LAST_MS}. */
export const FIRST_MS = 1_000;
export const LAST_MS = 15_000;

/** The waits between the questions whether the server is back: 1 s, 2 s, 4 s, 8 s, then 15 s. */
export function nextWaitMs(previousMs: number | null): number {
  return previousMs == null ? FIRST_MS : Math.min(previousMs * 2, LAST_MS);
}

/** What the waiting needs from the browser; tests pass their own. */
export interface Browser {
  isBack: () => Promise<boolean>;
  wait: (ms: number, then: () => void) => void;
  reload: () => void;
}

const browser: Browser = {
  isBack: () =>
    fetch('/api/site', { cache: 'no-store', credentials: 'same-origin' })
      .then((answer) => answer.ok)
      .catch(() => false),
  wait: (ms, then) => void window.setTimeout(then, ms),
  reload: () => window.location.reload(),
};

/**
 * Asks until the server answers, then reloads once. With `afterDown`, the server still answering does not count until
 * it has failed to answer once: it is on its way down.
 */
export function waitAndReload(using: Browser, afterDown = false): void {
  let wentDown = !afterDown;
  const ask = (waited: number | null) => {
    const ms = nextWaitMs(waited);
    using.wait(ms, () => {
      void using.isBack().then((back) => {
        if (back && wentDown) {
          using.reload();
          return;
        }
        wentDown ||= !back;
        // until it went down, keep asking every second so that a short restart is not missed
        ask(wentDown ? ms : null);
      });
    });
  };
  ask(null);
}

let waiting = false;

/**
 * Reloads the page once the server answers again; every stream of the page may call it, the page waits only once.
 * `afterDown` when the server is known to be stopping but may still answer.
 */
export function reloadWhenServerBack({ afterDown = false }: { afterDown?: boolean } = {}): void {
  if (waiting) {
    return;
  }
  waiting = true;
  waitAndReload(browser, afterDown);
}

/** Where the page keeps, across its reload, the game it saw interrupted. */
const INTERRUPTED_KEY = 'bestnode.interrupted';

/** Notes that this page saw `game` interrupted by a stopping server, so that it follows the replacement game. */
export function noteInterrupted(game: string): void {
  try {
    window.sessionStorage.setItem(INTERRUPTED_KEY, game);
  } catch {
    // no storage: the page stays on the interrupted game, which links the replacement
  }
}

/** Whether this page saw `game` interrupted and has not moved on to its replacement game yet. */
export function sawInterrupted(game: string): boolean {
  try {
    return window.sessionStorage.getItem(INTERRUPTED_KEY) === game;
  } catch {
    return false;
  }
}

/** Forgets the interrupted game once the page moved on, so that it moves on only once. */
export function forgetInterrupted(): void {
  try {
    window.sessionStorage.removeItem(INTERRUPTED_KEY);
  } catch {
    // no storage, nothing kept
  }
}
