import { shortNames } from '@/lib/names';
import type { Slot, TournamentSettings, TournamentView } from '@/lib/types';

/** Who meets whom (F17). */
export const FORMATS = { 'round-robin': 'Round robin', gauntlet: 'Gauntlet' } as const;

/** The games of one encounter, 1 or 2; settings stored before F17 have none and play 1. */
export function encounterGames(settings: Pick<TournamentSettings, 'gamesPerEncounter'>): number {
  return settings.gamesPerEncounter ?? 1;
}

/** How often the schedule is played; settings stored before F17 play it once. */
export function cycleCount(settings: Pick<TournamentSettings, 'cycles'>): number {
  return settings.cycles ?? 1;
}

/**
 * The schedule in words (F17): `Round robin · 2 games · 3 cycles`, or `Gauntlet: Stockfish vs 5 · 2 games`. One game
 * and one cycle are not mentioned; `challengers` are the challengers' names, `field` the number of the others.
 */
export function scheduleText(
  settings: Pick<TournamentSettings, 'format' | 'gamesPerEncounter' | 'cycles'>,
  challengers: string[] = [],
  field = 0,
): string {
  const games = encounterGames(settings);
  const cycles = cycleCount(settings);
  const format =
    settings.format === 'gauntlet'
      ? challengers.length > 0
        ? `Gauntlet: ${challengers.join(', ')} vs ${field}`
        : 'Gauntlet'
      : FORMATS[settings.format] ?? FORMATS['round-robin'];
  return [format, games > 1 ? `${games} games` : null, cycles > 1 ? `${cycles} cycles` : null].filter(Boolean).join(' · ');
}

/** The games a schedule has, byes not counted (F17): `entrants` entries of which `challengers` challengers. */
export function totalGames(
  settings: Pick<TournamentSettings, 'format' | 'gamesPerEncounter' | 'cycles'>,
  entrants: number,
  challengers: number,
): number {
  const encounters = settings.format === 'gauntlet' ? challengers * (entrants - challengers) : (entrants * (entrants - 1)) / 2;
  return encounters * encounterGames(settings) * cycleCount(settings);
}

/** The schedule's size before the start, from the slots: `2 challengers × 5 field · 20 games per cycle · 1000 games`. */
export function sizeText(settings: Pick<TournamentSettings, 'format' | 'gamesPerEncounter' | 'cycles' | 'slots' | 'openSlots'>): string {
  const entrants = settings.slots.length + (settings.openSlots ?? 0);
  const challengers = settings.format === 'gauntlet' ? settings.slots.filter((slot: Slot) => slot.challenger).length : 0;
  const total = totalGames(settings, entrants, challengers);
  const cycles = cycleCount(settings);
  const perCycle = total / cycles;
  const who =
    settings.format === 'gauntlet' ? `${challengers} challenger${challengers === 1 ? '' : 's'} × ${entrants - challengers} field` : `${entrants} entries`;
  return [who, cycles > 1 ? `${perCycle} games per cycle` : null, `${total} game${total === 1 ? '' : 's'}`].filter(Boolean).join(' · ');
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

/** The same results seen from the other side: `1` ↔ `0`, `+` ↔ `−`. */
export function inverted(results: string[]): string[] {
  const other: Record<string, string> = { '1': '0', '0': '1', '½': '½', '+': '−', '−': '+' };
  return results.map((result) => other[result] ?? result);
}

/**
 * A crosstable cell (F17): up to two games each result as before (`1 ½`); more as the score, `7½/12`, with
 * `+5 =5 −2` as its title.
 */
export function crossCell(results: string[]): { text: string; title?: string } {
  if (results.length <= 2) {
    return { text: results.join(' ') };
  }
  const halves = results.reduce((sum, result) => sum + (HALVES[result] ?? 0), 0);
  const whole = Math.floor(halves / 2);
  const score = halves % 2 === 1 ? (whole === 0 ? '½' : `${whole}½`) : String(whole);
  const wins = results.filter((result) => result === '1' || result === '+').length;
  const draws = results.filter((result) => result === '½').length;
  const losses = results.length - wins - draws;
  return { text: `${score}/${results.length}`, title: `+${wins} =${draws} −${losses}` };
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
  const name = shortNames(view.entries.map((entry) => entry.id));
  return scheduleText(view.settings, challengers.map(name), active.length - challengers.length);
}
