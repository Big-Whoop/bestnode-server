import { describe, expect, it } from 'vitest';
import { choosableBooks, emptyForm, ENGINE_JOIN, engineJoinProblems, engineLack, formField, lackLabel, formOf, preset, settingsOf, slotLacks, tablebasesOn } from './tournamentForm';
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
      engineJoin: ['other-users', 'same-client'],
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
      // in the order of the checkboxes (F41)
      engineJoin: ['same-client', 'other-users'],
    });
    expect(settings).not.toHaveProperty('maxEntrants');
    expect(settings).not.toHaveProperty('access');
    expect(settings!.startFens).toHaveLength(1);
    expect(formOf(settings!).seconds).toBe('30');
  });

  it('keeps the DFRC settings of an edited tournament while it stays Chess960 without other positions (F39)', () => {
    const { settings } = settingsOf({ ...emptyForm, name: 'Double', variant: 'chess960', startFens: '' });
    const dfrc = { ...settings!, dfrcPositions: [{ white: 518, black: 312 }], chess960Draw: 'chess960' as const };
    expect(settingsOf(formOf(dfrc)).settings).toMatchObject({ dfrcPositions: [{ white: 518, black: 312 }] });
    const drawn = { ...settings!, chess960Draw: 'dfrc' as const };
    expect(settingsOf(formOf(drawn)).settings?.chess960Draw).toBe('dfrc');
    expect(settingsOf({ ...formOf(drawn), variant: 'standard' }).settings).not.toHaveProperty('chess960Draw');
    expect(settingsOf({ ...formOf(dfrc), startFens: '12' }).settings).not.toHaveProperty('dfrcPositions');
    expect(formOf(settings!)).not.toHaveProperty('dfrc');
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

  it('rates new tournaments and clones, and keeps what an edit stored (F18)', () => {
    const rated = settingsOf({ ...emptyForm, name: 'x' }).settings!;
    expect(rated.rated).toBe(true);
    expect(settingsOf({ ...emptyForm, name: 'x', rated: false }).settings!.rated).toBe(false);
    const before = { ...rated, rated: undefined } satisfies TournamentSettings;
    expect(formOf(before).rated).toBe(false);
    expect(formOf(before, { owner: null }).rated).toBe(true);
    expect(formOf({ ...rated, rated: false }, { owner: null }).rated).toBe(false);
    expect(formOf(rated).rated).toBe(true);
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

describe('tablebases in the tournament form (F16)', () => {
  it('switches on with the pieces the server has, all verdicts and the 50-move rule observed', () => {
    const before = { ...emptyForm, name: 'x', tablebasePieces: '3', tablebaseResults: 'draws' as const, tablebaseIgnore50: true };
    expect(settingsOf(tablebasesOn(before, 5)).settings!.adjudication).toEqual({
      tablebase: { maxPieces: 5, results: 'all', ignore50: false },
    });
  });

  it('is part of the TCEC preset when the server has tables, and of Fishtest never', () => {
    expect(settingsOf(preset({ ...emptyForm, name: 'x' }, 'tcec', 6)).settings!.adjudication!.tablebase).toEqual({
      maxPieces: 6,
      results: 'all',
      ignore50: false,
    });
    expect(settingsOf(preset({ ...emptyForm, name: 'x' }, 'tcec', 0)).settings!.adjudication!.tablebase).toBeUndefined();
    expect(settingsOf(preset({ ...emptyForm, name: 'x' }, 'fishtest', 6)).settings!.adjudication!.tablebase).toBeUndefined();
  });

  it('checks the pieces, maps the field and shows stored rules', () => {
    const { problems } = settingsOf({ ...emptyForm, name: 'x', tablebaseOn: true, tablebasePieces: '8' });
    expect(problems).toEqual({ tablebasePieces: 'between 3 and 7' });
    expect(formField('adjudication.tablebase.maxPieces')).toBe('tablebasePieces');

    const settings = settingsOf({ ...emptyForm, name: 'x', tablebaseOn: true, tablebasePieces: '4', tablebaseResults: 'draws', tablebaseIgnore50: true })
      .settings!;
    const form = formOf(settings);
    expect([form.tablebaseOn, form.tablebasePieces, form.tablebaseResults, form.tablebaseIgnore50]).toEqual([true, '4', 'draws', true]);
  });
});

describe('opening books in the tournament form (F19)', () => {
  const book = { id: 'b1', name: 'UHO', format: 'epd', variant: 'standard', openings: 10, skipped: 0, owner: 'alice', shared: false, uploadedAt: '', mine: true } as const;

  it('sends the book instead of start positions, with its order and plies', () => {
    const { settings, problems } = settingsOf({
      ...emptyForm,
      name: 'Book cup',
      startFens: 'ignored',
      source: 'book',
      book: 'b1',
      bookOrder: 'random',
      bookStart: '4',
      bookPlies: '16',
      positionsPer: 'encounter',
    });

    expect(problems).toEqual({});
    expect(settings).toMatchObject({ startFens: [], chess960Positions: [], openings: { book: 'b1', order: 'random', plies: 16 }, positionsPer: 'encounter' });
    expect(settings!.openings).not.toHaveProperty('start');
    const form = formOf({ ...settings!, openings: { ...settings!.openings!, bookName: 'UHO' } });
    expect([form.source, form.book, form.bookOrder, form.bookPlies, form.positionsPer]).toEqual(['book', 'b1', 'random', '16', 'encounter']);
  });

  it('checks the book fields and maps the server fields', () => {
    const { problems } = settingsOf({ ...emptyForm, name: 'x', source: 'book', bookStart: '0', bookPlies: '101' });

    expect(problems).toEqual({ book: 'choose a book', bookStart: 'a line number from 1', bookPlies: 'between 1 and 100, or empty for the whole line' });
    expect(formField('openings.start')).toBe('bookStart');
    expect(formField('openings')).toBe('book');
  });

  it('reads settings stored before F19 as without a book and per round', () => {
    const form = formOf(settingsOf({ ...emptyForm, name: 'x' }).settings!);
    expect([form.source, form.positionsPer]).toEqual(['positions', 'round']);
    expect(settingsOf({ ...emptyForm, name: 'x' }).settings).not.toHaveProperty('openings');
  });

  it('offers the books of the variant, own ones first', () => {
    const books = [
      { ...book, id: 's', name: 'A shared', mine: false, shared: true },
      { ...book, id: 'c', name: 'Fischer', variant: 'chess960' as const },
      { ...book, id: 'm', name: 'Z mine' },
    ];
    expect(choosableBooks(books, 'standard').map((each) => each.id)).toEqual(['m', 's']);
    expect(choosableBooks(books, 'chess960').map((each) => each.id)).toEqual(['c']);
  });
});

describe('time controls of F35 in the form', () => {
  const stages = {
    initialMs: 7_200_000,
    incrementMs: 0,
    type: 'clock' as const,
    stages: [
      { moves: 40, timeMs: 7_200_000, incrementMs: 0 },
      { moves: null, timeMs: 3_600_000, incrementMs: 15_000 },
    ],
  };
  const stored = settingsOf({ ...emptyForm, name: 'x', seconds: '7200', incrementMs: '0' }).settings!;

  it('reads stages and odds into the form and sends them back unchanged', () => {
    const form = formOf({ ...stored, timeControl: stages, timeOdds: { 'a/b/c': 200 } });
    expect(form).toMatchObject({ clockType: 'clock', seconds: '7200', firstMoves: '40', stages: [{ moves: '', seconds: '3600', incrementMs: '15000' }] });
    const { settings, problems } = settingsOf(form);
    expect(problems).toEqual({});
    expect(settings!.timeControl).toEqual(stages);
    expect(settings!.timeOdds).toEqual({ 'a/b/c': 200 });
  });

  it('sends base and increment alone without stages, and a time per move from 0.1 s', () => {
    expect(settingsOf({ ...emptyForm, name: 'x' }).settings!.timeControl).toBeUndefined();
    const perMove = { initialMs: 500, incrementMs: 0, type: 'movetime' as const, moveTimeMs: 500 };
    const form = formOf({ ...stored, initialMs: 500, incrementMs: 0, timeControl: perMove });
    expect(form.clockType).toBe('movetime');
    const { settings, problems } = settingsOf(form);
    expect(problems).toEqual({});
    expect(settings!.timeControl).toEqual(perMove);
    expect(settingsOf({ ...form, seconds: '0.05' }).problems.seconds).toMatch(/0.1 and 600/);
  });

  it('names the field of each stage problem', () => {
    const open = { ...emptyForm, name: 'x', stages: [{ moves: '', seconds: '60', incrementMs: '0' }] };
    expect(settingsOf(open).problems.firstMoves).toMatch(/moves are needed/);
    expect(settingsOf({ ...open, firstMoves: '201' }).problems.firstMoves).toMatch(/1 and 200/);
    expect(settingsOf({ ...open, firstMoves: '40', stages: [{ moves: '', seconds: '-1', incrementMs: '0' }] }).problems['stage0.seconds']).toBeDefined();
  });

  it('sends odds once touched, so that an emptied field removes them, and checks their range', () => {
    expect(settingsOf({ ...emptyForm, name: 'x', timeOdds: { 'a/b/c': '' } }).settings!.timeOdds).toEqual({});
    expect(settingsOf({ ...emptyForm, name: 'x', timeOdds: { 'a/b/c': '500' } }).problems['odds.a/b/c']).toMatch(/25 and 400/);
  });

  it('turns a stored clock with stages or a time per move back into base plus increment by sending it', () => {
    const form = formOf({ ...stored, timeControl: stages });
    const { settings } = settingsOf({ ...form, firstMoves: '', stages: [] });
    expect(settings!.timeControl).toEqual({ type: 'clock', stages: [{ moves: null, timeMs: 7_200_000, incrementMs: 0 }], initialMs: 7_200_000, incrementMs: 0 });
  });

  it('checks the clock after odds as the server does', () => {
    const form = { ...emptyForm, name: 'x', seconds: '60', incrementMs: '40000', timeOdds: { 'a/b/c': '200' } };
    expect(settingsOf(form).problems['odds.a/b/c']).toMatch(/increment is over 60 s/);
  });

  it('a clone keeps only the odds of the engine slots it keeps', () => {
    const slots = [{ id: '1', engine: { client: 'me/c', engine: 'e' } }, { id: '2', engine: { client: 'other/c', engine: 'e' } }];
    const form = formOf({ ...stored, slots, timeOdds: { 'me/c/e': 150, 'other/c/e': 200 } }, { owner: 'me' });
    expect(form.timeOdds).toEqual({ 'me/c/e': '150' });
  });
});

describe('tiebreaks in the tournament form (F38)', () => {
  it('sends the format default while none is chosen, so that it follows the format', () => {
    expect(settingsOf({ ...emptyForm, name: 'x' }).settings!.tiebreaks).toEqual(['sonneborn-berger', 'direct-encounter', 'wins']);
    expect(settingsOf({ ...emptyForm, name: 'x', format: 'gauntlet', openSlots: '4' }).settings!.tiebreaks).toEqual(['sonneborn-berger', 'wins']);
    expect(settingsOf({ ...emptyForm, name: 'x', tiebreaks: [] }).settings!.tiebreaks).toEqual([]);
  });

  it('reads a default as the default and keeps a choice, also in a clone', () => {
    const stored = settingsOf({ ...emptyForm, name: 'x' }).settings!;
    expect(formOf(stored).tiebreaks).toBeNull();
    expect(formOf({ ...stored, tiebreaks: undefined }).tiebreaks).toBeNull();
    const chosen = { ...stored, tiebreaks: ['buchholz', 'wins'] };
    expect(formOf(chosen).tiebreaks).toEqual(['buchholz', 'wins']);
    expect(formOf(chosen, { owner: 'alice' }).tiebreaks).toEqual(['buchholz', 'wins']);
  });

  it("keeps the owner's engines out by default and checks engine slots against the choice (F41)", () => {
    expect(emptyForm.engineJoin).toEqual(['other-users']);
    const pc = (engine: string) => ({ engine: { client: 'alice/pc', engine } });
    const laptop = { engine: { client: 'alice/laptop', engine: 'sf' } };
    expect(engineJoinProblems({ ...emptyForm, engineJoin: [] })).toEqual({ engineJoin: 'choose whose engines join' });
    expect(engineJoinProblems({ ...emptyForm, slots: [pc('sf')] }).engineJoin).toContain('kept out');
    expect(engineJoinProblems({ ...emptyForm, engineJoin: ['same-client', 'other-users'], slots: [pc('sf'), pc('lc0')] })).toEqual({});
    expect(engineJoinProblems({ ...emptyForm, engineJoin: ['same-client', 'other-users'], slots: [pc('sf'), laptop] }).engineJoin).toContain('only one client');
    expect(engineJoinProblems({ ...emptyForm, engineJoin: ['other-clients', 'other-users'], slots: [pc('sf'), laptop] })).toEqual({});
    expect(engineJoinProblems({ ...emptyForm, engineJoin: ['other-clients', 'other-users'], slots: [pc('sf'), pc('lc0')] }).engineJoin).toContain('one engine per client');
    expect(engineJoinProblems({ ...emptyForm, engineJoin: ['same-client'], openSlots: '2', slots: [pc('sf'), { user: 'bob' }] })).toEqual({
      openSlots: 'only your own engines play: no open slots',
      slots: 'only your own engines play: no invited users',
    });
    // settings stored before F41 let everyone in, and the form keeps that
    const { settings } = settingsOf({ ...emptyForm, name: 'Old' });
    const { engineJoin, ...old } = settings!;
    expect(engineJoin).toEqual(['other-users']);
    expect(formOf(old).engineJoin).toEqual([...ENGINE_JOIN]);
  });
});
