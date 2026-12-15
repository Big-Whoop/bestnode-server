import { describe, expect, it } from 'vitest';
import templatesText from '../../../../test/resources/tournament-templates.json?raw';
import {
  clockText,
  durationLine,
  gameCount,
  positionKindOf,
  presetOf,
  roundCount,
  sectionOf,
  sectionProblems,
  shownFields,
  startsAtOf,
  summaryOf,
  engineJoinText,
  ownEnginesWords,
  type SummaryContext,
} from './formSections';
import { emptyForm, preset, settingsOf, type TournamentForm } from './tournamentForm';
import { applyTemplate, TEMPLATES, templateOf } from './templates';
import type { BookView } from './types';

const context: SummaryContext = { books: [], serverPieces: 0, startMode: 'manual' };
const form = (change: Partial<TournamentForm>): TournamentForm => ({ ...emptyForm, name: 'Cup', ...change });

describe('form sections (F40)', () => {
  it('says every section in one line', () => {
    const lines = summaryOf(
      form({
        gamesPerEncounter: 2,
        cycles: '2',
        variant: 'chess960',
        slots: [{ engine: { client: 'peter/ryzen', engine: 'sf' } }, { engine: { client: 'peter/ryzen', engine: 'lc0' } }, { user: 'anna' }],
        openSlots: '11',
        autoJoin: true,
        seconds: '180',
        incrementMs: '2000',
        multiPv: '3',
        ponder: true,
        rated: false,
        visibility: 'users',
      }),
      context,
    );
    expect(lines).toEqual({
      format: 'Round robin · 2 cycles · game pairs · Chess960',
      entries: '2 engines, 1 invited, 11 open slots, auto-join',
      clock: '3+2',
      openings: 'Chess960, drawn at the start, all boards of a round the same',
      engines: 'MultiPV 3 · ponder',
      adjudication: 'None',
      standings: 'Not rated · SB, DE, W',
      start: 'When you press Start · signed-in users',
    });
  });

  it('names the adjudication preset, the book and the start', () => {
    const books = [{ id: 'b1', name: 'UHO 2024', variant: 'standard' }] as BookView[];
    const tcec = preset(form({ source: 'book', book: 'b1', bookOrder: 'random', positionsPer: 'encounter' }), 'tcec', 6);
    const lines = summaryOf(tcec, { books, serverPieces: 6, startMode: 'at', startsAt: '2026-12-18T19:00:00Z', moment: () => 'Fri 18 Dec, 20:00' });
    expect(lines.adjudication).toBe('TCEC, tablebases up to 6');
    expect(lines.openings).toBe('UHO 2024, random, each pairing its own');
    expect(lines.start).toBe('Fri 18 Dec, 20:00 · everyone');
    expect(summaryOf(preset(form({}), 'fishtest'), context).adjudication).toBe('Fishtest');
    expect(summaryOf(form({ limitOn: true, maxMoves: '200' }), context).adjudication).toBe('Custom: 200 moves');
    expect(summaryOf(form({}), { ...context, startMode: 'series', seriesRule: 'Every day at 20:00' }).start).toBe('Series: Every day at 20:00 · everyone');
    expect(summaryOf(form({ startFens: '518, 1' , variant: 'chess960' }), context).openings).toBe('2 Chess960 positions, all boards of a round the same');
  });

  it('tells the preset of the rules', () => {
    expect(presetOf(form({}), 0)).toBe('none');
    expect(presetOf(preset(form({}), 'fishtest'), 0)).toBe('fishtest');
    expect(presetOf(preset(form({}), 'tcec', 6), 6)).toBe('tcec');
    expect(presetOf({ ...preset(form({}), 'tcec', 6), drawMoves: '6' }, 6)).toBe('custom');
  });

  it('writes clocks as players say them', () => {
    expect(clockText({ seconds: '180', incrementMs: '2000' })).toBe('3+2');
    expect(clockText({ seconds: '60', incrementMs: '100' })).toBe('1+0.1');
    expect(clockText({ seconds: '90', incrementMs: '0' })).toBe('90 s+0');
  });

  it('counts games and rounds with every slot filled', () => {
    const six = form({ openSlots: '6', gamesPerEncounter: 2 });
    expect(gameCount(six)).toBe(30);
    expect(roundCount(six)).toBe(10);
    expect(roundCount(form({ openSlots: '5' }))).toBe(5);
    const gauntlet = form({ format: 'gauntlet', slots: [{ user: 'a', challenger: true }], openSlots: '4' });
    expect(gameCount(gauntlet)).toBe(4);
    expect(roundCount(gauntlet)).toBe(4);
  });

  it('gives the duration as a lower bound', () => {
    // 5 rounds × (2 × 180 s + 120 × 2 s) = 50 min
    expect(durationLine(form({ openSlots: '6', seconds: '180', incrementMs: '2000' }))).toBe('about 50 min if every round\'s games run at once with open slots filled');
    expect(durationLine(form({}))).toBeNull();
  });

  it('puts every problem into its section', () => {
    expect(sectionOf('seconds')).toBe('clock');
    expect(sectionOf('maxMoves')).toBe('adjudication');
    expect(sectionOf('rule.times')).toBe('start');
    expect(sectionOf('rule')).toBe('start');
    expect(sectionOf('maxParallel')).toBe('engines');
    expect(sectionOf('gamesPerEncounter')).toBe('format');
    expect(sectionOf('followWaitSeconds')).toBe('start');
    expect(sectionOf('settings')).toBeNull();
    expect(sectionOf('name')).toBeNull();
    expect(sectionProblems({ multiPv: 'between 1 and 8', slots: 'no such user: anna', openSlots: 'too many' })).toEqual({
      engines: 'between 1 and 8',
      entries: 'no such user: anna',
    });
  });

  it('shows only the fields that apply', () => {
    expect(shownFields(form({}), 'initial', 0, false)).toEqual({ challenger: false, positionsPer: false, numbers: false, tablebases: false });
    expect(shownFields(form({ format: 'gauntlet', variant: 'chess960' }), 'initial', 6, false)).toEqual({ challenger: true, positionsPer: true, numbers: true, tablebases: true });
    expect(shownFields(form({}), 'fens', 0, true).positionsPer).toBe(true);
  });

  it('knows the kind of start positions', () => {
    expect(positionKindOf(form({}))).toBe('initial');
    expect(positionKindOf(form({ variant: 'chess960', startFens: '518, 4' }))).toBe('numbers');
    expect(positionKindOf(form({ startFens: 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1' }))).toBe('fens');
    expect(positionKindOf(form({ source: 'book' }))).toBe('book');
  });

  it('takes a start time between a minute and 90 days ahead', () => {
    const now = Date.parse('2026-12-15T10:00:00Z');
    expect(startsAtOf('', now).problem).toBe('choose a date and time');
    expect(startsAtOf(new Date(now + 30_000).toISOString(), now).problem).toBe('at least a minute ahead');
    expect(startsAtOf(new Date(now + 91 * 86_400_000).toISOString(), now).problem).toBe('at most 90 days ahead');
    expect(startsAtOf(new Date(now + 3_600_000).toISOString(), now).iso).toBe('2026-12-15T11:00:00.000Z');
  });
});

describe('templates (F40)', () => {
  const mine = form({ name: 'Friday', slots: [{ user: 'anna' }], openSlots: '6', autoJoin: false, visibility: 'users', followWaitSeconds: 10 });

  it('give settings the server takes, for every template', () => {
    for (const { key } of TEMPLATES) {
      const { settings, problems } = settingsOf(applyTemplate(mine, key, 6));
      expect(problems, key).toEqual({});
      expect(settings, key).toBeDefined();
    }
  });

  it('set only what they name', () => {
    const blitz = applyTemplate(mine, 'blitz', 0);
    expect(blitz).toMatchObject({ name: 'Friday', slots: [{ user: 'anna' }], openSlots: '6', autoJoin: false, visibility: 'users', followWaitSeconds: 10 });
    expect(blitz).toMatchObject({ format: 'round-robin', gamesPerEncounter: 2, cycles: '1', roundMode: 'round-by-round', seconds: '180', incrementMs: '2000', rated: true });
    expect(presetOf(blitz, 0)).toBe('fishtest');
    expect(applyTemplate(mine, 'chess960', 0).variant).toBe('chess960');
    expect(applyTemplate(mine, 'gauntlet', 0)).toMatchObject({ format: 'gauntlet', roundMode: 'available-opponents', rated: false });
    const league = applyTemplate(mine, 'league', 6);
    expect(league).toMatchObject({ cycles: '2', seconds: '1800', incrementMs: '3000', tablebaseOn: true, tablebasePieces: '6' });
    expect(applyTemplate(mine, 'league', 0).tablebaseOn).toBe(false);
  });

  it('tell which template the form has until a field it sets changes', () => {
    expect(templateOf(emptyForm, 0)).toBe('blank');
    const blitz = applyTemplate(mine, 'blitz', 0);
    expect(templateOf(blitz, 0)).toBe('blitz');
    expect(templateOf({ ...blitz, name: 'Other', openSlots: '3' }, 0)).toBe('blitz');
    expect(templateOf({ ...blitz, seconds: '120' }, 0)).toBeNull();
  });

  it('offer no template of a format not built yet', () => {
    // the Knockout cup joins with the knockout (F36 part 2)
    expect(TEMPLATES.map(({ name }) => name)).toEqual(['Blank', 'Blitz round robin', 'Chess960 evening', 'Gauntlet', 'Swiss evening', 'TCEC-style league']);
  });
});

describe('the templates the server test creates (F40)', () => {
  it('are what the templates give', () => {
    // TournamentTemplatesTests creates a tournament with each of these; keep both in step
    const stored = JSON.parse(templatesText);
    const base = { ...emptyForm, name: 'Template', openSlots: '4' };
    const now = Object.fromEntries(TEMPLATES.map(({ key }) => [key, settingsOf(applyTemplate(base, key, 0)).settings]));
    expect(JSON.parse(JSON.stringify(now))).toEqual(stored);
  });
});

describe('the clock of F35 in the summary', () => {
  it('writes stages and a time per move', () => {
    expect(clockText({ seconds: '7200', incrementMs: '0', clockType: 'clock', firstMoves: '40', stages: [{ moves: '', seconds: '3600', incrementMs: '15000' }] })).toBe('40/120′, then 60′+15″');
    expect(clockText({ seconds: '5', incrementMs: '0', clockType: 'movetime', firstMoves: '', stages: [] })).toBe('5 s per move');
    expect(clockText({ seconds: '180', incrementMs: '2000' })).toBe('3+2');
  });
});

describe('whose engines auto-join adds (F41)', () => {
  it('names the choice in the summary line and on the tournament page', () => {
    expect(ownEnginesWords(['other-users'])).toBeNull();
    expect(ownEnginesWords(['same-client', 'other-users'])).toBe('auto-join also yours from the same client');
    expect(ownEnginesWords(['other-clients', 'other-users'])).toBe('auto-join also yours from other clients');
    expect(ownEnginesWords(['same-client', 'other-clients', 'other-users'])).toBe('auto-join also yours');
    expect(ownEnginesWords(['same-client'])).toBe('auto-join only yours from the same client');
    expect(engineJoinText(['other-users'])).toBe("other users' only");
    expect(engineJoinText(null)).toBe("the owner's and other users'");
    expect(engineJoinText(['other-clients', 'other-users'])).toBe("the owner's from further clients and other users'");
    expect(engineJoinText(['same-client'])).toBe("only the owner's from clients already in");
  });
});
