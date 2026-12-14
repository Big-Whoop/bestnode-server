import { describe, expect, it } from 'vitest';
import { pauseChoices, pauseLine, pauseWord, waitingLines } from './pause';
import type { PauseView } from './types';

const time = () => '03:12';

const pause = (change: Partial<PauseView>): PauseView => ({
  mode: 'freeze',
  scope: 'tournament',
  since: '2026-12-14T02:12:00Z',
  by: 'peter',
  reached: true,
  running: 0,
  held: 2,
  heldGames: ['1.1.1', '1.1.2'],
  ...change,
});

describe('pause texts', () => {
  it('says how far a pause has taken effect', () => {
    expect(pauseLine(pause({}), time)).toBe(
      'This tournament is paused after current moves, set by peter at 03:12: 2 games held, their clocks stand still and the engines stay loaded.',
    );
    expect(pauseLine(pause({ reached: false, running: 1, held: 1 }), time)).toBe(
      'This tournament is pausing after current moves, set by peter at 03:12: 1 game still to finish the move under way, 1 game held.',
    );
    expect(pauseLine(pause({ mode: 'drain', reached: false, running: 3, held: 0 }), time)).toBe(
      'This tournament is pausing after running games, set by peter at 03:12: 3 games still running; no new game starts.',
    );
    expect(pauseLine(pause({ mode: 'drain', scope: 'site', held: 0 }), time)).toBe(
      'Every tournament is paused after running games, set by peter at 03:12: no game is running and none starts.',
    );
  });

  it('names the badge', () => {
    expect(pauseWord(pause({}))).toBe('Paused');
    expect(pauseWord(pause({ reached: false }))).toBe('Pausing');
  });

  it('names the clients a held game waits for', () => {
    expect(waitingLines([{ label: '1.1.1', clients: ['client-b'] }])).toEqual([
      'Game 1.1.1 waits for client-b to come back; its clocks stand still until then.',
    ]);
    expect(waitingLines([{ label: '2.1.1', clients: [] }])).toEqual(['Game 2.1.1 goes on as soon as both engines are ready.']);
  });

  it('offers the other mode', () => {
    expect(pauseChoices(null)).toEqual(['drain', 'freeze']);
    expect(pauseChoices('drain')).toEqual(['freeze']);
    expect(pauseChoices('freeze')).toEqual(['drain']);
  });
});
