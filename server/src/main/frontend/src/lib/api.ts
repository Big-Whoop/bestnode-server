import { useEffect, useReducer, useState } from 'react';
import { initialState, reduce, type GameState } from './gameState';
import { initialTournamentState, reduceTournament, type TournamentState } from './tournamentState';
import type {
  Analysis,
  AwayView,
  ClientView,
  Clocks,
  EntryView,
  Failure,
  GameEnd,
  GameListEntry,
  GameView,
  MoveView,
  Pairing,
  PonderView,
  Standings,
  StatusView,
  TournamentSettings,
  TournamentSummary,
  TournamentView,
} from './types';

/** `GET /api/games` with a status; the list page calls it again every 10 s. */
export async function fetchGames(status: 'running' | 'finished', size = 50): Promise<GameListEntry[]> {
  const response = await fetch(`/api/games?status=${status}&size=${size}`);
  if (!response.ok) {
    throw new Error(`The server answered ${response.status}`);
  }
  return response.json();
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

/** Follows a game over SSE; `EventSource` reconnects by itself and gets a new snapshot. Closes when it ends. */
export function useGameStream(id: string): [GameState, (ply: number | null) => void] {
  const [state, dispatch] = useReducer(reduce, initialState);
  useEffect(() => {
    let ended = false;
    const source = new EventSource(`/api/games/${encodeURIComponent(id)}/events`);
    const on = <T,>(type: string, handle: (data: T) => void) =>
      source.addEventListener(type, (event) => handle(JSON.parse((event as MessageEvent<string>).data) as T));
    on<GameView>('snapshot', (view) => {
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
    on<GameEnd>('gameEnded', (end) => {
      dispatch({ type: 'gameEnded', end, at: performance.now() });
      ended = true;
      source.close();
    });
    source.onerror = () => {
      if (!ended && source.readyState === EventSource.CLOSED) {
        dispatch({ type: 'error', message: 'The connection to the server was lost. Reload the page to try again.' });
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

async function call<T>(method: string, path: string, body?: unknown): Promise<T> {
  const response = await fetch(path, {
    method,
    headers: body === undefined ? undefined : { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!response.ok) {
    let failure: Failure = { status: response.status, reason: `The server answered ${response.status}` };
    try {
      failure = { ...failure, ...((await response.json()) as Partial<Failure>) };
    } catch {
      // No JSON body: keep the status.
    }
    throw new RequestFailed(failure);
  }
  return response.status === 204 ? (undefined as T) : ((await response.json()) as T);
}

export const tournamentsApi = {
  list: () => call<TournamentSummary[]>('GET', '/api/tournaments'),
  get: (id: string) => call<TournamentView>('GET', `/api/tournaments/${encodeURIComponent(id)}`),
  create: (settings: Partial<TournamentSettings>) => call<TournamentView>('POST', '/api/tournaments', settings),
  update: (id: string, settings: Partial<TournamentSettings>) =>
    call<TournamentView>('PUT', `/api/tournaments/${encodeURIComponent(id)}`, settings),
  remove: (id: string) => call<void>('DELETE', `/api/tournaments/${encodeURIComponent(id)}`),
  start: (id: string) => call<TournamentView>('POST', `/api/tournaments/${encodeURIComponent(id)}/start`),
  cancel: (id: string) => call<TournamentView>('POST', `/api/tournaments/${encodeURIComponent(id)}/cancel`),
  enter: (id: string, client: string, engine: string) =>
    call<TournamentView>('POST', `/api/tournaments/${encodeURIComponent(id)}/entries`, { client, engine }),
  leave: (id: string, entry: Pick<EntryView, 'client' | 'engine'>) =>
    call<TournamentView>(
      'DELETE',
      `/api/tournaments/${encodeURIComponent(id)}/entries/${encodeURIComponent(entry.client)}` +
        (entry.engine ? `/${encodeURIComponent(entry.engine)}` : ''),
    ),
  clients: () => call<ClientView[]>('GET', '/api/clients'),
  resume: (id: string, label: string) =>
    call<TournamentView>(
      'POST',
      `/api/tournaments/${encodeURIComponent(id)}/pairings/${encodeURIComponent(label)}/resume`,
    ),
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
    const source = new EventSource(`/api/tournaments/${encodeURIComponent(id)}/events`);
    const on = <T,>(type: string, handle: (data: T, version: number) => void) =>
      source.addEventListener(type, (event) => {
        const message = event as MessageEvent<string>;
        handle(JSON.parse(message.data) as T, Number(message.lastEventId));
      });
    on<TournamentView>('snapshot', (view) => dispatch({ type: 'snapshot', view }));
    on<EntryView>('entry', (entry, version) => dispatch({ type: 'entry', entry, version }));
    on<TournamentSettings>('settings', (settings, version) => dispatch({ type: 'settings', settings, version }));
    on<StatusView>('status', (status, version) => dispatch({ type: 'status', status, version }));
    on<Pairing[]>('pairing', (games, version) => dispatch({ type: 'pairing', games, version }));
    on<Pairing>('gameStarted', (game, version) => dispatch({ type: 'gameStarted', game, version }));
    on<Pairing>('result', (game, version) => dispatch({ type: 'result', game, version }));
    on<Standings>('standings', (standings, version) => dispatch({ type: 'standings', standings, version }));
    on<string>('deleted', () => {
      dispatch({ type: 'deleted' });
      source.close();
    });
    source.onerror = () => {
      if (source.readyState === EventSource.CLOSED) {
        dispatch({ type: 'error', message: 'The connection to the server was lost. Reload the page to try again.' });
      }
    };
    return () => source.close();
  }, [id]);
  return state;
}
