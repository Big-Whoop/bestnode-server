import { describe, expect, it } from 'vitest';
import { crossCell, cycleOf, inverted, roundInCycle, scheduleText, sizeText, totalGames } from './schedule';
import { emptyForm, settingsOf } from './tournamentForm';
import { rounds } from './tournamentState';
import type { Pairing } from './types';

describe('schedule (F17)', () => {
  it('names the schedule, leaving out one game and one cycle', () => {
    expect(scheduleText({ format: 'round-robin' })).toBe('Round robin');
    expect(scheduleText({ format: 'round-robin', gamesPerEncounter: 2, cycles: 3 })).toBe('Double round robin · 3 cycles');
    expect(scheduleText({ format: 'round-robin', gamesPerEncounter: 3 })).toBe('Triple round robin');
    expect(scheduleText({ format: 'round-robin', gamesPerEncounter: 6 })).toBe('Round robin · 6 games');
    expect(scheduleText({ format: 'gauntlet', gamesPerEncounter: 2, cycles: 50 }, ['Stockfish 17'], 5)).toBe(
      'Double gauntlet: Stockfish 17 vs 5 · 50 cycles',
    );
    expect(scheduleText({ format: 'gauntlet' })).toBe('Gauntlet');
  });

  it('counts the games and shows the size of the form', () => {
    expect(totalGames({ format: 'round-robin', gamesPerEncounter: 2, cycles: 10 }, 6, 0)).toBe(300);
    expect(totalGames({ format: 'gauntlet', gamesPerEncounter: 2, cycles: 50 }, 7, 2)).toBe(1000);
    const slots = [{ engine: { client: 'a/pc', engine: 'sf' }, challenger: true }, { user: 'b', challenger: true }, { user: 'c' }];
    expect(sizeText({ format: 'gauntlet', gamesPerEncounter: 2, cycles: 50, slots, openSlots: 4 })).toBe(
      '2 challengers × 5 field · 20 games per cycle · 1,000 games',
    );
    expect(sizeText({ format: 'round-robin', gamesPerEncounter: 1, cycles: 1, slots, openSlots: 3 })).toBe('6 entries · 15 games');
  });

  it('numbers rounds by cycle', () => {
    expect([1, 7, 8, 14, 15].map((round) => cycleOf(round, 7))).toEqual([1, 1, 2, 2, 3]);
    expect([1, 7, 8, 14].map((round) => roundInCycle(round, 7))).toEqual([1, 7, 1, 7]);
    expect(cycleOf(5, 0)).toBe(1);
  });

  it('shows results up to two games, then the score with wins, draws and losses', () => {
    expect(crossCell(['1', '½'])).toEqual({ text: '1 ½' });
    expect(crossCell(['1', '1', '½', '0', '+', '½'])).toEqual({ text: '4/6', detail: '+3 =2 −1' });
    expect(crossCell(['½', '0', '0'])).toEqual({ text: '½/3', detail: '+0 =1 −2' });
    expect(inverted(['1', '½', '0', '+', '−'])).toEqual(['0', '½', '1', '−', '+']);
  });

  it('lists who sits a gauntlet round out', () => {
    const game = (round: number, white: string, black: string) => ({ round, board: 1, game: 1, white, black, status: 'pending' }) as Pairing;
    const list = rounds([game(1, 'C', 'A'), game(2, 'B', 'C'), game(3, 'C', 'D')], ['C', 'A', 'B', 'D']);
    expect(list.map((round) => round.sittingOut)).toEqual([
      ['B', 'D'],
      ['A', 'D'],
      ['A', 'B'],
    ]);
  });

  it('checks cycles and drops challenger marks in a round robin', () => {
    const slots = [{ engine: { client: 'a/pc', engine: 'sf' }, challenger: true }];
    expect(settingsOf({ ...emptyForm, name: 'x', cycles: '0' }).problems.cycles).toBe('between 1 and 100');
    expect(settingsOf({ ...emptyForm, name: 'x', format: 'gauntlet', slots }).problems.slots).toContain('field');
    const gauntlet = settingsOf({ ...emptyForm, name: 'x', format: 'gauntlet', gamesPerEncounter: 2, cycles: '5', slots, openSlots: '3' });
    expect(gauntlet.settings).toMatchObject({ format: 'gauntlet', gamesPerEncounter: 2, cycles: 5, slots: [{ challenger: true }] });
    const roundRobin = settingsOf({ ...emptyForm, name: 'x', slots, openSlots: '3' });
    expect(roundRobin.settings!.slots[0]).not.toHaveProperty('challenger');
  });
});
