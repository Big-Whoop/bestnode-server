import { describe, expect, it } from 'vitest';
import type { Closure } from './types';
import { closureLines, stateClass, stateLabel, typedName } from './users';

const nothing: Closure = {
  tournaments: { entriesBeforeStart: 0, entriesRunning: 0, gamesRunning: 0, ownedUnstarted: 0, ownedRunning: 0, ownedOver: 0, series: 0 },
  books: { deleted: 0, kept: 0 },
  clients: 0,
};

describe('users', () => {
  it('names every state with a named palette colour', () => {
    expect(stateLabel('setting-up')).toBe('Setting up');
    expect(stateClass('blocked')).toContain('text-danger');
    expect(stateClass('active')).toContain('text-success');
    expect(stateClass('closed')).toContain('text-muted-foreground');
  });

  it('says only what applies, and always that the account goes', () => {
    expect(closureLines(nothing)).toHaveLength(1);
    const lines = closureLines({
      tournaments: { ...nothing.tournaments, entriesRunning: 2, gamesRunning: 1, ownedUnstarted: 1, ownedRunning: 1, series: 1 },
      books: { deleted: 2, kept: 1 },
      clients: 1,
    });
    expect(lines[0]).toBe('2 entries in running tournaments are withdrawn; 1 game playing now is lost');
    expect(lines).toContain('1 tournament of yours that has not started is deleted');
    expect(lines).toContain('1 running tournament of yours plays on without an owner');
    expect(lines).toContain('1 series of yours ends');
    expect(lines).toContain('1 client is deleted and disconnected');
    expect(lines).toContain('2 opening books are deleted');
    expect(lines).toContain('1 opening book stays for the admins, as others use it');
  });

  it('checks the typed username', () => {
    expect(typedName(' Peter ', 'peter')).toBe(true);
    expect(typedName('pete', 'peter')).toBe(false);
  });
});
