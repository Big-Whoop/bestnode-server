import { t } from '@/lib/i18n';
import { displayNames } from '@/lib/names';
import type { Slot, TournamentSettings, TournamentView } from '@/lib/types';

/** Who meets whom (F17). */
export const FORMATS: Readonly<Record<'round-robin' | 'gauntlet' | 'swiss', string>> = {
  get 'round-robin'() {
    return t('format.round-robin');
  },
  get gauntlet() {
    return t('format.gauntlet');
  },
  get swiss() {
    return t('format.swiss');
  },
};

/** The most rounds a Swiss may ask for (F36). */
export const MAX_SWISS_ROUNDS = 30;

/** A Swiss's default rounds for `entrants` entries (F36): ceil(log2 n) + 2. */
export function defaultSwissRounds(entrants: number): number {
  return Math.ceil(Math.log2(Math.max(entrants, 2))) + 2;
}

/** The rounds a Swiss plays (F36): the asked or default rounds, at most one fewer than the entries, at least 1. */
export function swissRounds(settings: Pick<TournamentSettings, 'swiss'>, entrants: number): number {
  const asked = settings.swiss?.rounds ?? defaultSwissRounds(entrants);
  return Math.max(1, Math.min(asked, entrants - 1));
}

/** The games of one encounter, 1 or 2; settings stored before F17 have none and play 1. */
export function encounterGames(settings: Pick<TournamentSettings, 'gamesPerEncounter'>): number {
  return settings.gamesPerEncounter ?? 1;
}

/** How often the schedule is played; settings stored before F17 play it once. */
export function cycleCount(settings: Pick<TournamentSettings, 'cycles'>): number {
  return settings.cycles ?? 1;
}

/** The games per encounter that have a name: a double round robin, a triple gauntlet. */
const MULTIPLES = [2, 3, 4];

/**
 * The schedule in words (F17): `Double round robin · 3 cycles`, `Round robin · 6 games`, or `Double gauntlet: Stockfish vs 5`. One game
 * and one cycle are not mentioned; `challengers` are the challengers' names, `field` the number of the others.
 */
export function scheduleText(
  settings: Pick<TournamentSettings, 'format' | 'gamesPerEncounter' | 'cycles' | 'swiss'>,
  challengers: string[] = [],
  field = 0,
): string {
  const games = encounterGames(settings);
  const cycles = cycleCount(settings);
  if (settings.format === 'swiss') {
    const rounds = settings.swiss?.rounds ?? (field > 1 ? defaultSwissRounds(field) : null);
    const shown = rounds != null && field > 1 ? Math.min(rounds, field - 1) : rounds;
    return [
      FORMATS.swiss,
      shown != null ? t('schedule.rounds', { count: shown }) : null,
      games > 1 ? t('schedule.games', { count: games }) : null,
    ]
      .filter(Boolean)
      .join(' · ');
  }
  // two games per encounter is a double round robin (or gauntlet), not "· 2 games" (Peter 2026-12-16)
  const times = MULTIPLES.includes(games);
  const format = settings.format === 'gauntlet' ? 'gauntlet' : 'round-robin';
  const kind = times ? t(`schedule.kind.${format}.${games as 2 | 3 | 4}`) : FORMATS[format];
  const shown =
    format === 'gauntlet' && challengers.length > 0
      ? t('schedule.gauntletVs', { kind, challengers: challengers.join(', '), field: String(field) })
      : kind;
  return [shown, games > 1 && !times ? t('schedule.games', { count: games }) : null, cycles > 1 ? t('schedule.cycles', { count: cycles }) : null]
    .filter(Boolean)
    .join(' · ');
}

/** The games a schedule has, byes not counted (F17): `entrants` entries of which `challengers` challengers. */
export function totalGames(
  settings: Pick<TournamentSettings, 'format' | 'gamesPerEncounter' | 'cycles' | 'swiss'>,
  entrants: number,
  challengers: number,
): number {
  if (settings.format === 'swiss') {
    return entrants < 2 ? 0 : swissRounds(settings, entrants) * Math.floor(entrants / 2) * encounterGames(settings);
  }
  const encounters = settings.format === 'gauntlet' ? challengers * (entrants - challengers) : (entrants * (entrants - 1)) / 2;
  return encounters * encounterGames(settings) * cycleCount(settings);
}

/** The schedule's size before the start, from the slots: `2 challengers × 5 field · 20 games per cycle · 1000 games`. */
export function sizeText(settings: Pick<TournamentSettings, 'format' | 'gamesPerEncounter' | 'cycles' | 'slots' | 'openSlots' | 'swiss'>): string {
  const entrants = settings.slots.length + (settings.openSlots ?? 0);
  const challengers = settings.format === 'gauntlet' ? settings.slots.filter((slot: Slot) => slot.challenger).length : 0;
  const total = totalGames(settings, entrants, challengers);
  const cycles = cycleCount(settings);
  const perCycle = total / cycles;
  const who =
    settings.format === 'gauntlet'
      ? t('schedule.challengers', { count: challengers, field: entrants - challengers })
      : t('schedule.entries', { count: entrants });
  return [who, cycles > 1 ? t('schedule.perCycle', { count: perCycle }) : null, t('schedule.games', { count: total })]
    .filter(Boolean)
    .join(' · ');
}

/** The cycle of a round, from 1; `roundsPerCycle` 0 (before the start) gives 1. */
export function cycleOf(round: number, roundsPerCycle: number): number {
  return roundsPerCycle > 0 ? Math.floor((round - 1) / roundsPerCycle) + 1 : 1;
}

/** The round within its cycle, from 1. */
export function roundInCycle(round: number, roundsPerCycle: number): number {
  return roundsPerCycle > 0 ? ((round - 1) % roundsPerCycle) + 1 : round;
}

const HALVES: Record<string, number> = { '1': 2, '½': 1, '0': 0, '+': 2, '−': 0 };

/** The share of the points won in a crosstable cell, 0 to 1; null without a result. */
export function crossShare(results: string[]): number | null {
  if (results.length === 0) {
    return null;
  }
  return results.reduce((sum, result) => sum + (HALVES[result] ?? 0), 0) / (2 * results.length);
}

/** The same results seen from the other side: `1` ↔ `0`, `+` ↔ `−`. */
export function inverted(results: string[]): string[] {
  const other: Record<string, string> = { '1': '0', '0': '1', '½': '½', '+': '−', '−': '+' };
  return results.map((result) => other[result] ?? result);
}

/**
 * A crosstable cell (F17): up to two games each result as before (`1 ½`); more as the score, `7½/12`, with
 * `+5 =5 −2` below it.
 */
export function crossCell(results: string[]): { text: string; detail?: string } {
  if (results.length <= 2) {
    return { text: results.join(' ') };
  }
  const halves = results.reduce((sum, result) => sum + (HALVES[result] ?? 0), 0);
  const whole = Math.floor(halves / 2);
  const score = halves % 2 === 1 ? (whole === 0 ? '½' : `${whole}½`) : String(whole);
  const wins = results.filter((result) => result === '1' || result === '+').length;
  const draws = results.filter((result) => result === '½').length;
  const losses = results.length - wins - draws;
  return { text: `${score}/${results.length}`, detail: `+${wins} =${draws} −${losses}` };
}

/** The entrants of a gauntlet's challenger slots (F17), in entry order; none in a round robin. */
export function challengersOf(view: { settings: TournamentSettings; entries: { id: string; slot?: string | null; status: string }[] }): string[] {
  if (view.settings.format !== 'gauntlet') {
    return [];
  }
  const marked = new Set(view.settings.slots.filter((slot) => slot.challenger && slot.id).map((slot) => slot.id));
  return view.entries.filter((entry) => entry.slot != null && marked.has(entry.slot)).map((entry) => entry.id);
}

/** The schedule of a tournament in words, with a gauntlet's challengers by their short names (F17). */
export function gauntletText(view: Pick<TournamentView, 'settings' | 'entries'>): string {
  const active = view.entries.filter((entry) => entry.status === 'active');
  const challengers = challengersOf(view).filter((id) => active.some((entry) => entry.id === id));
  const name = displayNames(view.entries);
  if (view.settings.format === 'swiss') {
    // a Swiss's rounds are fixed by the entries at the start, withdrawn ones included (F36)
    return scheduleText(view.settings, [], view.entries.filter((entry) => entry.status !== 'removed').length);
  }
  return scheduleText(view.settings, challengers.map(name), active.length - challengers.length);
}
