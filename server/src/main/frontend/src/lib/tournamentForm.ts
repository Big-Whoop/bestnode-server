import type { TournamentSettings } from './types';

/** The form's fields as typed: numbers as text, times in minutes and seconds. */
export interface TournamentForm {
  name: string;
  format: TournamentSettings['format'];
  roundMode: NonNullable<TournamentSettings['roundMode']>;
  minutes: string;
  incrementSeconds: string;
  multiPv: string;
  ponder: boolean;
  access: TournamentSettings['access'];
  allowedClients: string[];
  maxEntrants: string;
  absentMinutes: string;
  overtimeHours: string;
  startFens: string;
}

export const emptyForm: TournamentForm = {
  name: '',
  format: 'round-robin',
  roundMode: 'round-by-round',
  minutes: '1',
  incrementSeconds: '1',
  multiPv: '1',
  ponder: false,
  access: 'open',
  allowedClients: [],
  maxEntrants: '',
  absentMinutes: '10',
  overtimeHours: '0',
  startFens: '',
};

export function formOf(settings: TournamentSettings): TournamentForm {
  return {
    name: settings.name,
    format: settings.format,
    roundMode: settings.roundMode ?? 'available-opponents',
    minutes: String(settings.initialMs / 60_000),
    incrementSeconds: String(settings.incrementMs / 1000),
    multiPv: String(settings.multiPv),
    ponder: settings.ponder,
    access: settings.access,
    allowedClients: settings.allowedClients,
    maxEntrants: settings.maxEntrants == null ? '' : String(settings.maxEntrants),
    absentMinutes: String(settings.absentTimeoutMs / 60_000),
    overtimeHours: String((settings.overtimeMs ?? 0) / 3_600_000),
    startFens: settings.startFens.join('\n'),
  };
}

const FEN = /^[1-8pnbrqkPNBRQK]+(\/[1-8pnbrqkPNBRQK]+){7} [wb] (-|[KQkq]{1,4}) (-|[a-h][36]) \d+ \d+$/;

/** The settings of a form, or the problems by field, checked as the server checks them. */
export function settingsOf(form: TournamentForm): { settings?: TournamentSettings; problems: Record<string, string> } {
  const problems: Record<string, string> = {};
  const number = (text: string) => (text.trim() === '' ? NaN : Number(text));
  const name = form.name.trim();
  if (name.length < 1 || name.length > 80) {
    problems.name = 'between 1 and 80 characters';
  }
  const initialMs = Math.round(number(form.minutes) * 60_000);
  if (!(initialMs >= 1_000 && initialMs <= 6 * 3_600_000)) {
    problems.minutes = 'between 1 s and 6 h';
  }
  const incrementMs = Math.round(number(form.incrementSeconds) * 1000);
  if (!(incrementMs >= 0 && incrementMs <= 60_000)) {
    problems.incrementSeconds = 'between 0 and 60 s';
  }
  const multiPv = number(form.multiPv);
  if (!(Number.isInteger(multiPv) && multiPv >= 1 && multiPv <= 8)) {
    problems.multiPv = 'between 1 and 8';
  }
  const maxEntrants = form.maxEntrants.trim() === '' ? null : number(form.maxEntrants);
  if (maxEntrants != null && !(Number.isInteger(maxEntrants) && maxEntrants >= 2 && maxEntrants <= 64)) {
    problems.maxEntrants = 'between 2 and 64, or empty';
  }
  const absentTimeoutMs = Math.round(number(form.absentMinutes) * 60_000);
  if (!(absentTimeoutMs >= 60_000 && absentTimeoutMs <= 24 * 3_600_000)) {
    problems.absentMinutes = 'between 1 min and 24 h';
  }
  const overtimeMs = Math.round(number(form.overtimeHours) * 3_600_000);
  if (!(overtimeMs >= 0 && overtimeMs <= 7 * 24 * 3_600_000)) {
    problems.overtimeHours = 'between 0 and 168 h';
  }
  const startFens = form.startFens
    .split('\n')
    .map((line) => line.trim())
    .filter((line) => line !== '');
  const bad = startFens.find((fen) => !FEN.test(fen));
  if (bad) {
    problems.startFens = `not a FEN: ${bad}`;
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
      access: form.access,
      allowedClients: form.access === 'closed' ? form.allowedClients : [],
      maxEntrants,
      absentTimeoutMs,
      startFens,
      overtimeMs,
    },
  };
}

/** The form field of a server field. */
export function formField(field: string | null | undefined): string | null {
  const fields: Record<string, string> = {
    initialMs: 'minutes',
    incrementMs: 'incrementSeconds',
    absentTimeoutMs: 'absentMinutes',
    overtimeMs: 'overtimeHours',
  };
  return field ? (fields[field] ?? field) : null;
}
