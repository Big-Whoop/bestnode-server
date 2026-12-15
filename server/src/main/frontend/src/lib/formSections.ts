import { scaled, timePerSide } from './clock';
import { MAX_GAMES, clockOf, oddsOf, preset, type TournamentForm } from './tournamentForm';
import { defaultSwissRounds, swissRounds, totalGames } from './schedule';
import { defaultTiebreaks, tiebreakLabels } from './tiebreaks';
import type { BookView, EngineJoin } from './types';

/** The form's sections in order (F40). */
export const SECTIONS = [
  { id: 'format', title: 'Format' },
  { id: 'entries', title: 'Entries' },
  { id: 'clock', title: 'Clock' },
  { id: 'openings', title: 'Openings' },
  { id: 'engines', title: 'Engines and hardware' },
  { id: 'adjudication', title: 'Adjudication' },
  { id: 'standings', title: 'Standings' },
  { id: 'start', title: 'Start and audience' },
] as const;

export type SectionId = (typeof SECTIONS)[number]['id'];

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
    return Number.isFinite(move) ? `${Number(move.toFixed(3))} s per move` : '–';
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
    return all.some((each) => each.includes('NaN')) ? '–' : all.join(', then ');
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
    return 'the default: log2 of the entries, rounded up, plus 2 rounds';
  }
  const rounds = Math.min(defaultSwissRounds(entrants), entrants - 1);
  return `the default, ${rounds} round${rounds === 1 ? '' : 's'} for ${entrants} entries`;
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
    return `${Math.round(hours / 24)} days`;
  }
  return hours > 0 ? `${hours} h${rest > 0 ? ` ${rest} min` : ''}` : `${rest} min`;
}

/** The duration line (F40 answer 4): a lower bound, rounds × one game's estimate; null without a schedule. */
export function durationLine(form: TournamentForm): string | null {
  const rounds = roundCount(form);
  const game = gameEstimateMs(form);
  if (rounds <= 0 || game == null) {
    return null;
  }
  const open = Number(form.openSlots) > 0 ? ' with open slots filled' : '';
  return `about ${durationText(rounds * game)} if every round's games run at once${open}`;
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

const SEEDING_NAMES = { ranking: 'seeded by ranking', random: 'seeded at random', slots: 'seeded in slot order' } as const;

const PRESET_NAMES = { none: 'None', fishtest: 'Fishtest', tcec: 'TCEC', custom: 'Custom' } as const;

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

const VISIBILITY = { public: 'everyone', users: 'signed-in users', participants: 'participants only' } as const;

/** One line in words per section (F40), for the section headers, the contents list and the summary. */
export function summaryOf(form: TournamentForm, context: SummaryContext): Record<SectionId, string> {
  const own = form.slots.filter((slot) => slot.engine).length;
  const invited = form.slots.filter((slot) => slot.user != null).length;
  const open = Number(form.openSlots) || 0;
  const cycles = Number(form.cycles) || 1;
  const swissRoundCount = form.format === 'swiss' ? roundCount({ ...form, gamesPerEncounter: 1 }) : 0;
  const format = [
    form.format === 'gauntlet' ? 'Gauntlet' : form.format === 'swiss' ? 'Swiss' : 'Round robin',
    form.format === 'swiss' && swissRoundCount > 0 ? `${swissRoundCount} round${swissRoundCount === 1 ? '' : 's'}` : null,
    form.format !== 'swiss' && cycles > 1 ? `${cycles} cycles` : null,
    form.gamesPerEncounter === 2 ? 'game pairs' : 'single games',
    form.variant === 'chess960' ? 'Chess960' : 'standard chess',
  ];
  const challengers = form.format === 'gauntlet' ? form.slots.filter((slot) => slot.challenger).length : 0;
  const entries = [
    own > 0 ? `${own} engine${own === 1 ? '' : 's'}` : null,
    challengers > 0 ? `${challengers} challenger${challengers === 1 ? '' : 's'}` : null,
    invited > 0 ? `${invited} invited` : null,
    open > 0 ? `${open} open slot${open === 1 ? '' : 's'}` : null,
    form.autoJoin && (open > 0 || invited > 0) ? 'auto-join' : null,
    form.autoJoin && (open > 0 || invited > 0) ? ownEnginesWords(form.engineJoin) : null,
    form.format === 'swiss' ? SEEDING_NAMES[form.seeding] : null,
  ].filter(Boolean);
  const preset = presetOf(form, context.serverPieces);
  const pieces = form.tablebaseOn ? `, tablebases up to ${form.tablebasePieces}` : '';
  const custom = [form.drawOn ? 'draw' : null, form.winOn ? 'win' : null, form.limitOn ? `${form.maxMoves} moves` : null, form.tablebaseOn ? `tablebases up to ${form.tablebasePieces}` : null]
    .filter(Boolean)
    .join(', ');
  const moment = context.moment ?? ((iso: string) => new Date(iso).toLocaleString());
  const start =
    context.startMode === 'at' && context.startsAt
      ? moment(context.startsAt)
      : context.startMode === 'series'
        ? `Series: ${context.seriesRule ?? 'no rule yet'}`
        : 'When you press Start';
  return {
    format: format.filter(Boolean).join(' · '),
    entries: entries.length > 0 ? entries.join(', ') : 'No entries yet',
    clock: `${clockText(form)}${Object.keys(oddsOf(form, {})).length > 0 ? ' · time odds' : ''}`,
    openings: openingsText(form, context.books),
    engines: [`MultiPV ${form.multiPv}`, form.ponder ? 'ponder' : 'no ponder', form.maxParallel > 0 ? `${form.maxParallel} game${form.maxParallel === 1 ? '' : 's'} at once` : null]
      .filter(Boolean)
      .join(' · '),
    adjudication: preset === 'custom' ? `Custom: ${custom}` : preset === 'tcec' ? `TCEC${pieces}` : preset === 'fishtest' ? `Fishtest${pieces}` : PRESET_NAMES.none,
    standings: `${form.rated ? 'Rated' : 'Not rated'} · ${tiebreakLabels(form.tiebreaks ?? defaultTiebreaks(form.format))}`,
    start: `${start} · ${VISIBILITY[form.visibility]}`,
  };
}

/** Where the start positions come from, in words. */
function openingsText(form: TournamentForm, books: BookView[]): string {
  const per = form.positionsPer === 'encounter' ? 'each pairing its own' : 'all boards of a round the same';
  if (form.source === 'book') {
    const book = books.find((each) => each.id === form.book);
    return book ? `${book.name}, ${form.bookOrder === 'random' ? 'random' : 'in order'}, ${per}` : 'Opening book, none chosen';
  }
  const lines = form.startFens.trim();
  if (lines === '') {
    return form.variant === 'chess960' ? `Chess960, drawn at the start, ${per}` : 'Initial position';
  }
  const count = lines.split(form.variant === 'chess960' && /^\d/.test(lines) ? /[\s,]+/ : '\n').filter((each) => each.trim() !== '').length;
  return form.variant === 'chess960' && /^\d/.test(lines)
    ? `${count} Chess960 position${count === 1 ? '' : 's'}, ${per}`
    : `${count} FEN${count === 1 ? '' : 's'}, ${per}`;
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
    return { problem: 'choose a date and time' };
  }
  if (at < now + 60_000) {
    return { problem: 'at least a minute ahead' };
  }
  if (at > now + 90 * 86_400_000) {
    return { problem: 'at most 90 days ahead' };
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
  const yours = sameClient && otherClients ? 'yours' : sameClient ? 'yours from the same client' : otherClients ? 'yours from other clients' : null;
  if (!join.includes('other-users')) {
    return yours ? `auto-join only ${yours}` : null;
  }
  return yours ? `auto-join also ${yours}` : null;
}

/** Whose engines auto-join adds (F41), as the tournament page names it; settings stored before F41 let everyone in. */
export function engineJoinText(join: readonly EngineJoin[] | null | undefined): string {
  const choices = join ?? ['same-client', 'other-clients', 'other-users'];
  const sameClient = choices.includes('same-client');
  const otherClients = choices.includes('other-clients');
  const owners = sameClient && otherClients ? "the owner's" : sameClient ? "the owner's from clients already in" : otherClients ? "the owner's from further clients" : null;
  if (!choices.includes('other-users')) {
    return `only ${owners ?? "the owner's"}`;
  }
  return owners ? `${owners} and other users'` : "other users' only";
}
