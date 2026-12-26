import { describe, expect, it } from 'vitest';
import { isoToLocal, localToIso, until, updateNotice, when } from './update';
import type { SiteUpdate, SiteUpdateView } from './types';

const time = (iso: string) => iso.slice(11, 16);

const NOW = new Date('2026-12-20T00:50:00Z').getTime();

const update = (change: Partial<SiteUpdate>): SiteUpdateView => ({
  update: {
    id: 'u',
    state: 'scheduled',
    at: '2026-12-20T03:00:00Z',
    reconnectAt: '2026-12-20T03:00:30Z',
    waitingGames: 0,
    ...change,
  },
});

describe('scheduled update texts', () => {
  it('counts down to T', () => {
    expect(until('2026-12-20T03:00:00Z', NOW)).toBe('2 h 10 min');
    expect(until('2026-12-20T01:00:00Z', NOW)).toBe('10 min');
    expect(until('2026-12-20T02:50:00Z', NOW)).toBe('2 h');
    expect(until('2026-12-20T00:00:00Z', NOW)).toBe('now');
  });

  it('says the notice for everyone at each state', () => {
    const hold = 'Short pause for an update. All games go on in a few minutes, with the same clocks.';
    const due = new Date('2026-12-20T03:00:30Z').getTime();
    expect(updateNotice(null, NOW)).toBeNull();
    expect(updateNotice({ update: null, hold: null }, NOW)).toBeNull();
    expect(updateNotice(update({}), NOW, time)).toMatch(
      /^Update (today|tomorrow) at 03:00: all games pause for a few minutes\.$/,
    );
    expect(updateNotice(update({}), due, time)).toBe(hold);
    expect(updateNotice(update({ waitingGames: 2 }), due, time)).toBe('An update waits for 2 running games of older clients.');
    expect(updateNotice(update({ state: 'updating' }), NOW, time)).toBe(hold);
    expect(updateNotice(update({ state: 'done', finishedAt: '2026-12-20T03:01:10Z' }), NOW, time)).toBe('Updated at 03:01.');
    expect(updateNotice(update({ state: 'failed', outcome: 'the new version did not start' }), NOW, time)).toBe(
      'The update failed and was undone: the new version did not start.',
    );
  });

  it('says that games are held for an update of the machine, which has none of its own', () => {
    expect(updateNotice({ update: null, hold: { since: '2026-12-20T00:49:00Z', reached: false, held: 3 } }, NOW)).toMatch(
      /^Short pause for an update\./,
    );
  });

  it('names the day of T', () => {
    const day = new Date(NOW);
    const sameDay = new Date(day.getFullYear(), day.getMonth(), day.getDate(), 23, 0).toISOString();
    const nextDay = new Date(day.getFullYear(), day.getMonth(), day.getDate() + 1, 1, 0).toISOString();
    expect(when(sameDay, NOW, time)).toMatch(/^today at /);
    expect(when(nextDay, NOW, time)).toMatch(/^tomorrow at /);
  });

  it('turns the form field into an instant and back', () => {
    const iso = localToIso('2026-12-20T03:00');
    expect(iso).not.toBeNull();
    expect(isoToLocal(iso as string)).toBe('2026-12-20T03:00');
    expect(localToIso('')).toBeNull();
  });
});
