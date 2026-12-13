import { describe, expect, it } from 'vitest';
import { emptyForm, formField, formOf, settingsOf } from './tournamentForm';
import type { TournamentSettings } from './types';

describe('tournament form', () => {
  it('turns the fields into settings', () => {
    const { settings, problems } = settingsOf({
      ...emptyForm,
      name: ' Cup ',
      seconds: '30',
      incrementMs: '0',
      multiPv: '3',
      visibility: 'participants',
      slots: [{ id: 's1', engine: { client: 'alice/box', engine: 'sf' } }, { user: ' bob ' }, { user: '' }],
      openSlots: '2',
      startFens: '\nrnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1\n',
    });
    expect(problems).toEqual({});
    expect(settings).toMatchObject({
      name: 'Cup',
      initialMs: 30_000,
      incrementMs: 0,
      multiPv: 3,
      visibility: 'participants',
      slots: [{ id: 's1', engine: { client: 'alice/box', engine: 'sf' } }, { user: 'bob' }],
      openSlots: 2,
    });
    expect(settings).not.toHaveProperty('maxEntrants');
    expect(settings).not.toHaveProperty('access');
    expect(settings!.startFens).toHaveLength(1);
    expect(formOf(settings!).seconds).toBe('30');
  });

  it('names every field that is out of range', () => {
    const { settings, problems } = settingsOf({
      ...emptyForm,
      seconds: '0',
      incrementMs: '60001',
      multiPv: '9',
      openSlots: '-1',
      startFens: 'not a fen',
    });
    expect(settings).toBeUndefined();
    expect(Object.keys(problems).sort()).toEqual(['incrementMs', 'multiPv', 'name', 'openSlots', 'seconds', 'startFens'].sort());
  });

  it('keeps the total of slots within 64', () => {
    const slots = Array.from({ length: 60 }, (_, index) => ({ user: `u${index}` }));
    expect(settingsOf({ ...emptyForm, name: 'x', slots, openSlots: '5' }).problems.openSlots).toMatch(/at most 64/);
    expect(settingsOf({ ...emptyForm, name: 'x', slots, openSlots: '4' }).problems).toEqual({});
  });

  it('clones the users and only the owner own engines, as new slots', () => {
    const settings = {
      ...settingsOf({ ...emptyForm, name: 'x' }).settings!,
      slots: [
        { id: 'a', engine: { client: 'alice/box', engine: 'sf' } },
        { id: 'b', engine: { client: 'bob/pc', engine: 'lc0' } },
        { id: 'c', user: 'carol' },
      ],
    } satisfies TournamentSettings;
    expect(formOf(settings, { owner: 'alice' }).slots).toEqual([{ engine: { client: 'alice/box', engine: 'sf' } }, { user: 'carol' }]);
    expect(formOf(settings).slots).toHaveLength(3);
  });

  it('maps server fields', () => {
    expect(formField('initialMs')).toBe('seconds');
    expect(formField('incrementMs')).toBe('incrementMs');
    expect(formField('slots')).toBe('slots');
    expect(formField('name')).toBe('name');
    expect(formField(null)).toBeNull();
  });
});
