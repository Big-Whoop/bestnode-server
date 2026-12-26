import { useEffect, useState } from 'react';

/** Asked before the app leaves the page; it calls `leave` to go on. */
export type LeaveGuard = (path: string, leave: () => void) => void;

let guard: LeaveGuard | null = null;

/** Whether the `popstate` being handled comes from `navigate`, not from the browser's back and forward. */
let navigating = false;

const here = () => window.location.pathname + window.location.search;

/**
 * Asks `next` before every change of page, by a link, by `navigate` or by the browser's back and forward, until the
 * returned function is called. The game page's Follow sets it while it follows.
 */
export function guardLeaving(next: LeaveGuard): () => void {
  guard = next;
  return () => {
    if (guard === next) {
      guard = null;
    }
  };
}

/** The path, following links made with `navigate` and the browser's back and forward. */
export function usePath(): string {
  const [path, setPath] = useState(window.location.pathname);
  useEffect(() => {
    let shown = here();
    const update = () => {
      const target = here();
      if (!navigating && guard && target !== shown) {
        // Back or forward: stay until the guard lets the page go.
        window.history.pushState(null, '', shown);
        guard(target, () => navigate(target, { force: true }));
        return;
      }
      shown = target;
      setPath(window.location.pathname);
    };
    window.addEventListener('popstate', update);
    return () => window.removeEventListener('popstate', update);
  }, []);
  return path;
}

/** Shows `path`; while a guard is set it asks first, unless `force`. */
export function navigate(path: string, { force = false }: { force?: boolean } = {}): void {
  if (guard && !force && path !== here()) {
    guard(path, () => navigate(path, { force: true }));
    return;
  }
  window.history.pushState(null, '', path);
  navigating = true;
  try {
    window.dispatchEvent(new PopStateEvent('popstate'));
  } finally {
    navigating = false;
  }
}

/** The game id of `/games/{id}`, or null. */
export function gameId(path: string): string | null {
  const match = /^\/games\/([^/]+)\/?$/.exec(path);
  return match ? decodeURIComponent(match[1]) : null;
}

export type Route =
  | { page: 'landing' }
  | { page: 'games' }
  | { page: 'game'; id: string }
  | { page: 'tournaments' }
  | { page: 'newTournament' }
  | { page: 'tournament'; id: string }
  | { page: 'editTournament'; id: string }
  | { page: 'cloneTournament'; id: string }
  | { page: 'makeRecurring'; id: string }
  | { page: 'seriesList' }
  | { page: 'series'; id: string }
  | { page: 'editSeries'; id: string }
  | { page: 'newRotation' }
  | { page: 'rotation'; id: string }
  | { page: 'editRotation'; id: string }
  | { page: 'rankings'; variant: 'standard' | 'chess960'; tab: 'setups' | 'users'; period?: 'month' | 'season' | 'year'; key?: string }
  | { page: 'setup'; variant: 'standard' | 'chess960'; setup: string }
  | { page: 'users' }
  | { page: 'online' }
  | { page: 'user'; id: string }
  | { page: 'sitePage'; slug: string }
  | { page: AccountPage };

/** The pages of accounts (F05), each at `/<name>`. */
export const ACCOUNT_PAGES = {
  'sign-in': 'signIn',
  register: 'register',
  confirm: 'confirm',
  'password-forgotten': 'passwordForgotten',
  reset: 'reset',
  account: 'account',
  connect: 'connect',
  'site-settings': 'siteSettings',
  'opening-books': 'books',
  play: 'play',
  contact: 'contact',
} as const;

export type AccountPage = (typeof ACCOUNT_PAGES)[keyof typeof ACCOUNT_PAGES];

/** The page of a path; unknown paths show the start page. */
export function route(path: string): Route {
  const account = /^\/([a-z-]+)\/?$/.exec(path);
  if (account && Object.hasOwn(ACCOUNT_PAGES, account[1])) {
    return { page: ACCOUNT_PAGES[account[1] as keyof typeof ACCOUNT_PAGES] };
  }
  // F47: the site's own pages
  const sitePage = /^\/p\/([a-z0-9-]{1,40})\/?$/.exec(path);
  if (sitePage) {
    return { page: 'sitePage', slug: sitePage[1] };
  }
  // F43: who is connected
  if (/^\/online\/?$/.test(path)) {
    return { page: 'online' };
  }
  // F42: the admins' users page
  if (/^\/admin\/users\/?$/.test(path)) {
    return { page: 'users' };
  }
  const user = /^\/admin\/users\/([^/]+)\/?$/.exec(path);
  if (user && decodable(user[1])) {
    return { page: 'user', id: decodeURIComponent(user[1]) };
  }
  const game = gameId(path);
  if (game) {
    return { page: 'game', id: game };
  }
  if (/^\/games\/?$/.test(path)) {
    return { page: 'games' };
  }
  if (/^\/tournaments\/?$/.test(path)) {
    return { page: 'tournaments' };
  }
  if (/^\/tournaments\/new\/?$/.test(path)) {
    return { page: 'newTournament' };
  }
  const edit = /^\/tournaments\/([^/]+)\/edit\/?$/.exec(path);
  if (edit) {
    return { page: 'editTournament', id: decodeURIComponent(edit[1]) };
  }
  const clone = /^\/tournaments\/([^/]+)\/clone\/?$/.exec(path);
  if (clone) {
    return { page: 'cloneTournament', id: decodeURIComponent(clone[1]) };
  }
  const recurring = /^\/tournaments\/([^/]+)\/recurring\/?$/.exec(path);
  if (recurring) {
    return { page: 'makeRecurring', id: decodeURIComponent(recurring[1]) };
  }
  if (/^\/series\/?$/.test(path)) {
    return { page: 'seriesList' };
  }
  const editSeries = /^\/series\/([^/]+)\/edit\/?$/.exec(path);
  if (editSeries) {
    return { page: 'editSeries', id: decodeURIComponent(editSeries[1]) };
  }
  const series = /^\/series\/([^/]+)\/?$/.exec(path);
  if (series) {
    return { page: 'series', id: decodeURIComponent(series[1]) };
  }
  if (/^\/rotations\/new\/?$/.test(path)) {
    return { page: 'newRotation' };
  }
  const editRotation = /^\/rotations\/([^/]+)\/edit\/?$/.exec(path);
  if (editRotation) {
    return { page: 'editRotation', id: decodeURIComponent(editRotation[1]) };
  }
  const rotation = /^\/rotations\/([^/]+)\/?$/.exec(path);
  if (rotation) {
    return { page: 'rotation', id: decodeURIComponent(rotation[1]) };
  }
  const tournament = /^\/tournaments\/([^/]+)\/?$/.exec(path);
  if (tournament) {
    return { page: 'tournament', id: decodeURIComponent(tournament[1]) };
  }
  // F51: `/rankings/<variant>/<month|season|year>[/<key>][/users]`
  const rankings = /^\/rankings(?:\/(standard|chess960)(?:\/(month|season|year)(?:\/(\d{4}(?:-[a-z0-9]+)?))?)?(?:\/(users|setups))?)?\/?$/.exec(path);
  if (rankings) {
    const variant = (rankings[1] ?? 'standard') as 'standard' | 'chess960';
    const tab = rankings[4] === 'users' ? 'users' : 'setups';
    if (rankings[2]) {
      return { page: 'rankings', variant, tab, period: rankings[2] as 'month' | 'season' | 'year', key: rankings[3] };
    }
    return { page: 'rankings', variant, tab };
  }
  const setupId = /^\/rankings\/(standard|chess960)\/setups\/(\d+)\/?$/.exec(path);
  if (setupId) {
    return { page: 'setup', variant: setupId[1] as 'standard' | 'chess960', setup: setupId[2] };
  }
  // a link from before F46 names the engine, `<user>/<client>/<engine>`: it shows that engine's setup that played last
  const setup = /^\/rankings\/(standard|chess960)\/setups\/([^/]+)\/([^/]+)\/([^/]+)\/?$/.exec(path);
  if (setup && [setup[2], setup[3], setup[4]].every(decodable)) {
    return {
      page: 'setup',
      variant: setup[1] as 'standard' | 'chess960',
      setup: [setup[2], setup[3], setup[4]].map(decodeURIComponent).join('/'),
    };
  }
  return { page: 'landing' };
}

/** Whether a path segment can be decoded: a stray `%` cannot. */
function decodable(segment: string): boolean {
  try {
    decodeURIComponent(segment);
    return true;
  } catch {
    return false;
  }
}

/** The path of a ranking's tab (F18): all time, or a month, season or year (F51), the current one without `key`. */
export function rankingsPath(
  variant: 'standard' | 'chess960',
  tab: 'setups' | 'users' = 'setups',
  period?: 'month' | 'season' | 'year',
  key?: string,
): string {
  if (period) {
    return `/rankings/${variant}/${period}${key ? `/${key}` : ''}${tab === 'users' ? '/users' : ''}`;
  }
  return tab === 'users' ? `/rankings/${variant}/users` : variant === 'standard' ? '/rankings' : `/rankings/${variant}`;
}

/** The path of a setup's page: by its id (F46), or, as links from before F46, by `<user>/<client>/<engine>` (F18). */
export function setupPath(variant: 'standard' | 'chess960', setup: number | string): string {
  if (typeof setup === 'number') {
    return `/rankings/${variant}/setups/${setup}`;
  }
  return `/rankings/${variant}/setups/${setup.split('/').map(encodeURIComponent).join('/')}`;
}
