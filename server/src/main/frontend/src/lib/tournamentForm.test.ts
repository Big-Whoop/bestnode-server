import { describe, expect, it } from 'vitest';
import { emptyForm, formField, formOf, settingsOf } from './tournamentForm';

describe('tournament form', () => {
  it('turns the fields into settings', () => {
    const { settings, problems } = settingsOf({
      ...emptyForm,
      name: ' Cup ',
      minutes: '0.5',
      incrementSeconds: '0',
      multiPv: '3',
      access: 'closed',
      allowedClients: ['a'],
      startFens: '\nrnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1\n',
    });
    expect(problems).toEqual({});
    expect(settings).toMatchObject({
      name: 'Cup',
      initialMs: 30_000,
      incrementMs: 0,
      multiPv: 3,
      allowedClients: ['a'],
      maxEntrants: null,
      absentTimeoutMs: 600_000,
      overtimeMs: 0,
    });
    expect(settings!.startFens).toHaveLength(1);
    expect(formOf(settings!).minutes).toBe('0.5');
  });

  it('names every field that is out of range', () => {
    const { settings, problems } = settingsOf({
      ...emptyForm,
      minutes: '0',
      incrementSeconds: '61',
      multiPv: '9',
      maxEntrants: '1',
      absentMinutes: '0.5',
      overtimeHours: '169',
      startFens: 'not a fen',
    });
    expect(settings).toBeUndefined();
    expect(Object.keys(problems).sort()).toEqual(
      ['absentMinutes', 'incrementSeconds', 'maxEntrants', 'minutes', 'multiPv', 'name', 'overtimeHours', 'startFens'].sort(),
    );
  });

  it('drops the allowed clients of an open tournament and maps server fields', () => {
    expect(settingsOf({ ...emptyForm, name: 'x', allowedClients: ['a'] }).settings!.allowedClients).toEqual([]);
    expect(formField('initialMs')).toBe('minutes');
    expect(formField('overtimeMs')).toBe('overtimeHours');
    expect(formField('name')).toBe('name');
    expect(formField(null)).toBeNull();
  });
});
