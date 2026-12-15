import { isMoveTime, scaled, stagesOf } from './clock';
import { defaultTiebreaks } from './tiebreaks';
import { MAX_SWISS_ROUNDS } from './schedule';
import type { Adjudication, BookView, ClientView, EngineJoin, EngineView, Openings, PositionsPer, Seeding, Slot, TimeControl, TournamentSettings, Variant } from './types';

/** The most cycles a tournament may play (F17). */
export const MAX_CYCLES = 100;

/** The most games a tournament may schedule by default (`bestnode.tournament.max-games`, F17). */
export const MAX_GAMES = 10_000;

/** A stage after the first as typed (F35): moves (empty for the rest of the game), time in seconds, increment in ms. */
export interface StageForm {
  moves: string;
  seconds: string;
  incrementMs: string;
}

/** The form's fields as typed: numbers as text, the time in seconds and the increment in milliseconds. */
export interface TournamentForm {
  name: string;
  format: TournamentSettings['format'];
  /** 1, or 2 back to back with colours swapped (F17). */
  gamesPerEncounter: number;
  /** How often the schedule is played, 1 to 100 (F17). */
  cycles: string;
  roundMode: NonNullable<TournamentSettings['roundMode']>;
  /** A Swiss's rounds (F36); empty for the default, ceil(log2 n) + 2. */
  swissRounds: string;
  /** How a Swiss seeds its entries (F36). */
  seeding: Seeding;
  seconds: string;
  incrementMs: string;
  /** A clock of stages or a time per move (F35); with time per move `seconds` is the move time. */
  clockType: 'clock' | 'movetime';
  /** The moves of stage 1, whose time and increment are `seconds` and `incrementMs`; empty for the whole game. */
  firstMoves: string;
  /** The stages after stage 1 (F35), at most 4; the last may leave its moves empty for the rest of the game. */
  stages: StageForm[];
  /**
   * Whether the stored clock had stages with moves or a time per move (F35): then the form always sends `timeControl`,
   * so that turning it back into base plus increment is not read as "keep the stored one".
   */
  sendClock?: boolean;
  /** Time odds in percent by entrant, as typed (F35); 100 or empty for none. */
  timeOdds: Record<string, string>;
  multiPv: string;
  ponder: boolean;
  /** Whether its games count for the rankings (F18). */
  rated: boolean;
  /** The tiebreaks after points, in order (F38); null for the format's default, which follows the format. */
  tiebreaks: string[] | null;
  /** Seconds a game waits for its followers: 0, or 10 to 30. */
  followWaitSeconds: number;
  /** Games per engine at once (F20): 0 for automatic, or a number. */
  maxParallel: number;
  visibility: TournamentSettings['visibility'];
  /** The owner's engines and the invited users, in order; a slot keeps its id so that its entry stays. */
  slots: Slot[];
  openSlots: string;
  /** Whether free open slots and invited users' empty slots are filled with auto-join engines at the start (F21). */
  autoJoin: boolean;
  /** Whose engines may join (F41): the owner's from one client, from several, other users'. */
  engineJoin: EngineJoin[];
  variant: Variant;
  /** FENs one per line; in Chess960 also position numbers, separated by commas or one per line. */
  startFens: string;
  /** Where start positions come from (F19): the field above, or an opening book. */
  source: 'positions' | 'book';
  /** The book's id, or '' while none is chosen. */
  book: string;
  bookOrder: 'sequential' | 'random';
  /** The first line in order, from 1. */
  bookStart: string;
  /** The most book moves of a line; empty for the whole line. */
  bookPlies: string;
  /** All boards of a round on one position, or each pairing on its own (F19). */
  positionsPer: PositionsPer;
  /** The adjudication rules (F15): each with a switch; scores in pawns. */
  drawOn: boolean;
  drawFromMove: string;
  drawMoves: string;
  drawWithin: string;
  drawQuietOnly: boolean;
  winOn: boolean;
  winMoves: string;
  winMargin: string;
  winBothAgree: boolean;
  limitOn: boolean;
  maxMoves: string;
  /** Adjudication by Syzygy tablebases (F16). */
  tablebaseOn: boolean;
  tablebasePieces: string;
  tablebaseResults: 'all' | 'decisive' | 'draws';
  tablebaseIgnore50: boolean;
  /**
   * The DFRC settings of an edited or cloned tournament (F39), kept as they are: the form has no fields for them yet
   * (its redesign, F40, adds them).
   */
  dfrc?: Pick<TournamentSettings, 'dfrcPositions' | 'chess960Draw'>;
}

/** The rules' fields when they are off: the values a rule starts with when it is switched on by hand. */
const rulesOff = {
  drawOn: false,
  drawFromMove: '34',
  drawMoves: '8',
  drawWithin: '0.20',
  drawQuietOnly: false,
  winOn: false,
  winMoves: '3',
  winMargin: '6.00',
  // switched on by hand, both engines must agree: one engine's misjudgement alone does not lose it a game
  winBothAgree: true,
  limitOn: false,
  maxMoves: '200',
  tablebaseOn: false,
  tablebasePieces: '',
  tablebaseResults: 'all' as const,
  tablebaseIgnore50: false,
};

/** The tablebase fields switched on: up to the pieces the server has, all verdicts, the 50-move rule observed. */
export function tablebasesOn(form: TournamentForm, serverPieces: number): TournamentForm {
  return {
    ...form,
    tablebaseOn: true,
    tablebasePieces: serverPieces > 0 ? String(serverPieces) : form.tablebasePieces,
    tablebaseResults: 'all',
    tablebaseIgnore50: false,
  };
}

export type Preset = 'fishtest' | 'tcec';

/**
 * The adjudication fields of a preset: Fishtest's rules, or TCEC's of Season 20, which adjudicates by tablebases too
 * when the server has them (`serverPieces` above 0).
 */
export function preset(form: TournamentForm, which: Preset, serverPieces = 0): TournamentForm {
  if (which === 'fishtest') {
    return {
      ...form,
      ...rulesOff,
      drawOn: true,
      winOn: true,
      winBothAgree: false,
    };
  }
  const tcec = {
    ...form,
    ...rulesOff,
    drawOn: true,
    drawFromMove: '35',
    drawMoves: '5',
    drawWithin: '0.15',
    drawQuietOnly: true,
  };
  return serverPieces > 0 ? tablebasesOn(tcec, serverPieces) : tcec;
}

/** The adjudication fields of stored rules. */
function rulesForm(rules: Adjudication | null | undefined) {
  return {
    ...rulesOff,
    ...(rules?.draw && {
      drawOn: true,
      drawFromMove: String(rules.draw.fromMove),
      drawMoves: String(rules.draw.moves),
      drawWithin: (rules.draw.withinCp / 100).toFixed(2),
      drawQuietOnly: rules.draw.quietOnly,
    }),
    ...(rules?.win && {
      winOn: true,
      winMoves: String(rules.win.moves),
      winMargin: (rules.win.atLeastCp / 100).toFixed(2),
      winBothAgree: rules.win.bothAgree,
    }),
    ...(rules?.maxMoves != null && { limitOn: true, maxMoves: String(rules.maxMoves) }),
    ...(rules?.tablebase && {
      tablebaseOn: true,
      tablebasePieces: String(rules.tablebase.maxPieces),
      tablebaseResults: rules.tablebase.results ?? 'all',
      tablebaseIgnore50: rules.tablebase.ignore50 ?? false,
    }),
  };
}

/** The book fields without a book. */
const booksOff = {
  source: 'positions' as const,
  book: '',
  bookOrder: 'sequential' as const,
  bookStart: '1',
  bookPlies: '',
};

/** The book fields of stored settings. */
function booksForm(openings: Openings | null | undefined) {
  if (!openings) {
    return booksOff;
  }
  return {
    source: 'book' as const,
    book: openings.book,
    bookOrder: openings.order ?? 'sequential',
    bookStart: String(openings.start ?? 1),
    bookPlies: openings.plies != null ? String(openings.plies) : '',
  };
}

export const emptyForm: TournamentForm = {
  name: '',
  format: 'round-robin',
  gamesPerEncounter: 1,
  cycles: '1',
  roundMode: 'round-by-round',
  swissRounds: '',
  seeding: 'ranking',
  seconds: '60',
  incrementMs: '1000',
  clockType: 'clock',
  firstMoves: '',
  stages: [],
  timeOdds: {},
  multiPv: '1',
  ponder: false,
  rated: true,
  tiebreaks: null,
  followWaitSeconds: 20,
  maxParallel: 0,
  visibility: 'public',
  slots: [],
  openSlots: '0',
  autoJoin: true,
  engineJoin: ['other-users'],
  variant: 'standard',
  startFens: '',
  ...booksOff,
  positionsPer: 'round',
  ...rulesOff,
};

/**
 * The form of a tournament's settings; `clone` drops the slots' ids (the clone's slots are new) and the engine slots
 * of someone else's engines, since only the owner's own engines go into engine slots.
 */
export function formOf(settings: TournamentSettings, clone?: { owner: string | null }): TournamentForm {
  const slots = clone
    ? settings.slots
        .filter((slot) => slot.user != null || clone.owner == null || slot.engine?.client.startsWith(`${clone.owner}/`))
        .map(({ engine, user, challenger }) => ({ ...(engine ? { engine } : { user }), ...(challenger && { challenger }) }))
    : settings.slots;
  return {
    name: settings.name,
    format: settings.format,
    gamesPerEncounter: settings.gamesPerEncounter ?? 1,
    cycles: String(settings.cycles ?? 1),
    roundMode: settings.roundMode ?? 'available-opponents',
    swissRounds: settings.swiss?.rounds != null ? String(settings.swiss.rounds) : '',
    seeding: settings.seeding ?? 'ranking',
    ...clockFormOf(settings),
    sendClock: settings.timeControl != null && (settings.timeControl.type === 'movetime' || (settings.timeControl.stages ?? []).some((stage) => stage.moves != null) || (settings.timeControl.stages ?? []).length > 1),
    // a clone keeps the odds of the engine slots it keeps; an edit keeps every entry's (F35)
    timeOdds: Object.fromEntries(
      Object.entries(settings.timeOdds ?? {})
        .filter(([entrant]) => !clone || slots.some((slot: Slot) => slot.engine != null && `${slot.engine.client}/${slot.engine.engine}` === entrant))
        .map(([entrant, percent]) => [entrant, String(percent)]),
    ),
    multiPv: String(settings.multiPv),
    ponder: settings.ponder,
    // a clone is a new tournament: rated unless the original said no; an edit keeps what was stored
    rated: clone ? settings.rated !== false : settings.rated === true,
    // the format's default stays the default, so that it follows a change of format
    tiebreaks:
      settings.tiebreaks == null || JSON.stringify(settings.tiebreaks) === JSON.stringify(defaultTiebreaks(settings.format)) ? null : settings.tiebreaks,
    followWaitSeconds: settings.followWaitSeconds ?? 20,
    maxParallel: settings.maxParallel ?? 1,
    visibility: settings.visibility ?? 'public',
    slots,
    openSlots: String(settings.openSlots ?? 0),
    autoJoin: settings.autoJoin ?? false,
    // settings stored before F41 let everyone in
    engineJoin: settings.engineJoin ?? [...ENGINE_JOIN],
    variant: settings.variant ?? 'standard',
    startFens: settings.chess960Positions?.length ? settings.chess960Positions.join(', ') : settings.startFens.join('\n'),
    ...booksForm(settings.openings),
    positionsPer: settings.positionsPer ?? 'round',
    ...rulesForm(settings.adjudication),
    ...((settings.dfrcPositions?.length || settings.chess960Draw === 'dfrc') && {
      dfrc: { dfrcPositions: settings.dfrcPositions ?? [], chess960Draw: settings.chess960Draw ?? 'chess960' },
    }),
  };
}

const FEN = /^[1-8pnbrqkPNBRQK]+(\/[1-8pnbrqkPNBRQK]+){7} [wb] (-|[KQkq]{1,4}) (-|[a-h][36]) \d+ \d+$/;
/** A FEN with Chess960 castling rights: KQkq, or the rook files (X-FEN and Shredder-FEN). */
const FEN_960 = /^[1-8pnbrqkPNBRQK]+(\/[1-8pnbrqkPNBRQK]+){7} [wb] (-|(?=[KQA-Hkqa-h])[KQA-H]{0,2}[kqa-h]{0,2}) (-|[a-h][36]) \d+ \d+$/;
const NUMBERS = /^\d+([\s,]+\d+)*$/;

/** The start positions field: Chess960 numbers, or FENs one per line. */
function positionsOf(form: TournamentForm): { startFens: string[]; chess960Positions: number[]; problem?: string } {
  const text = form.startFens.trim();
  if (form.variant === 'chess960' && NUMBERS.test(text)) {
    const numbers = text.split(/[\s,]+/).map(Number);
    const bad = numbers.find((n) => n > 959);
    if (bad != null) {
      return { startFens: [], chess960Positions: [], problem: `not a Chess960 number (0–959): ${bad}` };
    }
    return numbers.length > 100
      ? { startFens: [], chess960Positions: [], problem: 'at most 100 positions' }
      : { startFens: [], chess960Positions: numbers };
  }
  const startFens = text
    .split('\n')
    .map((line) => line.trim())
    .filter((line) => line !== '');
  const bad = startFens.find((fen) => !(form.variant === 'chess960' ? FEN_960 : FEN).test(fen));
  return { startFens, chess960Positions: [], problem: bad ? `not a FEN: ${bad}` : undefined };
}

/** The settings of a form, or the problems by field, checked as the server checks them. */
export function settingsOf(form: TournamentForm): { settings?: TournamentSettings; problems: Record<string, string> } {
  const problems: Record<string, string> = {};
  const number = (text: string) => (text.trim() === '' ? NaN : Number(text));
  const name = form.name.trim();
  if (name.length < 1 || name.length > 80) {
    problems.name = 'between 1 and 80 characters';
  }
  const { initialMs, incrementMs, timeControl } = clockOf(form, problems);
  const timeOdds = oddsOf(form, problems);
  const multiPv = number(form.multiPv);
  if (!(Number.isInteger(multiPv) && multiPv >= 1 && multiPv <= 8)) {
    problems.multiPv = 'between 1 and 8';
  }
  const openSlots = form.openSlots.trim() === '' ? 0 : number(form.openSlots);
  if (!(Number.isInteger(openSlots) && openSlots >= 0 && openSlots <= 64)) {
    problems.openSlots = 'between 0 and 64';
  } else if (form.slots.length + openSlots > 64) {
    problems.openSlots = `at most 64 slots in all, ${form.slots.length} listed`;
  }
  const join = engineJoinProblems(form);
  Object.assign(problems, join);
  const gauntlet = form.format === 'gauntlet';
  const slots = form.slots
    .map((slot) => (slot.user != null ? { ...slot, user: slot.user.trim() } : slot))
    .filter((slot) => slot.engine != null || (slot.user != null && slot.user !== ''))
    // a round robin has no challengers (F17)
    .map(({ challenger, ...slot }) => (gauntlet && challenger ? { ...slot, challenger: true } : slot));
  if (gauntlet && openSlots === 0 && slots.length > 0 && slots.every((slot) => 'challenger' in slot)) {
    problems.slots = 'a gauntlet needs engines in the field: leave a slot unmarked, or open slots';
  }
  const swiss = form.format === 'swiss';
  // a Swiss plays one cycle, round by round (F36): its fields for them are hidden and sent as the server needs them
  const cycles = swiss ? 1 : number(form.cycles);
  if (!(Number.isInteger(cycles) && cycles >= 1 && cycles <= MAX_CYCLES)) {
    problems.cycles = `between 1 and ${MAX_CYCLES}`;
  }
  const rounds = form.swissRounds.trim() === '' ? null : number(form.swissRounds);
  if (swiss && rounds != null && !(Number.isInteger(rounds) && rounds >= 1 && rounds <= MAX_SWISS_ROUNDS)) {
    problems.swissRounds = `between 1 and ${MAX_SWISS_ROUNDS}, or empty for the default`;
  }
  const fromBook = form.source === 'book';
  const { startFens, chess960Positions, problem } = fromBook ? { startFens: [], chess960Positions: [] } : positionsOf(form);
  if (problem) {
    problems.startFens = problem;
  }
  const openings = fromBook ? openingsOf(form, problems) : null;
  const adjudication = rulesOf(form, problems);
  if (Object.keys(problems).length > 0) {
    return { problems };
  }
  return {
    problems,
    settings: {
      name,
      format: form.format,
      gamesPerEncounter: form.gamesPerEncounter,
      cycles,
      roundMode: swiss ? 'round-by-round' : form.roundMode,
      ...(swiss && { seeding: form.seeding, swiss: { rounds } }),
      initialMs,
      incrementMs,
      ...((timeControl || form.sendClock) && {
        timeControl: timeControl ?? { type: 'clock' as const, stages: [{ moves: null, timeMs: initialMs, incrementMs }], initialMs, incrementMs },
      }),
      // sent once odds were touched or stored, so that an emptied field removes them; otherwise left out (F35)
      ...(Object.keys(form.timeOdds).length > 0 && { timeOdds }),
      multiPv,
      ponder: form.ponder,
      rated: form.rated,
      // always sent: a change that leaves them out keeps the ones chosen before (F38)
      tiebreaks: form.tiebreaks ?? defaultTiebreaks(form.format),
      followWaitSeconds: form.followWaitSeconds,
      maxParallel: form.maxParallel,
      visibility: form.visibility,
      slots,
      openSlots,
      autoJoin: form.autoJoin,
      engineJoin: ENGINE_JOIN.filter((choice) => form.engineJoin.includes(choice)),
      startFens,
      variant: form.variant,
      chess960Positions,
      ...(adjudication && { adjudication }),
      ...(openings && { openings }),
      positionsPer: form.positionsPer,
      // kept while the tournament stays Chess960 without other positions; the server refuses mixed ones (F39)
      ...(form.dfrc && form.variant === 'chess960' && !openings && startFens.length === 0 && chess960Positions.length === 0 && form.dfrc),
    },
  };
}

/** The three choices of whose engines join, in their order (F41). */
export const ENGINE_JOIN: readonly EngineJoin[] = ['same-client', 'other-clients', 'other-users'];

/**
 * What the choice of whose engines join does not allow in the form (F41): nothing chosen, open or invited slots
 * without other users, or engine slots of the owner beyond what the owner's choices allow. Engine slots hold only the
 * owner's own engines.
 */
export function engineJoinProblems(form: TournamentForm): Record<string, string> {
  const join = form.engineJoin;
  if (join.length === 0) {
    return { engineJoin: 'choose whose engines join' };
  }
  const problems: Record<string, string> = {};
  if (!join.includes('other-users')) {
    if (Number(form.openSlots) > 0) {
      problems.openSlots = 'only your own engines play: no open slots';
    }
    if (form.slots.some((slot) => slot.user != null && slot.user.trim() !== '')) {
      problems.slots = 'only your own engines play: no invited users';
    }
  }
  const clients = form.slots.flatMap((slot) => (slot.engine ? [slot.engine.client] : []));
  if (clients.length > 0) {
    const sameClient = join.includes('same-client');
    const otherClients = join.includes('other-clients');
    if (!sameClient && !otherClients) {
      problems.engineJoin = 'your engines are kept out: tick Same client or My other clients, or remove your engine slots';
    } else if (!otherClients && new Set(clients).size > 1) {
      problems.engineJoin = 'your engines from only one client: tick My other clients, or keep the slots of one client';
    } else if (!sameClient && new Set(clients).size < clients.length) {
      problems.engineJoin = 'one engine per client of yours: tick Same client, or keep one slot per client';
    }
  }
  return problems;
}

/** Whether the form has slots that auto-join could fill at the start: open slots or invited users (F21). */
export function autoJoinFillable(form: TournamentForm): boolean {
  const open = Number(form.openSlots);
  // a gauntlet's challenger slots are never filled by auto-join (F17)
  return (
    (Number.isFinite(open) && open > 0) ||
    form.slots.some((slot) => slot.user != null && !(form.format === 'gauntlet' && slot.challenger))
  );
}

/** The opening book of a form (F19); problems go into `problems`. */
function openingsOf(form: TournamentForm, problems: Record<string, string>): Openings {
  if (form.book === '') {
    problems.book = 'choose a book';
  }
  const openings: Openings = { book: form.book, order: form.bookOrder };
  if (form.bookOrder === 'sequential') {
    const start = form.bookStart.trim() === '' ? 1 : Number(form.bookStart);
    if (!(Number.isInteger(start) && start >= 1)) {
      problems.bookStart = 'a line number from 1';
    }
    openings.start = start;
  }
  if (form.bookPlies.trim() !== '') {
    const plies = Number(form.bookPlies);
    if (!(Number.isInteger(plies) && plies >= 1 && plies <= 100)) {
      problems.bookPlies = 'between 1 and 100, or empty for the whole line';
    }
    openings.plies = plies;
  }
  return openings;
}

/** The books a tournament of this variant may use: the user's own first, then the shared ones, each by name. */
export function choosableBooks(books: BookView[], variant: Variant): BookView[] {
  return books
    .filter((book) => book.variant === variant)
    .sort((a, b) => Number(b.mine) - Number(a.mine) || a.name.localeCompare(b.name));
}

/** The adjudication rules of a form, null when none is on; problems go into `problems`. */
function rulesOf(form: TournamentForm, problems: Record<string, string>): Adjudication | null {
  const whole = (text: string, field: string, min: number, max: number) => {
    const value = text.trim() === '' ? NaN : Number(text);
    if (!(Number.isInteger(value) && value >= min && value <= max)) {
      problems[field] = `between ${min} and ${max}`;
    }
    return value;
  };
  const cp = (text: string, field: string, min: number, max: number) => {
    const value = text.trim() === '' ? NaN : Math.round(Number(text) * 100);
    if (!(value >= min && value <= max)) {
      problems[field] = `between ${(min / 100).toFixed(2)} and ${(max / 100).toFixed(2)}`;
    }
    return value;
  };
  const rules: Adjudication = {};
  if (form.drawOn) {
    rules.draw = {
      fromMove: whole(form.drawFromMove, 'drawFromMove', 1, 500),
      moves: whole(form.drawMoves, 'drawMoves', 1, 100),
      withinCp: cp(form.drawWithin, 'drawWithin', 0, 500),
      quietOnly: form.drawQuietOnly,
    };
  }
  if (form.winOn) {
    rules.win = {
      moves: whole(form.winMoves, 'winMoves', 1, 100),
      atLeastCp: cp(form.winMargin, 'winMargin', 100, 10_000),
      bothAgree: form.winBothAgree,
    };
  }
  if (form.limitOn) {
    rules.maxMoves = whole(form.maxMoves, 'maxMoves', 20, 1000);
  }
  if (form.tablebaseOn) {
    rules.tablebase = {
      maxPieces: whole(form.tablebasePieces, 'tablebasePieces', 3, 7),
      results: form.tablebaseResults,
      ignore50: form.tablebaseIgnore50,
    };
  }
  return rules.draw || rules.win || rules.maxMoves != null || rules.tablebase ? rules : null;
}

/**
 * What an engine lacks for the form's MultiPV, Ponder and variant, in the server's words (its `Capabilities`), or null
 * when it can play.
 */
export function engineLack(engine: EngineView, form: Pick<TournamentForm, 'multiPv' | 'ponder' | 'variant'>): string | null {
  const multiPv = Number(form.multiPv);
  if (Number.isInteger(multiPv) && multiPv >= 2) {
    if (engine.multiPvMax == null) {
      return 'the engine has no MultiPV option';
    }
    if (engine.multiPvMax < multiPv) {
      return `the engine offers MultiPV up to ${engine.multiPvMax}, the tournament needs ${multiPv}`;
    }
  }
  if (form.ponder && !engine.ponder) {
    return 'the engine has no Ponder option';
  }
  if (form.variant === 'chess960' && !engine.chess960) {
    return 'the engine has no UCI_Chess960 option, or its client is too old';
  }
  return null;
}

/** A lack in a few words, for the engine picker: "no MultiPV", "MultiPV up to 2", "no Ponder", "no Chess960". */
export function lackLabel(lack: string): string {
  const upTo = /MultiPV up to (\d+)/.exec(lack);
  if (upTo) {
    return `MultiPV up to ${upTo[1]}`;
  }
  return lack.includes('UCI_Chess960') ? 'no Chess960' : lack.replace(/^the engine has (no \w+) option$/, '$1');
}

/**
 * What each listed engine slot's engine lacks, by `client/engine`, for the engines its client announces now; a slot
 * whose engine is not announced is the server's to judge.
 */
export function slotLacks(form: TournamentForm, clients: ClientView[]): Map<string, string> {
  const lacks = new Map<string, string>();
  for (const slot of form.slots) {
    const engine = slot.engine && clients.find((client) => client.name === slot.engine!.client)?.engines.find((each) => each.name === slot.engine!.engine);
    const lack = engine ? engineLack(engine, form) : null;
    if (lack) {
      lacks.set(`${slot.engine!.client}/${slot.engine!.engine}`, lack);
    }
  }
  return lacks;
}

/** The form field of a server field. */
export function formField(field: string | null | undefined): string | null {
  const fields: Record<string, string> = {
    initialMs: 'seconds',
    chess960Positions: 'startFens',
    'adjudication.draw.fromMove': 'drawFromMove',
    'adjudication.draw.moves': 'drawMoves',
    'adjudication.draw.withinCp': 'drawWithin',
    'adjudication.win.moves': 'winMoves',
    'adjudication.win.atLeastCp': 'winMargin',
    'adjudication.maxMoves': 'maxMoves',
    'adjudication.tablebase.maxPieces': 'tablebasePieces',
    'swiss.rounds': 'swissRounds',
    openings: 'book',
    'openings.book': 'book',
    'openings.start': 'bookStart',
    'openings.plies': 'bookPlies',
  };
  if (field?.startsWith('slots') || field === 'timeOdds') {
    return 'slots';
  }
  if (field === 'timeControl' || field === 'timeControl.moveTimeMs') {
    return 'seconds';
  }
  if (field?.startsWith('timeControl.')) {
    return 'firstMoves';
  }
  return field ? (fields[field] ?? field) : null;
}

/** The clock fields of stored settings (F35): stage 1 in `seconds` and `incrementMs`, the move time with time per move. */
export function clockFormOf(settings: Pick<TournamentSettings, 'initialMs' | 'incrementMs' | 'timeControl'>): Pick<TournamentForm, 'seconds' | 'incrementMs' | 'clockType' | 'firstMoves' | 'stages'> {
  const control = settings.timeControl;
  if (control?.type === 'movetime') {
    return { clockType: 'movetime', seconds: String((control.moveTimeMs ?? control.initialMs) / 1000), incrementMs: '0', firstMoves: '', stages: [] };
  }
  const [first, ...rest] = control?.stages?.length ? control.stages : [{ moves: null, timeMs: settings.initialMs, incrementMs: settings.incrementMs }];
  return {
    clockType: 'clock',
    seconds: String(first.timeMs / 1000),
    incrementMs: String(first.incrementMs),
    firstMoves: first.moves == null ? '' : String(first.moves),
    stages: rest.map((stage) => ({ moves: stage.moves == null ? '' : String(stage.moves), seconds: String(stage.timeMs / 1000), incrementMs: String(stage.incrementMs) })),
  };
}

/** The most stages of a clock (F35, `TimeControl.MAX_STAGES`). */
export const MAX_STAGES = 5;

/**
 * The clock of the form as settings carry it (F35), with its problems added: base and increment alone stay
 * `initialMs`/`incrementMs`; stages with moves and time per move also send `timeControl`.
 */
export function clockOf(form: TournamentForm, problems: Record<string, string>): { initialMs: number; incrementMs: number; timeControl: TimeControl | null } {
  const number = (text: string) => (text.trim() === '' ? NaN : Number(text));
  const whole = (text: string) => (/^\d+$/.test(text.trim()) ? Number(text) : NaN);
  if (form.clockType === 'movetime') {
    const moveTimeMs = Math.round(number(form.seconds) * 1000);
    if (!(moveTimeMs >= 100 && moveTimeMs <= 600_000)) {
      problems.seconds = 'between 0.1 and 600 s';
    }
    return { initialMs: moveTimeMs, incrementMs: 0, timeControl: { type: 'movetime', moveTimeMs, initialMs: moveTimeMs, incrementMs: 0 } };
  }
  const initialMs = Math.round(number(form.seconds) * 1000);
  if (!(initialMs >= 1_000 && initialMs <= 6 * 3_600_000)) {
    problems.seconds = 'between 1 and 21600 s';
  }
  const incrementMs = Math.round(number(form.incrementMs));
  if (!(incrementMs >= 0 && incrementMs <= 60_000)) {
    problems.incrementMs = 'between 0 and 60000 ms';
  }
  if (form.firstMoves.trim() === '' && form.stages.length === 0) {
    return { initialMs, incrementMs, timeControl: null };
  }
  const moves = (text: string, field: string, last: boolean) => {
    if (text.trim() === '') {
      if (!last) {
        problems[field] = 'moves are needed before another stage';
      }
      return null;
    }
    const value = whole(text);
    if (!(value >= 1 && value <= 200)) {
      problems[field] = 'between 1 and 200 moves';
    }
    return value;
  };
  const stages = [{ moves: moves(form.firstMoves, 'firstMoves', form.stages.length === 0), timeMs: initialMs, incrementMs }];
  form.stages.forEach((stage, index) => {
    const timeMs = Math.round(number(stage.seconds) * 1000);
    if (!(timeMs >= 0 && timeMs <= 6 * 3_600_000)) {
      problems[`stage${index}.seconds`] = 'between 0 and 21600 s';
    }
    const increment = Math.round(number(stage.incrementMs));
    if (!(increment >= 0 && increment <= 60_000)) {
      problems[`stage${index}.incrementMs`] = 'between 0 and 60000 ms';
    }
    stages.push({ moves: moves(stage.moves, `stage${index}.moves`, index === form.stages.length - 1), timeMs, incrementMs: increment });
  });
  if (stages.length > MAX_STAGES) {
    problems.firstMoves = `at most ${MAX_STAGES} stages`;
  }
  return { initialMs, incrementMs, timeControl: { type: 'clock', stages, initialMs, incrementMs } };
}

/** The time odds the form sends (F35): every entrant with odds other than 100 %, with their problems added. */
export function oddsOf(form: TournamentForm, problems: Record<string, string>): Record<string, number> {
  const odds: Record<string, number> = {};
  const { timeControl, initialMs, incrementMs } = clockOf(form, {});
  const clock: TimeControl = timeControl ?? { initialMs, incrementMs };
  for (const [entrant, text] of Object.entries(form.timeOdds)) {
    if (text.trim() === '') {
      continue;
    }
    const percent = /^\d+$/.test(text.trim()) ? Number(text) : NaN;
    if (!(percent >= 25 && percent <= 400)) {
      problems[`odds.${entrant}`] = 'between 25 and 400 %';
      problems.slots ??= 'time odds between 25 and 400 %';
    } else if (percent !== 100) {
      odds[entrant] = percent;
      const scaledProblem = clockProblem(scaled(clock, percent));
      if (scaledProblem) {
        problems[`odds.${entrant}`] = `with these odds ${scaledProblem}`;
        problems.slots ??= `time odds: with these odds ${scaledProblem}`;
      }
    }
  }
  return odds;
}

/** The first limit a scaled clock breaks, as the server checks it (`TimeControl.problem` after odds), or null. */
function clockProblem(control: TimeControl): string | null {
  if (isMoveTime(control)) {
    const move = control.moveTimeMs ?? control.initialMs;
    return move < 100 ? 'the time per move is under 0.1 s' : move > 600_000 ? 'the time per move is over 600 s' : null;
  }
  for (const [index, stage] of stagesOf(control).entries()) {
    if (Number.isNaN(stage.timeMs) || Number.isNaN(stage.incrementMs)) {
      return null;
    }
    if (stage.timeMs > 6 * 3_600_000) {
      return 'a stage is over 6 h';
    }
    if (index === 0 && stage.timeMs < 100) {
      return 'the first stage is under 0.1 s';
    }
    if (stage.incrementMs > 60_000) {
      return 'an increment is over 60 s';
    }
  }
  return null;
}
