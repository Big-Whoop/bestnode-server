import { describe, expect, it } from 'vitest';
import { cutoffLine, estimateMs, isoToLocal, localToIso, until, updateNotice, when } from './update';
import type { SiteUpdate } from './types';

const time = (iso: string) => iso.slice(11, 16);

const NOW = new Date('2026-12-20T00:50:00Z').getTime();

const update = (change: Partial<SiteUpdate>): SiteUpdate => ({
  id: 'u',
  state: 'scheduled',
  at: '2026-12-20T03:00:00Z',
  reconnectAt: '2026-12-20T03:02:00Z',
  marginMs: 300_000,
  cutoffs: [],
  ...change,
});

describe('scheduled update texts', () => {
  it('counts down to T', () => {
    expect(until('2026-12-20T03:00:00Z', NOW)).toBe('2 h 10 min');
    expect(until('2026-12-20T01:00:00Z', NOW)).toBe('10 min');
    expect(until('2026-12-20T02:50:00Z', NOW)).toBe('2 h');
    expect(until('2026-12-20T00:00:00Z', NOW)).toBe('now');
  });

  it('says the notice for everyone at each state', () => {
    expect(updateNotice(null, NOW)).toBeNull();
    expect(updateNotice(update({}), NOW, time)).toMatch(
      /^Server update (today|tomorrow) at 03:00 \(in 2 h 10 min\)\. Games that would not end before it start afterwards\.$/,
    );
    expect(updateNotice(update({ state: 'updating' }), NOW, time)).toBe('Updating now; back at about 03:02.');
    expect(updateNotice(update({}), new Date('2026-12-20T03:00:30Z').getTime(), time)).toBe(
      'Updating now; back at about 03:02.',
    );
    expect(updateNotice(update({ state: 'done', finishedAt: '2026-12-20T03:01:10Z' }), NOW, time)).toBe('Updated at 03:01.');
    expect(updateNotice(update({ state: 'failed', outcome: 'the new version did not start' }), NOW, time)).toBe(
      'The update failed and was undone: the new version did not start.',
    );
    expect(updateNotice(update({ earlyAccess: true, serverVersion: '0.11.0' }), NOW, time)).toBe(
      'The server updates to 0.11.0 once the running games have ended. No new games start until then.',
    );
  });

  it('names the day of T', () => {
    const day = new Date(NOW);
    const sameDay = new Date(day.getFullYear(), day.getMonth(), day.getDate(), 23, 0).toISOString();
    const nextDay = new Date(day.getFullYear(), day.getMonth(), day.getDate() + 1, 1, 0).toISOString();
    expect(when(sameDay, NOW, time)).toMatch(/^today at /);
    expect(when(nextDay, NOW, time)).toMatch(/^tomorrow at /);
  });

  it("counts Peter's estimate of a time control", () => {
    expect(estimateMs(300_000, 3_000)).toBe(16 * 60_000);
    expect(estimateMs(60_000, 600)).toBe(192_000);
  });

  it('says on the tournament page when its last game before the update starts', () => {
    expect(cutoffLine(null, update({}), NOW, time)).toBeNull();
    expect(cutoffLine('2026-12-20T02:39:00Z', update({}), NOW, time)).toBe(
      'Server update at 03:00: no new game of this tournament starts after 02:39.',
    );
    expect(cutoffLine('2026-12-20T00:39:00Z', update({}), NOW, time)).toBe(
      'No new games until the update at 03:00 (cutoff 00:39).',
    );
    expect(cutoffLine('2026-12-20T02:39:00Z', update({ state: 'updating' }), NOW, time)).toBeNull();
    expect(cutoffLine('2026-12-20T00:39:00Z', update({ earlyAccess: true }), NOW, time)).toBe(
      'No new games until the server has updated.',
    );
  });

  it('turns the form field into an instant and back', () => {
    const iso = localToIso('2026-12-20T03:00');
    expect(iso).not.toBeNull();
    expect(isoToLocal(iso as string)).toBe('2026-12-20T03:00');
    expect(localToIso('')).toBeNull();
  });
});
