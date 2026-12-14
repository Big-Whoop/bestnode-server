import { describe, expect, it } from 'vitest';
import { ordinal, queueBadge, queueLine, refusalLine, startAction } from './queue';

const running = { id: 't1', name: 'Winter Cup' };

describe('the queue (F33)', () => {
  it('numbers places in English', () => {
    expect([1, 2, 3, 4, 11, 12, 13, 21, 22, 101].map(ordinal)).toEqual([
      '1st', '2nd', '3rd', '4th', '11th', '12th', '13th', '21st', '22nd', '101st',
    ]);
    expect(queueBadge(2)).toBe('Queued (2nd)');
    expect(queueBadge(0)).toBe('');
    expect(queueBadge(undefined)).toBe('');
  });

  it('says when a queued tournament starts, and names a private running one only vaguely', () => {
    expect(queueLine({ position: 1, running })).toBe('Queued: starts by itself when Winter Cup ends.');
    expect(queueLine({ position: 2, running })).toBe(
      'Queued: starts by itself after Winter Cup and the tournament queued before it.',
    );
    expect(queueLine({ position: 3, running })).toBe(
      'Queued: starts by itself after Winter Cup and the 2 tournaments queued before it.',
    );
    expect(queueLine({ position: 1, running: { id: 't1', name: null } })).toBe(
      "Queued: starts by itself when the owner's running tournament ends.",
    );
    expect(queueLine({ position: 0, running })).toBe('Starts by itself when Winter Cup ends, if you queue it.');
    expect(queueLine({ position: 0 })).toBe('');
    expect(queueLine(null)).toBe('');
  });

  it('gives the reason of a refused start from the queue', () => {
    expect(
      refusalLine(
        { position: 0, refusal: { at: '2026-12-15T13:32:00Z', reason: 'a tournament needs at least 2 entries to start' } },
        () => '14:32',
      ),
    ).toBe('Could not start by itself at 14:32: a tournament needs at least 2 entries to start. Start it or queue it again.');
    expect(refusalLine({ position: 0 })).toBe('');
  });

  it('offers Queue to an owner who runs another, Start to admins, and Leave queue while queued', () => {
    expect(startAction(null, false)).toBe('start');
    expect(startAction({ position: 0, running }, false)).toBe('queue');
    expect(startAction({ position: 0, running }, true)).toBe('start');
    expect(startAction({ position: 1, running }, false)).toBe('unqueue');
    expect(startAction({ position: 1, running }, true)).toBe('unqueue');
    expect(startAction({ position: 0, refusal: { at: 'x', reason: 'y' } }, false)).toBe('start');
  });
});
