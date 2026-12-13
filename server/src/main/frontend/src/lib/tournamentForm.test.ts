import { describe, expect, it } from 'vitest';
import { emptyForm, engineLack, formField, lackLabel, formOf, preset, settingsOf, slotLacks } from './tournamentForm';
import type { ClientView, EngineView, TournamentSettings } from './types';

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

  it('reads Chess960 positions as numbers or as FENs', () => {
    const numbers = settingsOf({ ...emptyForm, name: 'x', variant: 'chess960', startFens: '12, 345\n700' });
    expect(numbers.settings).toMatchObject({ variant: 'chess960', chess960Positions: [12, 345, 700], startFens: [] });
    expect(formOf(numbers.settings!).startFens).toBe('12, 345, 700');
    expect(formOf(numbers.settings!).variant).toBe('chess960');

    const fens = settingsOf({ ...emptyForm, name: 'x', variant: 'chess960', startFens: 'qnrbbnkr/pppppppp/8/8/8/8/PPPPPPPP/QNRBBNKR w HChc - 0 1' });
    expect(fens.settings).toMatchObject({ chess960Positions: [], startFens: ['qnrbbnkr/pppppppp/8/8/8/8/PPPPPPPP/QNRBBNKR w HChc - 0 1'] });

    expect(settingsOf({ ...emptyForm, name: 'x', variant: 'chess960' }).settings).toMatchObject({ chess960Positions: [], startFens: [] });
    expect(settingsOf({ ...emptyForm, name: 'x', variant: 'chess960', startFens: '12, 960' }).problems.startFens).toMatch(/960/);
    expect(settingsOf({ ...emptyForm, name: 'x', startFens: '12' }).problems.startFens).toMatch(/not a FEN/);
    expect(settingsOf({ ...emptyForm, name: 'x', startFens: '4k3/8/8/8/8/8/8/R3K3 w A - 0 1' }).problems.startFens).toMatch(/not a FEN/);
    expect(formField('chess960Positions')).toBe('startFens');
  });

  it('reads settings stored before Chess960 as standard', () => {
    const settings = settingsOf({ ...emptyForm, name: 'x' }).settings!;
    const { variant: _variant, chess960Positions: _positions, ...old } = settings;
    expect(formOf(old as TournamentSettings).variant).toBe('standard');
  });

  it('checks engines as the server does: MultiPV, Ponder and Chess960', () => {
    const plain: EngineView = { name: 'plain', ponder: false };
    const full: EngineView = { name: 'full', multiPvMax: 500, ponder: true, chess960: true };
    const few: EngineView = { name: 'few', multiPvMax: 3, ponder: true, chess960: true };
    expect(engineLack(plain, emptyForm)).toBeNull();
    expect(engineLack(plain, { ...emptyForm, multiPv: '4' })).toBe('the engine has no MultiPV option');
    expect(engineLack(few, { ...emptyForm, multiPv: '4' })).toBe('the engine offers MultiPV up to 3, the tournament needs 4');
    expect(engineLack(few, { ...emptyForm, multiPv: '3' })).toBeNull();
    expect(engineLack(plain, { ...emptyForm, ponder: true })).toBe('the engine has no Ponder option');
    expect(engineLack(plain, { ...emptyForm, variant: 'chess960' })).toContain('UCI_Chess960');
    expect(engineLack(full, { ...emptyForm, multiPv: '8', ponder: true, variant: 'chess960' })).toBeNull();
    expect(lackLabel('the engine has no MultiPV option')).toBe('no MultiPV');
    expect(lackLabel('the engine offers MultiPV up to 3, the tournament needs 4')).toBe('MultiPV up to 3');
    expect(lackLabel('the engine has no Ponder option')).toBe('no Ponder');
    expect(lackLabel(engineLack(plain, { ...emptyForm, variant: 'chess960' })!)).toBe('no Chess960');
    // A MultiPV that is not a number yet is the field's own problem
    expect(engineLack(plain, { ...emptyForm, multiPv: '' })).toBeNull();
  });

  it('names every listed engine that cannot play', () => {
    const clients: ClientView[] = [
      {
        name: 'alice/box',
        connected: true,
        engines: [
          { name: 'sf', multiPvMax: 500, ponder: true },
          { name: 'lc0', ponder: true },
          { name: 'old', ponder: false },
        ],
      },
    ];
    const form = {
      ...emptyForm,
      multiPv: '4',
      slots: [
        { engine: { client: 'alice/box', engine: 'sf' } },
        { engine: { client: 'alice/box', engine: 'lc0' } },
        { engine: { client: 'alice/box', engine: 'old' } },
        { engine: { client: 'alice/away', engine: 'x' } },
        { user: 'bob' },
      ],
    };
    expect([...slotLacks(form, clients).keys()]).toEqual(['alice/box/lc0', 'alice/box/old']);
  });
});

describe('adjudication in the tournament form (F15)', () => {
  it('sends no rules while all are off', () => {
    expect(settingsOf({ ...emptyForm, name: 'x' }).settings!.adjudication).toBeUndefined();
  });

  it('fills the Fishtest preset and sends scores in centipawns', () => {
    const { settings, problems } = settingsOf(preset({ ...emptyForm, name: 'x' }, 'fishtest'));

    expect(problems).toEqual({});
    expect(settings!.adjudication).toEqual({
      draw: { fromMove: 34, moves: 8, withinCp: 20, quietOnly: false },
      win: { moves: 3, atLeastCp: 600, bothAgree: false },
    });
  });

  it('fills the TCEC preset of Season 20', () => {
    expect(settingsOf(preset({ ...emptyForm, name: 'x', limitOn: true }, 'tcec')).settings!.adjudication).toEqual({
      draw: { fromMove: 35, moves: 5, withinCp: 15, quietOnly: true },
    });
  });

  it('starts the win rule switched on by hand with both engines agreeing', () => {
    expect(settingsOf({ ...emptyForm, name: 'x', winOn: true, limitOn: true }).settings!.adjudication).toEqual({
      win: { moves: 3, atLeastCp: 600, bothAgree: true },
      maxMoves: 200,
    });
  });

  it('checks the ranges as the server does and maps its fields', () => {
    const { problems } = settingsOf({
      ...emptyForm,
      name: 'x',
      drawOn: true,
      drawMoves: '0',
      drawWithin: '5.01',
      winOn: true,
      winMargin: '0.99',
      limitOn: true,
      maxMoves: '19',
    });

    expect(problems).toEqual({
      drawMoves: 'between 1 and 100',
      drawWithin: 'between 0.00 and 5.00',
      winMargin: 'between 1.00 and 100.00',
      maxMoves: 'between 20 and 1000',
    });
    expect(formField('adjudication.draw.withinCp')).toBe('drawWithin');
  });

  it('shows stored rules in pawns', () => {
    const settings = settingsOf(preset({ ...emptyForm, name: 'x' }, 'tcec')).settings!;
    const form = formOf(settings);

    expect([form.drawOn, form.drawWithin, form.drawQuietOnly, form.winOn, form.limitOn]).toEqual([true, '0.15', true, false, false]);
  });
});
