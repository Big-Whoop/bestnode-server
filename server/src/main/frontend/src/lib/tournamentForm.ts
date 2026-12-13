import type { ClientView, EngineView, Slot, TournamentSettings, Variant } from './types';

/** The form's fields as typed: numbers as text, the time in seconds and the increment in milliseconds. */
export interface TournamentForm {
  name: string;
  format: TournamentSettings['format'];
  roundMode: NonNullable<TournamentSettings['roundMode']>;
  seconds: string;
  incrementMs: string;
  multiPv: string;
  ponder: boolean;
  visibility: TournamentSettings['visibility'];
  /** The owner's engines and the invited users, in order; a slot keeps its id so that its entry stays. */
  slots: Slot[];
  openSlots: string;
  variant: Variant;
  /** FENs one per line; in Chess960 also position numbers, separated by commas or one per line. */
  startFens: string;
}

export const emptyForm: TournamentForm = {
  name: '',
  format: 'round-robin',
  roundMode: 'round-by-round',
  seconds: '60',
  incrementMs: '1000',
  multiPv: '1',
  ponder: false,
  visibility: 'public',
  slots: [],
  openSlots: '0',
  variant: 'standard',
  startFens: '',
};

/**
 * The form of a tournament's settings; `clone` drops the slots' ids (the clone's slots are new) and the engine slots
 * of someone else's engines, since only the owner's own engines go into engine slots.
 */
export function formOf(settings: TournamentSettings, clone?: { owner: string | null }): TournamentForm {
  const slots = clone
    ? settings.slots
        .filter((slot) => slot.user != null || clone.owner == null || slot.engine?.client.startsWith(`${clone.owner}/`))
        .map(({ engine, user }) => (engine ? { engine } : { user }))
    : settings.slots;
  return {
    name: settings.name,
    format: settings.format,
    roundMode: settings.roundMode ?? 'available-opponents',
    seconds: String(settings.initialMs / 1000),
    incrementMs: String(settings.incrementMs),
    multiPv: String(settings.multiPv),
    ponder: settings.ponder,
    visibility: settings.visibility ?? 'public',
    slots,
    openSlots: String(settings.openSlots ?? 0),
    variant: settings.variant ?? 'standard',
    startFens: settings.chess960Positions?.length ? settings.chess960Positions.join(', ') : settings.startFens.join('\n'),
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
  const initialMs = Math.round(number(form.seconds) * 1000);
  if (!(initialMs >= 1_000 && initialMs <= 6 * 3_600_000)) {
    problems.seconds = 'between 1 and 21600 s';
  }
  const incrementMs = Math.round(number(form.incrementMs));
  if (!(incrementMs >= 0 && incrementMs <= 60_000)) {
    problems.incrementMs = 'between 0 and 60000 ms';
  }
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
  const slots = form.slots
    .map((slot) => (slot.user != null ? { ...slot, user: slot.user.trim() } : slot))
    .filter((slot) => slot.engine != null || (slot.user != null && slot.user !== ''));
  const { startFens, chess960Positions, problem } = positionsOf(form);
  if (problem) {
    problems.startFens = problem;
  }
  if (Object.keys(problems).length > 0) {
    return { problems };
  }
  return {
    problems,
    settings: {
      name,
      format: form.format,
      roundMode: form.roundMode,
      initialMs,
      incrementMs,
      multiPv,
      ponder: form.ponder,
      visibility: form.visibility,
      slots,
      openSlots,
      startFens,
      variant: form.variant,
      chess960Positions,
    },
  };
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
  };
  if (field?.startsWith('slots')) {
    return 'slots';
  }
  return field ? (fields[field] ?? field) : null;
}
