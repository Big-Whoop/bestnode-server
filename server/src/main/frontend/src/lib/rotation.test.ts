import { describe, expect, it } from 'vitest';
import { comesNext, eligible, moved, noteInWords, openWithEntries, playsFirst, rotationFormOf, rotationRequestOf, rotationRule, withMember } from './rotation';
import type { RotationView, SeriesOccurrence, SeriesView } from './types';

const rotation: RotationView = {
  id: 'r1',
  name: 'Forever Mix',
  owner: 'root',
  state: 'active',
  members: [
    { seriesId: 'a', name: '960 Forever', active: true },
    { seriesId: 'b', name: 'Swiss Forever', active: false },
  ],
  next: 'a',
  breakMinutes: 2,
  passOverMinutes: null,
  opensBeforeMinutes: 5,
  running: [],
  open: [],
  occurrences: [],
};

const series = (id: string, change: Partial<SeriesView> = {}): SeriesView =>
  ({ id, name: id, owner: 'root', state: 'paused', rule: { days: [], times: [], zone: 'UTC', backToBack: true }, occurrences: [], ...change }) as unknown as SeriesView;

const open = (seriesId: string, entries: number, passedOver = false) => ({ id: seriesId, name: `${seriesId} #1`, seriesId, entries, passedOver });

describe('rotation', () => {
  it('sends what the form of a stored rotation holds', () => {
    expect(rotationRequestOf(rotationFormOf(rotation))).toEqual({
      name: 'Forever Mix',
      members: [
        { seriesId: 'a', active: true },
        { seriesId: 'b', active: false },
      ],
      startWith: null,
      firstStart: null,
      firstAfter: null,
      breakMinutes: 2,
      passOverMinutes: null,
      opensBeforeMinutes: 5,
    });
  });

  it('passes over after 10 minutes unless told otherwise', () => {
    const form = rotationFormOf(null);
    expect(rotationRequestOf(form)).toMatchObject({ passOverMinutes: 10, opensBeforeMinutes: 5, breakMinutes: 0, firstStart: null });
    expect(rotationRequestOf({ ...form, passOver: false }).passOverMinutes).toBeNull();
    // never "never" for a slip of the keyboard: the server names the range
    expect(rotationRequestOf({ ...form, passOverMinutes: '1o' }).passOverMinutes).toBe(-1);
  });

  it('keeps a first start only while it is ahead', () => {
    const now = Date.parse('2026-12-26T06:00:00Z');
    expect(rotationRequestOf(rotationFormOf({ ...rotation, firstStart: '2026-12-26T20:00:00Z' }, now)).firstStart).toBe('2026-12-26T20:00:00.000Z');
    expect(rotationRequestOf(rotationFormOf({ ...rotation, firstStart: '2026-12-25T20:00:00Z' }, now)).firstStart).toBeNull();
  });

  it('moves a series up and down, not beyond the ends', () => {
    expect(moved(['a', 'b', 'c'], 2, -1)).toEqual(['a', 'c', 'b']);
    expect(moved(['a', 'b', 'c'], 0, 1)).toEqual(['b', 'a', 'c']);
    expect(moved(['a', 'b'], 0, -1)).toEqual(['a', 'b']);
  });

  it('switches one series and keeps the rest', () => {
    expect(withMember(rotation, 'b', true).members.map((each) => each.active)).toEqual([true, true]);
    expect(withMember(rotation, 'b', true)).toMatchObject({ breakMinutes: 2, passOverMinutes: null });
  });

  it('offers the back-to-back series of the owner that are free', () => {
    const all = [
      series('mine'),
      series('ended', { state: 'ended' }),
      series('other', { owner: 'alice' }),
      series('daily', { rule: { days: ['mon'], times: ['20:00'], zone: 'UTC' } }),
      series('taken', { rotation: { id: 'r2', name: 'Else' } }),
      series('here', { rotation: { id: 'r1', name: 'Forever Mix' } }),
    ];
    expect(eligible(all, 'root', 'r1').map((each) => each.id)).toEqual(['mine', 'here']);
  });

  it('knows what comes next and what is played first', () => {
    expect(comesNext(rotation)).toBe('a');
    expect(comesNext({ ...rotation, open: [open('c', 0, true), open('b', 1)] })).toBe('b');
    expect(playsFirst({ ...rotation, open: [open('b', 1)] }, 'a')).toBe('b #1');
    expect(playsFirst({ ...rotation, open: [open('b', 0)] }, 'a')).toBeNull();
    expect(playsFirst({ ...rotation, open: [open('b', 1)] }, 'b')).toBeNull();
  });

  it('names the open tournaments that keep their turn when a rotation is made', () => {
    const at = (name: string, status: SeriesOccurrence['status'], entries: number): SeriesOccurrence => ({ due: '', state: 'opened', name, status, entries });
    const all = [series('a', { occurrences: [at('a #2', 'registering', 1), at('a #1', 'running', 2)] }), series('b', { occurrences: [at('b #1', 'registering', 0)] })];
    expect(openWithEntries(all, [{ seriesId: 'a' }, { seriesId: 'b' }])).toEqual(['a #2']);
    expect(openWithEntries(all, [{ seriesId: 'b' }])).toEqual([]);
  });

  it('puts the rule and the note in words', () => {
    expect(rotationRule(rotation)).toBe('2 min break between tournaments · waits for one that cannot start');
    expect(rotationRule({ breakMinutes: 0, passOverMinutes: 10 })).toBe('No break between tournaments · one that cannot start is passed over after 10 min');
    expect(noteInWords('the rotation was changed')).toBe('The rotation was changed');
    expect(noteInWords('not enough entries')).toBe('not enough entries');
  });
});
