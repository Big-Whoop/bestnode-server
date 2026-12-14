import { describe, expect, it } from 'vitest';
import {
  NO_LIMIT,
  engineDetailsText,
  loadTitle,
  memoryText,
  entryParallelShort,
  entryParallelText,
  gamesRunning,
  loadBadge,
  maxParallelText,
  PARALLEL_CHOICES,
  parallelChoices,
  parallelChoiceText,
  roundByRoundHint,
} from './parallel';
import { emptyForm, formOf } from './tournamentForm';
import type { Pairing, TournamentSettings } from './types';

const game = (white: string, black: string, status: Pairing['status']): Pairing =>
  ({ round: 1, board: 1, game: 1, white, black, status }) as Pairing;

describe('parallel games (F20)', () => {
  it('names the setting, settings from before F20 as one game at a time', () => {
    expect(maxParallelText({})).toBe('One game per engine at a time');
    expect(maxParallelText({ maxParallel: 1 })).toBe('One game per engine at a time');
    expect(maxParallelText({ maxParallel: NO_LIMIT })).toBe("Games per engine at once: as the engines' owners allow");
    expect(maxParallelText({ maxParallel: 6 })).toBe('At most 6 games per engine at once');
    expect(parallelChoiceText(NO_LIMIT)).toBe("No limit (the engines' owners decide)");
  });

  it('hints round by round only when engines may play in parallel', () => {
    expect(roundByRoundHint('round-by-round', NO_LIMIT)).toContain('one encounter');
    expect(roundByRoundHint('round-by-round', 1)).toBeNull();
    expect(roundByRoundHint('available-opponents', 6)).toBeNull();
  });

  it('counts the running games of an entrant and says them with its cap', () => {
    const games = [game('a/x', 'b/x', 'playing'), game('c/x', 'a/x', 'playing'), game('a/x', 'd/x', 'pending')];
    expect(gamesRunning(games, 'a/x')).toBe(2);
    expect(entryParallelText({ maxParallel: 4 }, 2)).toBe('2 games running · up to 4 at once');
    expect(entryParallelText({ maxParallel: 1 }, 1)).toBe('');
    expect(entryParallelText(null, 0)).toBe('');
    expect(entryParallelShort({ maxParallel: 24 }, 5)).toBe('5/24 games');
    expect(entryParallelShort({ maxParallel: 1 }, 1)).toBe('');
    expect(entryParallelShort(null, 0)).toBe('');
  });

  it('describes an engine by its measured footprint (F22)', () => {
    expect(engineDetailsText({ footprint: { threads: 1, memoryMb: 290 } })).toBe('1 thread · 290 MB per game');
    expect(engineDetailsText({ footprint: { threads: 4, memoryMb: 4300 } })).toBe('4 threads · 4.2 GB per game');
    expect(engineDetailsText({})).toBe('');
    expect(memoryText(1024)).toBe('1.0 GB');
    expect(loadTitle(3, true)).toBe("3 games run at once on this engine's machine (this one included).");
  });

  it('shows a load badge only above 1: the load now while running, the peak after', () => {
    const load = { now: { white: 1, black: 3 }, peak: { white: 2, black: 4 } };
    expect(loadBadge({ status: 'running', load }, 'white')).toBeNull();
    expect(loadBadge({ status: 'running', load }, 'black')).toBe(3);
    expect(loadBadge({ status: 'finished', load }, 'white')).toBe(2);
    expect(loadBadge({ status: 'finished', load: null }, 'white')).toBeNull();
  });

  it('defaults new tournaments to no limit and reads old settings as one game at a time', () => {
    expect(emptyForm.maxParallel).toBe(NO_LIMIT);
    const old = { name: 'old', format: 'round-robin', initialMs: 60000, incrementMs: 0, multiPv: 1, ponder: false,
      visibility: 'public', slots: [], openSlots: 0, startFens: [] } as TournamentSettings;
    expect(formOf(old).maxParallel).toBe(1);
    expect(formOf({ ...old, maxParallel: 6 }).maxParallel).toBe(6);
  });

  it('keeps a value set through the API among the choices', () => {
    expect(parallelChoices(5)).toContain(5);
    expect(parallelChoices(4)).toEqual(PARALLEL_CHOICES);
    expect(parallelChoices(undefined)).toEqual(PARALLEL_CHOICES);
  });
});
