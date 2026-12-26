import { useEffect, useReducer, useState } from 'react';
import { initialState, reduce, type GameState } from './gameState';
import { initialTournamentState, reduceTournament, type TournamentState } from './tournamentState';
import { reduceBoards, type BoardStreamState, type BoardView } from './boards';
import { LOST, noteInterrupted, reloadWhenServerBack } from './reconnect';
import { language, t } from './i18n';
import type {
  ContactSettings,
  ContactState,
  PagesHeader,
  SitePage,
  SitePageText,
  SitePageView,
  OnlineView,
  StrongGame,
  Account,
  AccountClient,
  Closure,
  UserDetail,
  UserEdit,
  UserPage,
  UserState,
  Analysis,
  AwayView,
  Candidate,
  BookUpload,
  BookView,
  ClientView,
  Clocks,
  EntryView,
  Failure,
  Filler,
  GameEnd,
  GameListEntry,
  GamePage,
  GameView,
  HeldView,
  LoadView,
  MoveView,
  NewToken,
  OpeningView,
  Pairing,
  PauseMode,
  PauseState,
  PauseView,
  PendingAuthorization,
  PonderView,
  PeriodKind,
  PeriodsPage,
  RankingView,
  RotationRequest,
  RotationView,
  SeriesRequest,
  SeriesRule,
  SeriesUpcoming,
  SeriesView,
  SetupView,
  Site,
  ReleaseView,
  TablebaseDownload,
  SiteUpdate,
  SlotRequest,
  UpdateCutoff,
  Standings,
  StatusView,
  TournamentPage,
  TournamentSettings,
  TournamentStatus,
  TournamentSummary,
  TournamentView,
  Variant,
} from './types';

/** `GET /api/games` with a status; the list page calls it again every 10 s. */
export async function fetchGames(status: 'running' | 'finished', size = 50): Promise<GameListEntry[]> {
  const response = await fetch(`/api/games?status=${status}&size=${size}`);
  if (!response.ok) {
    throw new Error(t('error.status', { status: String(response.status) }));
  }
  return response.json();
}

/** `GET /api/games/page`: one page of the running or the finished games, with how many there are. */
export function fetchGamePage(status: 'running' | 'finished', page: number, size: number): Promise<GamePage> {
  return call<GamePage>('GET', `/api/games/page?status=${status}&page=${page}&size=${size}`);
}

/** The games list, refreshed every `intervalMs`. */
export function useGames(intervalMs = 10_000): { running: GameListEntry[]; finished: GameListEntry[]; error: string | null } {
  const [state, setState] = useState<{ running: GameListEntry[]; finished: GameListEntry[]; error: string | null }>({
    running: [],
    finished: [],
    error: null,
  });
  useEffect(() => {
    let active = true;
    const load = () =>
      Promise.all([fetchGames('running'), fetchGames('finished')])
        .then(([running, finished]) => active && setState({ running, finished, error: null }))
        .catch((error: Error) => active && setState((previous) => ({ ...previous, error: error.message })));
    load();
    const timer = window.setInterval(load, intervalMs);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, [intervalMs]);
  return state;
}

/** What a page says when a stream that everyone may see fails at once. */
const FAILED = (): string => t('error.failed');

/** What a page says when its stream fails at once: a 404, since what a viewer may not see does not exist for them (F05). */
const NOT_VISIBLE = (): string => t('error.notVisible');

/** Follows a game over SSE; `EventSource` reconnects by itself and gets a new snapshot, and once the browser gives up the page reloads when the server is back. Closes when it ends. */
export function useGameStream(id: string): [GameState, (ply: number | null) => void] {
  const [state, dispatch] = useReducer(reduce, initialState);
  useEffect(() => {
    let ended = false;
    const source = new EventSource(`/api/games/${encodeURIComponent(id)}/events?viewer=${viewerId()}`);
    const on = <T,>(type: string, handle: (data: T) => void) =>
      source.addEventListener(type, (event) => handle(JSON.parse((event as MessageEvent<string>).data) as T));
    let seen = false;
    on<GameView>('snapshot', (view) => {
      seen = true;
      dispatch({ type: 'snapshot', view, at: performance.now() });
      if (view.status === 'finished') {
        ended = true;
        source.close();
      }
    });
    on<MoveView>('move', (move) => dispatch({ type: 'move', move }));
    on<Clocks>('clocks', (clocks) => dispatch({ type: 'clocks', clocks, at: performance.now() }));
    on<Analysis>('pv', (analysis) => dispatch({ type: 'pv', analysis }));
    on<PonderView>('ponder', (ponder) => dispatch({ type: 'ponder', ponder }));
    on<AwayView>('away', (away) => dispatch({ type: 'away', away }));
    on<{ color: 'white' | 'black' }>('back', (back) => dispatch({ type: 'back', color: back.color }));
    on<LoadView>('load', (load) => dispatch({ type: 'load', load }));
    on<HeldView>('held', (held) => dispatch({ type: 'held', since: held.since ?? null }));
    on<HeldView>('resumed', () => dispatch({ type: 'held', since: null }));
    on<{ at: string }>('playStarted', (started) => dispatch({ type: 'playStarted', at: started.at }));
    on<GameEnd>('gameEnded', (end) => {
      dispatch({ type: 'gameEnded', end, at: performance.now() });
      ended = true;
      source.close();
      if (end.interrupted) {
        // the server stops (F06): reload once it is back, then go on to the replacement game
        noteInterrupted(id);
        reloadWhenServerBack({ afterDown: true });
      }
    });
    source.onerror = () => {
      if (!ended && source.readyState === EventSource.CLOSED) {
        dispatch({ type: 'error', message: seen ? LOST() : NOT_VISIBLE() });
        if (seen) {
          reloadWhenServerBack();
        }
      }
    };
    return () => source.close();
  }, [id]);
  return [state, (ply) => dispatch({ type: 'select', ply })];
}

/** A refused request, with the server's reason. */
export class RequestFailed extends Error {
  constructor(readonly failure: Failure) {
    super(failure.field ? `${failure.field}: ${failure.reason}` : failure.reason);
  }
}

/** The CSRF token the server keeps in the `XSRF-TOKEN` cookie, sent back as the `X-XSRF-TOKEN` header. */
export function csrfToken(cookies: string = document.cookie): string | null {
  for (const cookie of cookies.split(';')) {
    const [name, ...value] = cookie.trim().split('=');
    if (name === 'XSRF-TOKEN') {
      return decodeURIComponent(value.join('='));
    }
  }
  return null;
}

/** The headers of a request: JSON when it has a body, the CSRF token when it changes something. */
export function headersOf(method: string, body: unknown, token: string | null): Record<string, string> {
  const headers: Record<string, string> = {};
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  if (method !== 'GET' && token) {
    headers['X-XSRF-TOKEN'] = token;
  }
  return headers;
}

export async function call<T>(method: string, path: string, body?: unknown): Promise<T> {
  if (method !== 'GET' && csrfToken() == null) {
    // The server sets the cookie on every answer; a first request makes sure there is one.
    await fetch('/api/site');
  }
  const response = await fetch(path, {
    method,
    // the server answers its refusals in the page's language (F48)
    headers: { ...headersOf(method, body, csrfToken()), 'Accept-Language': language() },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!response.ok) {
    let failure: Failure = { status: response.status, reason: t('error.status', { status: String(response.status) }) };
    try {
      failure = { ...failure, ...((await response.json()) as Partial<Failure>) };
    } catch {
      // No JSON body: keep the status.
    }
    throw new RequestFailed(failure);
  }
  // 202 and 204 come without a body.
  const text = await response.text();
  return (text === '' ? undefined : JSON.parse(text)) as T;
}

const VIEWER = crypto.randomUUID();

/**
 * This page's random id. Its streams carry it, so that a game the page follows into waits until the page has it
 * open (ADR 0025). It lasts as long as the page is loaded, which covers the app's own navigation; a duplicated tab
 * gets its own.
 */
export function viewerId(): string {
  return VIEWER;
}

/** The follow requests in the order they were made, so that a later one is never overtaken by an earlier one. */
let followRequests: Promise<unknown> = Promise.resolve();

const inOrder = (request: () => Promise<void>) => {
  followRequests = followRequests.then(request).catch(() => undefined);
};

/** What this page follows, for the server; `to` is the game it goes to once `from` has ended. Failures are ignored. */
export const followApi = {
  put: (follow: { tournament: string; target: string; from: string | null; to: string | null }) =>
    inOrder(() => call<void>('PUT', `/api/follows/${viewerId()}`, follow)),
  remove: () => inOrder(() => call<void>('DELETE', `/api/follows/${viewerId()}`)),
};

/** One game, running or stored. */
export const fetchGame = (id: string) => call<GameView>('GET', `/api/games/${encodeURIComponent(id)}`);

export const tournamentsApi = {
  list: () => call<TournamentSummary[]>('GET', '/api/tournaments'),
  /** The tournaments of one status, all of them. */
  listOf: (status: TournamentStatus) => call<TournamentSummary[]>('GET', `/api/tournaments?status=${status}`),
  /** One page of the tournaments of one status, with how many there are. */
  page: (status: TournamentStatus, page: number, size: number) =>
    call<TournamentPage>('GET', `/api/tournaments/page?status=${status}&page=${page}&size=${size}`),
  get: (id: string) => call<TournamentView>('GET', `/api/tournaments/${encodeURIComponent(id)}`),
  create: (settings: Partial<TournamentSettings>) => call<TournamentView>('POST', '/api/tournaments', settings),
  update: (id: string, settings: Partial<TournamentSettings>) =>
    call<TournamentView>('PUT', `/api/tournaments/${encodeURIComponent(id)}`, settings),
  remove: (id: string) => call<void>('DELETE', `/api/tournaments/${encodeURIComponent(id)}`),
  /** Clears the time the server starts it by itself (F34). */
  clearStartsAt: (id: string) => call<void>('DELETE', `/api/tournaments/${encodeURIComponent(id)}/starts-at`),
  start: (id: string) => call<TournamentView>('POST', `/api/tournaments/${encodeURIComponent(id)}/start`),
  cancel: (id: string) => call<TournamentView>('POST', `/api/tournaments/${encodeURIComponent(id)}/cancel`),
  /** Queues the tournament to start by itself once its owner's running one ends (F33). */
  queue: (id: string) => call<TournamentView>('POST', `/api/tournaments/${encodeURIComponent(id)}/queue`),
  unqueue: (id: string) => call<TournamentView>('DELETE', `/api/tournaments/${encodeURIComponent(id)}/queue`),
  pause: (id: string, mode: PauseMode) =>
    call<TournamentView>('PUT', `/api/tournaments/${encodeURIComponent(id)}/pause`, { mode }),
  resume: (id: string) => call<TournamentView>('DELETE', `/api/tournaments/${encodeURIComponent(id)}/pause`),
  /** Games per entry at once (F20), also while the tournament runs: 0 for automatic. */
  /** Fills a slot: a user slot's id, or `open`; in yolo mode the slot may be left out. */
  enter: (id: string, slot: string | null, client: string, engine: string) =>
    call<TournamentView>('POST', `/api/tournaments/${encodeURIComponent(id)}/entries`, { slot, client, engine }),
  leave: (id: string, entry: Pick<EntryView, 'client' | 'engine'>) =>
    call<TournamentView>('DELETE', `/api/tournaments/${encodeURIComponent(id)}/entries/${entryPath(entry)}`),
  request: (id: string, client: string, engine: string) =>
    call<TournamentView>('POST', `/api/tournaments/${encodeURIComponent(id)}/requests`, { client, engine }),
  accept: (id: string, request: string) =>
    call<TournamentView>('POST', `/api/tournaments/${encodeURIComponent(id)}/requests/${encodeURIComponent(request)}/accept`),
  decline: (id: string, request: string) =>
    call<TournamentView>('POST', `/api/tournaments/${encodeURIComponent(id)}/requests/${encodeURIComponent(request)}/decline`),
  takeBack: (id: string, request: string) =>
    call<TournamentView>('DELETE', `/api/tournaments/${encodeURIComponent(id)}/requests/${encodeURIComponent(request)}`),
  /** Offers one more engine for a free open slot at the start (F30). */
  joinAsFiller: (id: string, client: string, engine: string) =>
    call<TournamentView>('POST', `/api/tournaments/${encodeURIComponent(id)}/fillers`, { client, engine }),
  removeFiller: (id: string, filler: string) =>
    call<TournamentView>('DELETE', `/api/tournaments/${encodeURIComponent(id)}/fillers/${encodeURIComponent(filler)}`),
  declineInvitation: (id: string) => call<TournamentView>('DELETE', `/api/tournaments/${encodeURIComponent(id)}/invitation`),
  clients: () => call<ClientView[]>('GET', '/api/clients'),
  users: (prefix: string) => call<string[]>('GET', `/api/users?prefix=${encodeURIComponent(prefix)}`),
};

/** The site's pause (F24): everyone reads it, admins set and lift it. */
export const pauseApi = {
  site: () => call<{ pause?: PauseView | null }>('GET', '/api/site/pause'),
  pauseSite: (mode: PauseMode) => call<{ pause?: PauseView | null }>('PUT', '/api/site/pause', { mode }),
  resumeSite: () => call<{ pause?: PauseView | null }>('DELETE', '/api/site/pause'),
};

/** The scheduled update of server and clients (F27): everyone reads it, admins schedule and cancel it. */
export const updateApi = {
  get: () => call<{ update?: SiteUpdate | null }>('GET', '/api/site/update'),
  schedule: (at: string, serverVersion: string, clientVersion: string) =>
    call<{ update?: SiteUpdate | null }>('PUT', '/api/site/update', { at, serverVersion, clientVersion }),
  cancel: () => call<{ update?: SiteUpdate | null }>('DELETE', '/api/site/update'),
  preview: (at: string) => call<UpdateCutoff[]>('GET', `/api/site/update/preview?at=${encodeURIComponent(at)}`),
  /** Early access leaves out the version it waits to install (F28). */
  skip: () => call<{ update?: SiteUpdate | null }>('POST', '/api/site/update/skip'),
};

/** The server's own version and releases (F28), for admins. */
export const releaseApi = {
  get: () => call<ReleaseView>('GET', '/api/site/release'),
  check: () => call<ReleaseView>('POST', '/api/site/release/check'),
};

/** The server's Syzygy tables and their download (F32), for admins. */
export const tablebasesApi = {
  get: () => call<TablebaseDownload>('GET', '/api/site/tablebases'),
  target: (target: number) => call<TablebaseDownload>('PUT', '/api/site/tablebases', { target }),
  pause: () => call<TablebaseDownload>('POST', '/api/site/tablebases/pause'),
  resume: () => call<TablebaseDownload>('POST', '/api/site/tablebases/resume'),
  check: () => call<TablebaseDownload>('POST', '/api/site/tablebases/check'),
};

/** Opening books (F19). */
export const booksApi = {
  list: () => call<BookView[]>('GET', '/api/books'),
  /** Uploads a file as multipart; the browser sets the boundary. */
  upload: async (file: File, name: string, variant: string): Promise<BookUpload> => {
    if (csrfToken() == null) {
      await fetch('/api/site');
    }
    const body = new FormData();
    body.append('file', file);
    if (name.trim() !== '') {
      body.append('name', name.trim());
    }
    body.append('variant', variant);
    const token = csrfToken();
    const response = await fetch('/api/books', { method: 'POST', body, headers: { 'Accept-Language': language(), ...(token ? { 'X-XSRF-TOKEN': token } : {}) } });
    if (!response.ok) {
      let failure: Failure = { status: response.status, reason: t('error.status', { status: String(response.status) }) };
      try {
        failure = { ...failure, ...((await response.json()) as Partial<Failure>) };
      } catch {
        // No JSON body: keep the status.
      }
      throw new RequestFailed(failure);
    }
    return response.json();
  },
  openings: (id: string, from: number, limit = 50) =>
    call<OpeningView[]>('GET', `/api/books/${encodeURIComponent(id)}/openings?from=${from}&limit=${limit}`),
  change: (id: string, change: { name?: string; shared?: boolean }) =>
    call<BookView>('PATCH', `/api/books/${encodeURIComponent(id)}`, change),
  remove: (id: string) => call<void>('DELETE', `/api/books/${encodeURIComponent(id)}`),
};

/** An entry's path: `user/client/engine` with each part encoded; entries from before F09 have no engine. */
export const rankingsApi = {
  /** All time, or a month, season or year (F51): the current one, or the one with `key`. */
  ranking: (variant: Variant, period?: PeriodKind, key?: string) =>
    call<RankingView>('GET', period ? `/api/rankings/${variant}?period=${period}${key ? `&at=${encodeURIComponent(key)}` : ''}` : `/api/rankings/${variant}`),
  /** The hall of fame of a kind of period (F51): its finished periods, newest first. */
  periods: (variant: Variant, kind: PeriodKind, page = 0) => call<PeriodsPage>('GET', `/api/rankings/${variant}/periods?kind=${kind}&page=${page}`),
  /** A setup's page by its id (F46), or the last played setup of an engine by `<user>/<client>/<engine>`. */
  setup: (variant: Variant, setup: string) =>
    call<SetupView>('GET', `/api/rankings/${variant}/setups/${setup.split('/').map(encodeURIComponent).join('/')}`),
};

export function entryPath(entry: Pick<EntryView, 'client' | 'engine'>): string {
  return [...entry.client.split('/'), ...(entry.engine ? [entry.engine] : [])].map(encodeURIComponent).join('/');
}

export const accountApi = {
  site: () => call<Site>('GET', '/api/site'),
  /** The signed-in user, or null for a guest. */
  me: async (): Promise<Account | null> => {
    try {
      return await call<Account>('GET', '/api/account');
    } catch (error) {
      if (error instanceof RequestFailed && error.failure.status === 401) {
        return null;
      }
      throw error;
    }
  },
  register: (username: string, email: string, password: string, connect: string | null) =>
    call<void>('POST', '/api/account/registration', { username, email, password, connect }),
  confirm: (token: string) => call<Account>('POST', '/api/account/confirmation', { token }),
  resend: (email: string) => call<void>('POST', '/api/account/confirmation/resend', { email }),
  signIn: (login: string, password: string, staySignedIn: boolean) =>
    call<void>('POST', '/api/session', { login, password, staySignedIn }),
  signOut: () => call<void>('DELETE', '/api/session'),
  signOutEverywhere: () => call<void>('DELETE', '/api/account/sessions'),
  requestReset: (email: string) => call<void>('POST', '/api/account/password-reset', { email }),
  reset: (token: string, password: string) => call<Account>('PUT', '/api/account/password-reset', { token, password }),
  setUp: (username: string, email: string, password: string) =>
    call<Account>('PUT', '/api/account/setup', { username, email, password }),
  changePassword: (current: string, password: string) => call<void>('PUT', '/api/account/password', { current, password }),
  clients: () => call<AccountClient[]>('GET', '/api/account/clients'),
  createClient: (name: string) => call<NewToken>('POST', '/api/account/clients', { name }),
  newToken: (name: string) => call<NewToken>('POST', `/api/account/clients/${encodeURIComponent(name)}/token`),
  renameClient: (name: string, to: string) =>
    call<AccountClient>('PUT', `/api/account/clients/${encodeURIComponent(name)}`, { name: to }),
  /** Sets the signed-in user's language (F48): a language file's code, or null for the browser's. */
  setLanguage: (language: string | null) => call<void>('PUT', '/api/account/language', { language }),
  setMachine: (name: string, machine: string) =>
    call<void>('PUT', `/api/account/clients/${encodeURIComponent(name)}/machine`, { machine }),
  deleteClient: (name: string) => call<void>('DELETE', `/api/account/clients/${encodeURIComponent(name)}`),
  authorization: (code: string) =>
    call<PendingAuthorization>('GET', `/api/client-authorizations/${encodeURIComponent(code)}`),
  approve: (code: string, name: string) =>
    call<unknown>('POST', `/api/client-authorizations/${encodeURIComponent(code)}/approve`, { name }),
  deny: (code: string) => call<void>('POST', `/api/client-authorizations/${encodeURIComponent(code)}/deny`),
  siteSettings: () => call<SiteSettings>('GET', '/api/site-settings'),
  saveSiteSettings: (registrationOpen: boolean) => call<SiteSettings>('PUT', '/api/site-settings', { registrationOpen }),
  /** Lets users who are no admins create series, or not (F34). */
  saveUsersMayCreateSeries: (usersMayCreateSeries: boolean) =>
    call<SiteSettings>('PUT', '/api/site-settings', { usersMayCreateSeries }),
  /** Sets the admin notification address, "" for none (F50). */
  saveAdminNotificationAddress: (adminNotificationAddress: string) =>
    call<SiteSettings>('PUT', '/api/site-settings', { adminNotificationAddress }),
  /** Sends a test mail to the admin notification address (F50). */
  testAdminNotification: () => call<void>('POST', '/api/site-settings/test-notification'),
  /** What closing the signed-in user's account would do (F42). */
  closure: () => call<Closure>('GET', '/api/account/closure'),
  /** Closes the signed-in user's account (F42). */
  close: (password: string) => call<void>('POST', '/api/account/closure', { password }),
};

/** The site's own pages and the contact form (F47). */
export const pagesApi = {
  header: () => call<PagesHeader>('GET', '/api/pages'),
  page: (slug: string) => call<SitePageView>('GET', `/api/pages/${encodeURIComponent(slug)}`),
  all: () => call<SitePage[]>('GET', '/api/admin/pages'),
  /** A new page with its title in a language, which becomes its main one. */
  create: (title: string, language: string) => call<SitePage>('POST', '/api/admin/pages', { title, language }),
  /** `texts` adds or changes a language's text, `null` removes it; `language` makes one the main language. */
  change: (
    id: string,
    change: Partial<Pick<SitePage, 'slug' | 'published' | 'position' | 'privacy' | 'language'>> & {
      texts?: Record<string, SitePageText | null>;
    },
  ) =>
    call<SitePage>('PUT', `/api/admin/pages/${encodeURIComponent(id)}`, change),
  remove: (id: string) => call<void>('DELETE', `/api/admin/pages/${encodeURIComponent(id)}`),
  preview: (body: string) => call<{ html: string }>('POST', '/api/admin/pages/preview', { body }),
  contactSettings: () => call<ContactSettings>('GET', '/api/admin/contact'),
  saveContactSettings: (change: { recipients?: string; guests?: boolean }) =>
    call<ContactSettings>('PUT', '/api/admin/contact', change),
  testContact: () => call<void>('POST', '/api/admin/contact/test'),
  contact: () => call<ContactState>('GET', '/api/contact'),
  send: (message: { name: string; email: string; subject: string; message: string; website: string; openedAt: number }) =>
    call<void>('POST', '/api/contact', message),
};

/** The admins' users page (F42). */
export const usersApi = {
  list: (query: UserQuery) => {
    const params = new URLSearchParams({
      query: query.query,
      state: query.state,
      sort: query.sort,
      descending: String(query.descending),
      page: String(query.page),
    });
    if (query.adminsOnly) {
      params.set('admin', 'true');
    }
    return call<UserPage>('GET', `/api/admin/users?${params.toString()}`);
  },
  get: (id: string) => call<UserDetail>('GET', `/api/admin/users/${encodeURIComponent(id)}`),
  edit: (id: string, edit: UserEdit) => call<UserDetail>('PUT', `/api/admin/users/${encodeURIComponent(id)}`, edit),
  sendReset: (id: string) => call<void>('POST', `/api/admin/users/${encodeURIComponent(id)}/password-reset`),
  signOut: (id: string) => call<void>('DELETE', `/api/admin/users/${encodeURIComponent(id)}/sessions`),
  block: (id: string, note: string) =>
    call<UserDetail>('POST', `/api/admin/users/${encodeURIComponent(id)}/block`, { note }),
  unblock: (id: string) => call<UserDetail>('POST', `/api/admin/users/${encodeURIComponent(id)}/unblock`),
  remove: (id: string) => call<void>('DELETE', `/api/admin/users/${encodeURIComponent(id)}`),
};

/** The filters, order and page of the admins' list of users (F42). */
export interface UserQuery {
  query: string;
  /** A state, or empty for every user who is not closed. */
  state: '' | UserState;
  adminsOnly: boolean;
  sort: 'username' | 'registered' | 'lastActive';
  descending: boolean;
  page: number;
}

/** The admins' switches. */
export interface SiteSettings {
  registrationOpen: boolean;
  /** Whether users who are no admins may create series (F34). */
  usersMayCreateSeries: boolean;
  /** Where admin notifications go, null for none (F50). */
  adminNotificationAddress: string | null;
  /** Whether the server can send mail. */
  mailWorks: boolean;
}

/** Recurring tournaments (F34). */
export const seriesApi = {
  list: () => call<SeriesView[]>('GET', '/api/series'),
  get: (id: string) => call<SeriesView>('GET', `/api/series/${encodeURIComponent(id)}`),
  create: (request: SeriesRequest) => call<SeriesView>('POST', '/api/series', request),
  update: (id: string, request: SeriesRequest) => call<SeriesView>('PUT', `/api/series/${encodeURIComponent(id)}`, request),
  remove: (id: string) => call<void>('DELETE', `/api/series/${encodeURIComponent(id)}`),
  pause: (id: string) => call<SeriesView>('PUT', `/api/series/${encodeURIComponent(id)}/pause`),
  resume: (id: string) => call<SeriesView>('DELETE', `/api/series/${encodeURIComponent(id)}/pause`),
  end: (id: string) => call<SeriesView>('POST', `/api/series/${encodeURIComponent(id)}/end`),
  skip: (id: string, due: string) =>
    call<SeriesView>('PUT', `/api/series/${encodeURIComponent(id)}/skips/${encodeURIComponent(due)}`),
  unskip: (id: string, due: string) =>
    call<SeriesView>('DELETE', `/api/series/${encodeURIComponent(id)}/skips/${encodeURIComponent(due)}`),
  preview: (rule: SeriesRule, opensBeforeMinutes: number) =>
    call<SeriesUpcoming[]>('POST', '/api/series/preview', { rule, opensBeforeMinutes }),
  /** The occurrences that start before `until` plus 30 minutes, for the update card (F27). */
  occurrences: (until: string) => call<SeriesUpcoming[]>('GET', `/api/series/occurrences?until=${encodeURIComponent(until)}`),
};

/** Rotations of back-to-back series (F52). */
export const rotationsApi = {
  list: () => call<RotationView[]>('GET', '/api/rotations'),
  get: (id: string) => call<RotationView>('GET', `/api/rotations/${encodeURIComponent(id)}`),
  create: (request: RotationRequest) => call<RotationView>('POST', '/api/rotations', request),
  update: (id: string, request: RotationRequest) => call<RotationView>('PUT', `/api/rotations/${encodeURIComponent(id)}`, request),
  /** Makes a series' tournament the next one. */
  next: (id: string, seriesId: string) => call<RotationView>('POST', `/api/rotations/${encodeURIComponent(id)}/next`, { seriesId }),
  pause: (id: string) => call<RotationView>('POST', `/api/rotations/${encodeURIComponent(id)}/pause`),
  resume: (id: string) => call<RotationView>('POST', `/api/rotations/${encodeURIComponent(id)}/resume`),
  end: (id: string) => call<RotationView>('POST', `/api/rotations/${encodeURIComponent(id)}/end`),
};

/** Something loaded and loaded again every `intervalMs`, or once without one. */
export function usePolled<T>(load: () => Promise<T>, intervalMs: number | null, deps: unknown[] = []): {
  data: T | null;
  error: string | null;
} {
  const [state, setState] = useState<{ data: T | null; error: string | null }>({ data: null, error: null });
  useEffect(() => {
    let active = true;
    const run = () =>
      load()
        .then((data) => active && setState({ data, error: null }))
        .catch((error: Error) => active && setState((previous) => ({ ...previous, error: error.message })));
    run();
    const timer = intervalMs == null ? undefined : window.setInterval(run, intervalMs);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, [intervalMs, ...deps]);
  return state;
}

/** Follows a tournament over SSE: a snapshot, then its changes; `EventSource` reconnects by itself. */
export function useTournamentStream(id: string): TournamentState {
  const [state, dispatch] = useReducer(reduceTournament, initialTournamentState);
  useEffect(() => {
    const source = new EventSource(`/api/tournaments/${encodeURIComponent(id)}/events?viewer=${viewerId()}`);
    const on = <T,>(type: string, handle: (data: T, version: number) => void) =>
      source.addEventListener(type, (event) => {
        const message = event as MessageEvent<string>;
        handle(JSON.parse(message.data) as T, Number(message.lastEventId));
      });
    let seen = false;
    on<TournamentView>('snapshot', (view) => {
      seen = true;
      dispatch({ type: 'snapshot', view });
    });
    on<EntryView>('entry', (entry, version) => dispatch({ type: 'entry', entry, version }));
    on<TournamentSettings>('settings', (settings, version) => dispatch({ type: 'settings', settings, version }));
    on<StatusView>('status', (status, version) => dispatch({ type: 'status', status, version }));
    on<Pairing[]>('pairing', (games, version) => dispatch({ type: 'pairing', games, version }));
    on<Pairing>('gameStarted', (game, version) => dispatch({ type: 'gameStarted', game, version }));
    on<Pairing>('result', (game, version) => dispatch({ type: 'result', game, version }));
    on<Standings>('standings', (standings, version) => dispatch({ type: 'standings', standings, version }));
    on<SlotRequest[]>('requests', (requests, version) => dispatch({ type: 'requests', requests, version }));
    on<Filler[]>('fillers', (fillers, version) => dispatch({ type: 'fillers', fillers, version }));
    on<Candidate[]>('candidates', (candidates, version) => dispatch({ type: 'candidates', candidates, version }));
    on<PauseState>('pause', (state, version) => dispatch({ type: 'pause', state, version }));
    on<string>('deleted', () => {
      dispatch({ type: 'deleted' });
      source.close();
    });
    source.onerror = () => {
      if (source.readyState === EventSource.CLOSED) {
        dispatch({ type: 'error', message: seen ? LOST() : NOT_VISIBLE() });
        if (seen) {
          reloadWhenServerBack();
        }
      }
    };
    return () => source.close();
  }, [id]);
  return state;
}

/**
 * The running games of a variant that the viewer may see, strongest first by the site's ranking (F49), while
 * `variant` is set; null until the first list. Opened with the tab's viewer id, so that it counts as one of its
 * streams (ADR 0025); `EventSource` reconnects by itself.
 */
export function useStrongestStream(variant: Variant | null): StrongGame[] | null {
  const [games, setGames] = useState<StrongGame[] | null>(null);
  useEffect(() => {
    setGames(null);
    if (!variant) {
      return undefined;
    }
    const source = new EventSource(`/api/live/strongest?variant=${encodeURIComponent(variant)}&viewer=${viewerId()}`);
    source.addEventListener('games', (event) =>
      setGames((JSON.parse((event as MessageEvent<string>).data) as { games: StrongGame[] }).games),
    );
    return () => source.close();
  }, [variant]);
  return games;
}

/** Follows the running games as boards over SSE, of one tournament or all; `EventSource` reconnects by itself. */
export function useBoardStream(tournament: string | null): BoardStreamState {
  const [state, dispatch] = useReducer(reduceBoards, { boards: new Map(), loaded: false, error: null });
  useEffect(() => {
    const query = tournament ? `?tournament=${encodeURIComponent(tournament)}` : '';
    const source = new EventSource(`/api/boards/events${query}`);
    const on = <T,>(type: string, handle: (data: T) => void) =>
      source.addEventListener(type, (event) => handle(JSON.parse((event as MessageEvent<string>).data) as T));
    let seen = false;
    on<{ boards: BoardView[] }>('snapshot', (data) => {
      seen = true;
      dispatch({ type: 'snapshot', boards: data.boards, at: performance.now() });
    });
    on<BoardView>('board', (board) => dispatch({ type: 'board', board, at: performance.now() }));
    on<{ id: string }>('removed', (data) => dispatch({ type: 'removed', id: data.id }));
    source.onerror = () => {
      if (source.readyState === EventSource.CLOSED) {
        dispatch({ type: 'error', message: seen ? LOST() : FAILED() });
        if (seen) {
          reloadWhenServerBack();
        }
      }
    };
    return () => source.close();
  }, [tournament]);
  return state;
}

/** The online overview (F43) as it is now. */
export const onlineApi = {
  get: () => call<OnlineView>('GET', '/api/online'),
};

/** The online overview over SSE (F43): a snapshot, then the whole overview after each change. */
export function useOnlineStream(): { view: OnlineView | null; receivedAt: number; error: string | null } {
  const [state, setState] = useState<{ view: OnlineView | null; receivedAt: number; error: string | null }>({
    view: null,
    receivedAt: 0,
    error: null,
  });
  useEffect(() => {
    const source = new EventSource('/api/online/events');
    let seen = false;
    const take = (event: Event) => {
      seen = true;
      setState({ view: JSON.parse((event as MessageEvent<string>).data) as OnlineView, receivedAt: Date.now(), error: null });
    };
    source.addEventListener('snapshot', take);
    source.addEventListener('online', take);
    source.onerror = () => {
      if (source.readyState === EventSource.CLOSED) {
        setState((previous) => ({ ...previous, error: seen ? LOST() : FAILED() }));
        if (seen) {
          reloadWhenServerBack();
        }
      }
    };
    return () => source.close();
  }, []);
  return state;
}
