import { describe, expect, it } from 'vitest';
import { summaryOf, gameCount, roundCount, sectionOf, swissDefaultText } from './formSections';
import { defaultSwissRounds, scheduleText, swissRounds, totalGames } from './schedule';
import { swissCells, swissRoundsNote } from './swiss';
import { defaultTiebreaks } from './tiebreaks';
import { emptyForm, formField, formOf, settingsOf, type TournamentForm } from './tournamentForm';
import { progressOf } from './tournamentState';
import type { Pairing, TournamentSettings } from './types';

const form = (change: Partial<TournamentForm>): TournamentForm => ({ ...emptyForm, name: 'Swiss', format: 'swiss', ...change });
const game = (round: number, board: number, white: string, black: string | null, status: Pairing['status'], outcome?: Pairing['outcome'], number = 1): Pairing => ({
  round,
  board,
  game: number,
  white,
  black,
  status,
  outcome: outcome ?? null,
});

describe('Swiss rounds (F36)', () => {
  it('default to ceil(log2 n) + 2, at most one fewer than the entries', () => {
    expect(defaultSwissRounds(8)).toBe(5);
    expect(defaultSwissRounds(9)).toBe(6);
    expect(swissRounds({ swiss: { rounds: null } }, 8)).toBe(5);
    expect(swissRounds({ swiss: { rounds: 7 } }, 5)).toBe(4);
    expect(swissRounds({ swiss: { rounds: 3 } }, 20)).toBe(3);
  });

  it('read "Swiss · 7 rounds · 2 games" and count the games without byes', () => {
    expect(scheduleText({ format: 'swiss', gamesPerEncounter: 2, swiss: { rounds: 7 } }, [], 16)).toBe('Swiss · 7 rounds · 2 games');
    expect(scheduleText({ format: 'swiss', swiss: { rounds: null } }, [], 8)).toBe('Swiss · 5 rounds');
    expect(scheduleText({ format: 'swiss', swiss: { rounds: null } })).toBe('Swiss');
    expect(totalGames({ format: 'swiss', gamesPerEncounter: 2, swiss: { rounds: 4 } }, 9, 0)).toBe(4 * 4 * 2);
  });

  it('note fewer rounds than asked', () => {
    expect(swissRoundsNote(7, 5, 4)).toBe('7 rounds asked, 5 entries: 4 rounds');
    expect(swissRoundsNote(4, 9, 4)).toBeNull();
    expect(swissRoundsNote(null, 5, 4)).toBeNull();
  });

  it('break ties by Buchholz cut 1, Buchholz, Sonneborn-Berger, direct encounter and wins by default', () => {
    expect(defaultTiebreaks('swiss')).toEqual(['buchholz-cut-1', 'buchholz', 'sonneborn-berger', 'direct-encounter', 'wins']);
  });
});

describe('the round-by-round table (F36)', () => {
  const seeds: Record<string, number> = { a: 1, b: 2, c: 3, d: 4, e: 5 };
  it('shows result, seed and colour, and the points after each round', () => {
    const games = [
      game(1, 1, 'a', 'd', 'played', '1-0'),
      game(1, 2, 'c', 'b', 'played', '1/2-1/2'),
      game(1, 3, 'e', null, 'bye'),
      game(2, 1, 'e', 'a', 'played', '1-0'),
      game(2, 2, 'b', 'd', 'playing'),
    ];
    expect(swissCells(games, 'a', (id) => seeds[id]).map(({ text, score }) => [text, score])).toEqual([
      ['+4w', '(1)'],
      ['−5b', '(1)'],
    ]);
    expect(swissCells(games, 'e', (id) => seeds[id]).map(({ text, score, opponent }) => [text, score, opponent])).toEqual([
      ['+ bye', '(1)', null],
      ['+1w', '(2)', 'a'],
    ]);
    const running = swissCells(games, 'b', (id) => seeds[id]);
    expect(running.map(({ text, score, open }) => [text, score, open])).toEqual([
      ['=3b', '(½)', false],
      ['4w', null, true],
    ]);
  });

  it('scores only the first bye, as the server does, and a double forfeit as lost', () => {
    const games = [game(1, 2, 'e', null, 'bye'), game(2, 1, 'e', 'a', 'played', '1-0'), game(3, 2, 'e', null, 'bye'), game(4, 1, 'e', 'b', 'forfeit', '0-0')];
    expect(swissCells(games, 'e', (id) => seeds[id]).map(({ text, score }) => [text, score])).toEqual([
      ['+ bye', '(1)'],
      ['+1w', '(2)'],
      ['0 bye', '(2)'],
      ['−2w', '(2)'],
    ]);
  });

  it('scores an encounter of two games as a whole', () => {
    const games = [game(1, 1, 'a', 'b', 'played', '1-0', 1), game(1, 1, 'b', 'a', 'played', '1/2-1/2', 2)];
    expect(swissCells(games, 'b', (id) => seeds[id])[0]).toMatchObject({ text: '−1b', score: '(½)' });
  });
});

describe('the form of a Swiss (F36)', () => {
  it('sends one cycle, round by round, the seeding and the rounds', () => {
    const { settings, problems } = settingsOf(form({ cycles: '3', roundMode: 'available-opponents', swissRounds: '6', seeding: 'random', openSlots: '8' }));
    expect(problems).toEqual({});
    expect(settings).toMatchObject({ format: 'swiss', cycles: 1, roundMode: 'round-by-round', seeding: 'random', swiss: { rounds: 6 } });
    expect(settingsOf(form({ openSlots: '8' })).settings?.swiss).toEqual({ rounds: null });
    expect(settingsOf({ ...emptyForm, name: 'RR', swissRounds: '6' }).settings).not.toHaveProperty('swiss');
  });

  it('refuses rounds out of range in the Format section', () => {
    expect(settingsOf(form({ swissRounds: '31', openSlots: '8' })).problems.swissRounds).toBe('between 1 and 30, or empty for the default');
    expect(formField('swiss.rounds')).toBe('swissRounds');
    expect(sectionOf('swissRounds')).toBe('format');
    expect(sectionOf('seeding')).toBe('entries');
  });

  it('reads back what was stored', () => {
    const stored = { ...settingsOf(form({ swissRounds: '6', seeding: 'slots', openSlots: '8' })).settings! } as TournamentSettings;
    expect(formOf(stored)).toMatchObject({ format: 'swiss', swissRounds: '6', seeding: 'slots' });
  });

  it('counts its games and rounds and says them in the summary', () => {
    const eight = form({ openSlots: '8', gamesPerEncounter: 2 });
    expect(gameCount(eight)).toBe(5 * 4 * 2);
    expect(roundCount(eight)).toBe(5 * 2);
    expect(swissDefaultText(eight)).toBe('the default, 5 rounds for 8 entries');
    const lines = summaryOf(eight, { books: [], serverPieces: 0, startMode: 'manual' });
    expect(lines.format).toBe('Swiss · 5 rounds · game pairs · standard chess');
    expect(lines.entries).toBe('8 open slots, auto-join, seeded by ranking');
    expect(lines.standings).toBe('Rated · BH-C1, BH, SB, DE, W');
  });
});

describe('the progress of a Swiss (F36)', () => {
  it('shows the rounds not yet paired as grey segments', () => {
    const settings = { format: 'swiss', roundMode: 'round-by-round' } as TournamentSettings;
    const progress = progressOf({ settings, status: 'running', roundsPerCycle: 4, games: [game(1, 1, 'a', 'b', 'played', '1-0'), game(2, 1, 'a', 'c', 'playing')] });
    expect(progress.rounds.map((round) => [round.round, round.completed + round.running + round.pending])).toEqual([
      [1, 1],
      [2, 1],
      [3, 1],
      [4, 1],
    ]);
    expect(progress.released?.round).toBe(2);
  });

  it('counts the games of the rounds not yet paired as pending', () => {
    const settings = { format: 'swiss', roundMode: 'round-by-round' } as TournamentSettings;
    const round = (n: number, status: Pairing['status']) => [game(n, 1, 'a', 'b', status), game(n, 2, 'c', 'd', status), game(n, 3, 'e', 'f', status)];
    const games = [...round(1, 'played'), ...round(2, 'playing'), game(2, 4, 'g', null, 'bye')];
    const progress = progressOf({ settings, status: 'running', roundsPerCycle: 4, games });
    expect(progress.total).toEqual({ completed: 3, failed: 0, running: 3, pending: 6 });
    expect(progress.rounds.map((r) => r.pending)).toEqual([0, 0, 3, 3]);
  });
});
