import { locale, t } from './i18n';
import { scaled, timePerSide } from './clock';
import { MAX_GAMES, clockOf, oddsOf, preset, type TournamentForm } from './tournamentForm';
import { FORMATS, defaultSwissRounds, swissRounds, totalGames } from './schedule';
import { defaultTiebreaks, tiebreakLabels } from './tiebreaks';
import type { BookView, EngineJoin } from './types';

/** The form's sections in order (F40). */
const SECTION_IDS = ['format', 'entries', 'clock', 'openings', 'engines', 'adjudication', 'standings', 'start'] as const;

export type SectionId = (typeof SECTION_IDS)[number];

export const SECTIONS: readonly { id: SectionId; readonly title: string; readonly short: string }[] = SECTION_IDS.map((id) => ({
  id,
  get title() {
    return t(`form.section.${id}`);
  },
  /** The title in the summary's narrow column. */
  get short() {
    return t(`form.sectionShort.${id}`);
  },
}));

/** The section of each form field that can have a problem; the name sits above the sections. */
const FIELD_SECTIONS: Record<string, SectionId> = {
  cycles: 'format',
  gamesPerEncounter: 'format',
  swissRounds: 'format',
  roundMode: 'format',
  seeding: 'entries',
  slots: 'entries',
  openSlots: 'entries',
  engineJoin: 'entries',
  seconds: 'clock',
  incrementMs: 'clock',
  firstMoves: 'clock',
  startFens: 'openings',
  book: 'openings',
  bookStart: 'openings',
  bookPlies: 'openings',
  multiPv: 'engines',
  maxParallel: 'engines',
  drawFromMove: 'adjudication',
  drawMoves: 'adjudication',
  drawWithin: 'adjudication',
  winMoves: 'adjudication',
  winMargin: 'adjudication',
  maxMoves: 'adjudication',
  tablebasePieces: 'adjudication',
  startsAt: 'start',
  followWaitSeconds: 'start',
  rule: 'start',
};

/** The section a form field belongs to; null for the name and for fields the form does not know. */
export function sectionOf(field: string): SectionId | null {
  if (field.startsWith('stage')) {
    return 'clock';
  }
  if (field.startsWith('odds.')) {
    return 'entries';
  }
  if (field.startsWith('rule.') || field === 'opensBeforeMinutes' || field === 'lateStartMinutes') {
    return 'start';
  }
  return FIELD_SECTIONS[field] ?? null;
}

/** The first problem of each section, by section. */
export function sectionProblems(problems: Record<string, string>): Partial<Record<SectionId, string>> {
  const found: Partial<Record<SectionId, string>> = {};
  for (const [field, problem] of Object.entries(problems)) {
    const section = sectionOf(field);
    if (section && !found[section]) {
      found[section] = problem;
    }
  }
  return found;
}

/** Which adjudication preset the rules of a form are: none on, Fishtest's, TCEC's, or anything else. */
export function presetOf(form: TournamentForm, serverPieces: number): 'none' | 'fishtest' | 'tcec' | 'custom' {
  const keys = Object.keys(form).filter((key) => /^(draw|win|limit|maxMoves|tablebase)/.test(key)) as (keyof TournamentForm)[];
  const same = (other: TournamentForm) => keys.every((key) => other[key] === form[key]);
  if (!form.drawOn && !form.winOn && !form.limitOn && !form.tablebaseOn) {
    return 'none';
  }
  if (same(preset(form, 'fishtest', serverPieces))) {
    return 'fishtest';
  }
  return same(preset(form, 'tcec', serverPieces)) ? 'tcec' : 'custom';
}

/** A clock in words: "3+2", "1+0.1", "90 s+0". */
export function clockText(form: Pick<TournamentForm, 'seconds' | 'incrementMs'> & Partial<Pick<TournamentForm, 'clockType' | 'firstMoves' | 'stages'>>): string {
  if (form.clockType === 'movetime') {
    const move = form.seconds.trim() === '' ? NaN : Number(form.seconds);
    return Number.isFinite(move) ? t('form.clock.perMove', { seconds: Number(move.toFixed(3)) }) : '–';
  }
  if ((form.firstMoves ?? '').trim() !== '' || (form.stages ?? []).length > 0) {
    // "40/120′, then 60′+15″" (F35)
    const time = (text: string) => {
      const value = Number(text);
      return value % 60 === 0 ? `${value / 60}′` : `${value}″`;
    };
    const stage = (moves: string, seconds: string, incrementMs: string) => {
      const increment = incrementMs.trim() === '' ? NaN : Number(incrementMs) / 1000;
      if (Number.isNaN(increment) || seconds.trim() === '') {
        return 'NaN';
      }
      return `${moves.trim() ? `${moves.trim()}/` : ''}${time(seconds)}${increment > 0 ? `+${Number(increment.toFixed(3))}″` : ''}`;
    };
    const all = [stage(form.firstMoves ?? '', form.seconds, form.incrementMs), ...(form.stages ?? []).map((each) => stage(each.moves, each.seconds, each.incrementMs))];
    return all.some((each) => each.includes('NaN')) ? '–' : all.join(t('form.clock.then'));
  }
  const seconds = Number(form.seconds);
  const increment = Number(form.incrementMs) / 1000;
  if (!Number.isFinite(seconds) || !Number.isFinite(increment)) {
    return '–';
  }
  const base = seconds % 60 === 0 ? String(seconds / 60) : `${seconds} s`;
  return `${base}+${Number(increment.toFixed(3))}`;
}

/** The entries the slots and open slots make, and the challengers among them (F17). */
export function entriesOf(form: TournamentForm): { entrants: number; challengers: number } {
  const open = Number(form.openSlots);
  const entrants = form.slots.length + (Number.isInteger(open) && open > 0 ? open : 0);
  const challengers = form.format === 'gauntlet' ? form.slots.filter((slot) => slot.challenger).length : 0;
  return { entrants, challengers };
}

/** The games the form schedules with every slot filled. */
export function gameCount(form: TournamentForm): number {
  const { entrants, challengers } = entriesOf(form);
  const cycles = Number(form.cycles);
  return totalGames(
    { format: form.format, gamesPerEncounter: form.gamesPerEncounter, cycles: Number.isInteger(cycles) && cycles > 0 ? cycles : 1, swiss: swissOf(form) },
    entrants,
    challengers,
  );
}

/** The Swiss settings of a form (F36): the asked rounds, or null for the default. */
function swissOf(form: TournamentForm): { rounds: number | null } {
  const rounds = Number(form.swissRounds);
  return { rounds: form.swissRounds.trim() !== '' && Number.isInteger(rounds) && rounds > 0 ? rounds : null };
}

/** A Swiss's default rounds in words for the form's entries (F36): "5 rounds for 8 entries". */
export function swissDefaultText(form: TournamentForm): string {
  const { entrants } = entriesOf(form);
  if (entrants < 2) {
    return t('form.swiss.defaultNoEntries');
  }
  const rounds = Math.min(defaultSwissRounds(entrants), entrants - 1);
  return t('form.swiss.default', { count: rounds, entries: entrants });
}

/** Whether the game count with every slot filled is above what a tournament may start with (F17); a warning only. */
export function tooManyGames(form: TournamentForm): boolean {
  return gameCount(form) > MAX_GAMES;
}

/**
 * The rounds of the schedule if every round's games run at once: a round robin of n entries plays n − 1 rounds (n with
 * an odd number, one sits out), a gauntlet as many as the larger side; each encounter's games and each cycle follow
 * one another.
 */
export function roundCount(form: TournamentForm): number {
  const { entrants, challengers } = entriesOf(form);
  const cycles = Number(form.cycles);
  if (form.format === 'swiss') {
    return entrants < 2 ? 0 : swissRounds({ swiss: swissOf(form) }, entrants) * form.gamesPerEncounter;
  }
  const perCycle =
    form.format === 'gauntlet' ? Math.max(challengers, entrants - challengers) : entrants % 2 === 0 ? entrants - 1 : entrants;
  return Math.max(perCycle, 0) * form.gamesPerEncounter * (Number.isInteger(cycles) && cycles > 0 ? cycles : 1);
}

/** A duration in words: "3 h 10 min", "45 min". */
export function durationText(ms: number): string {
  const minutes = Math.max(Math.round(ms / 60_000), 1);
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  if (hours >= 48) {
    return t('form.duration.days', { days: Math.round(hours / 24) });
  }
  return hours > 0
    ? rest > 0
      ? t('duration.hoursMinutes', { hours, minutes: rest })
      : t('duration.hours', { hours })
    : t('duration.minutes', { minutes: rest });
}

/** The duration line (F40 answer 4): a lower bound, rounds × one game's estimate; null without a schedule. */
export function durationLine(form: TournamentForm): string | null {
  const rounds = roundCount(form);
  const game = gameEstimateMs(form);
  if (rounds <= 0 || game == null) {
    return null;
  }
  const duration = durationText(rounds * game);
  return Number(form.openSlots) > 0 ? t('form.duration.lineOpen', { duration }) : t('form.duration.line', { duration });
}

/**
 * One game's estimate as F27 counts it, with F35's `timePerSide`: both sides' time for 60 moves, the side with the
 * largest odds for both (an upper bound, as the server's cutoff); null while the clock has a problem.
 */
export function gameEstimateMs(form: TournamentForm): number | null {
  const problems: Record<string, string> = {};
  const { timeControl, initialMs, incrementMs } = clockOf(form, problems);
  if (Object.keys(problems).length > 0) {
    return null;
  }
  const largest = Math.max(100, ...Object.values(oddsOf(form, {})));
  return 2 * timePerSide(scaled(timeControl ?? { initialMs, incrementMs }, largest), 60);
}


/** The start choice of the form (F40): by hand, at a time (F34 `startsAt`), or as a series (F34). */
export type StartMode = 'manual' | 'at' | 'series';

/** What the summary lines need besides the form. */
export interface SummaryContext {
  books: BookView[];
  serverPieces: number;
  startMode: StartMode;
  /** The start time, as an ISO instant, when the start mode is `at`. */
  startsAt?: string | null;
  /** The series' rule in words, when the start mode is `series`. */
  seriesRule?: string | null;
  /** How a moment reads, such as "Fri 18 Dec, 20:00". */
  moment?: (iso: string) => string;
}


/** One line in words per section (F40), for the section headers, the contents list and the summary. */
export function summaryOf(form: TournamentForm, context: SummaryContext): Record<SectionId, string> {
  const own = form.slots.filter((slot) => slot.engine).length;
  const invited = form.slots.filter((slot) => slot.user != null).length;
  const open = Number(form.openSlots) || 0;
  const cycles = Number(form.cycles) || 1;
  const swissRoundCount = form.format === 'swiss' ? roundCount({ ...form, gamesPerEncounter: 1 }) : 0;
  const format = [
    FORMATS[form.format] ?? FORMATS['round-robin'],
    form.format === 'swiss' && swissRoundCount > 0 ? t('form.summary.rounds', { count: swissRoundCount }) : null,
    form.format !== 'swiss' && cycles > 1 ? t('form.summary.cycles', { count: cycles }) : null,
    form.gamesPerEncounter === 2 ? t('form.summary.pairs') : t('form.summary.single'),
    form.variant === 'chess960' ? t('common.chess960') : t('form.summary.standardChess'),
  ];
  const challengers = form.format === 'gauntlet' ? form.slots.filter((slot) => slot.challenger).length : 0;
  const entries = [
    own > 0 ? t('form.summary.engines', { count: own }) : null,
    challengers > 0 ? t('form.summary.challengers', { count: challengers }) : null,
    invited > 0 ? t('form.summary.invited', { count: invited }) : null,
    open > 0 ? t('form.summary.openSlots', { count: open }) : null,
    form.autoJoin && (open > 0 || invited > 0) ? t('form.summary.autoJoin') : null,
    form.autoJoin && (open > 0 || invited > 0) ? ownEnginesWords(form.engineJoin) : null,
    form.format === 'swiss' ? t(`form.seeding.${form.seeding}`) : null,
  ].filter(Boolean);
  const preset = presetOf(form, context.serverPieces);
  const custom = [
    form.drawOn ? t('form.summary.draw') : null,
    form.winOn ? t('form.summary.win') : null,
    form.limitOn ? t('form.summary.maxMoves', { count: form.maxMoves }) : null,
    form.tablebaseOn ? t('form.summary.tablebases', { pieces: form.tablebasePieces }) : null,
  ]
    .filter(Boolean)
    .join(', ');
  const named = (name: string) => (form.tablebaseOn ? t('form.preset.tablebases', { preset: name, pieces: form.tablebasePieces }) : name);
  const moment = context.moment ?? ((iso: string) => new Date(iso).toLocaleString(locale()));
  const start =
    context.startMode === 'at' && context.startsAt
      ? moment(context.startsAt)
      : context.startMode === 'series'
        ? t('form.summary.series', { rule: context.seriesRule ?? t('form.summary.noRule') })
        : t('form.summary.manual');
  return {
    format: format.filter(Boolean).join(' · '),
    entries: entries.length > 0 ? entries.join(', ') : t('form.summary.noEntries'),
    clock: `${clockText(form)}${Object.keys(oddsOf(form, {})).length > 0 ? ` · ${t('form.summary.timeOdds')}` : ''}`,
    openings: openingsText(form, context.books),
    engines: [
      `MultiPV ${form.multiPv}`,
      form.ponder ? t('form.summary.ponder') : t('form.summary.noPonder'),
      form.maxParallel > 0 ? t('form.summary.atOnce', { count: form.maxParallel }) : null,
    ]
      .filter(Boolean)
      .join(' · '),
    adjudication:
      preset === 'custom'
        ? t('form.preset.custom', { rules: custom })
        : preset === 'tcec'
          ? named('TCEC')
          : preset === 'fishtest'
            ? named('Fishtest')
            : t('form.preset.none'),
    standings: `${form.rated ? t('form.summary.rated') : t('form.summary.notRated')} · ${tiebreakLabels(form.tiebreaks ?? defaultTiebreaks(form.format))}`,
    start: `${start} · ${t(`form.visibility.${form.visibility}`)}`,
  };
}

/** Where the start positions come from, in words. */
function openingsText(form: TournamentForm, books: BookView[]): string {
  const per = form.positionsPer === 'encounter' ? t('form.openings.perPairing') : t('form.openings.perRound');
  if (form.source === 'book') {
    const book = books.find((each) => each.id === form.book);
    const order = form.bookOrder === 'random' ? t('form.openings.random') : t('form.openings.inOrder');
    return book ? t('form.openings.book', { book: book.name, order, per }) : t('form.openings.noBook');
  }
  const lines = form.startFens.trim();
  if (lines === '') {
    return form.variant === 'chess960' ? t('form.openings.chess960Drawn', { per }) : t('form.openings.initial');
  }
  const count = lines.split(form.variant === 'chess960' && /^\d/.test(lines) ? /[\s,]+/ : '\n').filter((each) => each.trim() !== '').length;
  return form.variant === 'chess960' && /^\d/.test(lines)
    ? t('form.openings.chess960', { count, per })
    : t('form.openings.fens', { count, per });
}

/** The kinds of start positions the Openings section offers (F40). */
export type PositionKind = 'initial' | 'numbers' | 'fens' | 'book';

/** The kind of start positions a form has. */
export function positionKindOf(form: Pick<TournamentForm, 'source' | 'startFens' | 'variant'>): PositionKind {
  if (form.source === 'book') {
    return 'book';
  }
  const text = form.startFens.trim();
  if (text === '') {
    return 'initial';
  }
  return form.variant === 'chess960' && /^\d+([\s,]+\d+)*$/.test(text) ? 'numbers' : 'fens';
}

/** Which of today's fields the form shows (F40); the fields of F35 to F39 join when they are built. */
export function shownFields(form: Pick<TournamentForm, 'format' | 'source' | 'startFens' | 'variant'>, kind: PositionKind, serverPieces: number, tablebaseOn: boolean) {
  return {
    challenger: form.format === 'gauntlet',
    // one position for every game: nothing to share or to give each pairing
    positionsPer: !(kind === 'initial' && form.variant === 'standard'),
    numbers: form.variant === 'chess960',
    tablebases: serverPieces > 0 || tablebaseOn,
  };
}

/** The start time of a `datetime-local` value (F34): at least a minute and at most 90 days ahead. */
export function startsAtOf(local: string, now: number = Date.now()): { iso?: string; problem?: string } {
  const at = local ? new Date(local).getTime() : NaN;
  if (Number.isNaN(at)) {
    return { problem: t('form.startsAt.choose') };
  }
  if (at < now + 60_000) {
    return { problem: t('form.startsAt.minute') };
  }
  if (at > now + 90 * 86_400_000) {
    return { problem: t('form.startsAt.days') };
  }
  return { iso: new Date(at).toISOString() };
}

/**
 * The words of the summary line for whose engines auto-join adds (F41), in the owner's view; nothing for the default,
 * other users only.
 */
export function ownEnginesWords(join: readonly EngineJoin[]): string | null {
  const sameClient = join.includes('same-client');
  const otherClients = join.includes('other-clients');
  const yours =
    sameClient && otherClients
      ? t('form.join.yours')
      : sameClient
        ? t('form.join.yoursSame')
        : otherClients
          ? t('form.join.yoursOther')
          : null;
  if (!join.includes('other-users')) {
    return yours ? t('form.join.only', { yours }) : null;
  }
  return yours ? t('form.join.also', { yours }) : null;
}

/** Whose engines auto-join adds (F41), as the tournament page names it; settings stored before F41 let everyone in. */
export function engineJoinText(join: readonly EngineJoin[] | null | undefined): string {
  const choices = join ?? ['same-client', 'other-clients', 'other-users'];
  const sameClient = choices.includes('same-client');
  const otherClients = choices.includes('other-clients');
  const owners =
    sameClient && otherClients
      ? t('join.owners')
      : sameClient
        ? t('join.ownersSame')
        : otherClients
          ? t('join.ownersOther')
          : null;
  if (!choices.includes('other-users')) {
    return t('join.only', { owners: owners ?? t('join.owners') });
  }
  return owners ? t('join.andOthers', { owners }) : t('join.othersOnly');
}
