import { useEffect, useReducer, useState } from 'react';
import { initialState, reduce, type GameState } from './gameState';
import type { Analysis, Clocks, GameEnd, GameListEntry, GameView, MoveView } from './types';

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
