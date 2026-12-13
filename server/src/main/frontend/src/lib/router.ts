import { useEffect, useState } from 'react';

/** The path, following links made with `navigate` and the browser's back and forward. */
export function usePath(): string {
  const [path, setPath] = useState(window.location.pathname);
  useEffect(() => {
    const update = () => setPath(window.location.pathname);
    window.addEventListener('popstate', update);
    return () => window.removeEventListener('popstate', update);
  }, []);
  return path;
}

export function navigate(path: string): void {
  window.history.pushState(null, '', path);
  window.dispatchEvent(new PopStateEvent('popstate'));
}

/** The game id of `/games/{id}`, or null. */
export function gameId(path: string): string | null {
  const match = /^\/games\/([^/]+)\/?$/.exec(path);
  return match ? decodeURIComponent(match[1]) : null;
}

export type Route =
  | { page: 'games' }
  | { page: 'game'; id: string }
  | { page: 'tournaments' }
  | { page: 'newTournament' }
  | { page: 'tournament'; id: string }
  | { page: 'editTournament'; id: string }
  | { page: 'cloneTournament'; id: string }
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
} as const;

export type AccountPage = (typeof ACCOUNT_PAGES)[keyof typeof ACCOUNT_PAGES];

/** The page of a path; unknown paths show the start page. */
export function route(path: string): Route {
  const account = /^\/([a-z-]+)\/?$/.exec(path);
  if (account && Object.hasOwn(ACCOUNT_PAGES, account[1])) {
    return { page: ACCOUNT_PAGES[account[1] as keyof typeof ACCOUNT_PAGES] };
  }
  const game = gameId(path);
  if (game) {
    return { page: 'game', id: game };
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
  const tournament = /^\/tournaments\/([^/]+)\/?$/.exec(path);
  if (tournament) {
    return { page: 'tournament', id: decodeURIComponent(tournament[1]) };
  }
  return { page: 'games' };
}
