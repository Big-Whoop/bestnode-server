// Parallel games per engine (F20, ADR 0032; F22, ADR 0035): the tournament's optional limit, an entry's games, an
// engine's details and the machine load of a game's sides. The engines' owners set the hard limits on their clients.
import type { Color, EngineView, EntryView, GameView, MachineLoad, Pairing, TournamentSettings } from './types';

/** `maxParallel` without a limit: the engines' owners' limits decide (F22; F20's `auto` reads so). */
export const NO_LIMIT = 0;

/** The choices of the form. */
export const PARALLEL_CHOICES: number[] = [NO_LIMIT, 1, 2, 3, 4, 6, 8, 12, 16, 24, 32];

/** The choices, with a current value set through the API that is not among them, so that a select shows it. */
export function parallelChoices(current: number | null | undefined): number[] {
  if (current == null || PARALLEL_CHOICES.includes(current)) return PARALLEL_CHOICES;
  return [...PARALLEL_CHOICES, current].sort((a, b) => a - b);
}

/** A choice in words: no limit or the number. */
export function parallelChoiceText(value: number): string {
  return value === NO_LIMIT ? "No limit (the engines' owners decide)" : value === 1 ? '1 (one game at a time)' : String(value);
}

/** The setting among the tournament's settings; settings stored before F20 play one game per engine at a time. */
export function maxParallelText(settings: Pick<TournamentSettings, 'maxParallel'>): string {
  const value = settings.maxParallel;
  if (value == null || value === 1) {
    return 'One game per engine at a time';
  }
  return value === NO_LIMIT ? "Games per engine at once: as the engines' owners allow" : `At most ${value} games per engine at once`;
}

/** The hint of a round-by-round tournament that allows parallel games. */
export function roundByRoundHint(roundMode: TournamentSettings['roundMode'], maxParallel: number): string | null {
  return roundMode === 'round-by-round' && maxParallel !== 1
    ? 'In round by round, an engine plays in parallel only the games of one encounter; with available opponents it plays games of several rounds.'
    : null;
}

/** How many games an entrant plays at the moment. */
export function gamesRunning(games: Pairing[], entrant: string): number {
  return games.filter((game) => game.status === 'playing' && (game.white === entrant || game.black === entrant)).length;
}

/** An entry's parallel games, for its row: `3 games running · up to 4 at once`; empty while it plays one at a time. */
export function entryParallelText(entry: Pick<EntryView, 'maxParallel'> | null | undefined, running: number): string {
  const most = entry?.maxParallel ?? 1;
  const parts = [running > 1 ? `${running} games running` : null, most > 1 ? `up to ${most} at once` : null].filter(Boolean);
  return parts.join(' · ');
}

/** The same, short, for the row beside the board: `3/4 games`; empty while it plays one at a time. */
export function entryParallelShort(entry: Pick<EntryView, 'maxParallel'> | null | undefined, running: number): string {
  const most = entry?.maxParallel ?? 1;
  return most > 1 ? `${running}/${most} games` : running > 1 ? `${running} games` : '';
}

/** Memory in MB as people read it: `290 MB`, `4.1 GB`. */
export function memoryText(mb: number): string {
  return mb < 1024 ? `${mb} MB` : `${(mb / 1024).toFixed(1)} GB`;
}

/** What an engine tells about itself: its measured footprint per game, `1 thread · 290 MB per game` (F22). */
export function engineDetailsText(engine: Pick<EngineView, 'footprint'>): string {
  const footprint = engine.footprint;
  if (!footprint) return '';
  return `${footprint.threads} thread${footprint.threads === 1 ? '' : 's'} · ${memoryText(footprint.memoryMb)} per game`;
}

/**
 * The machine load to show beside a side's name: while the game runs the load now, else the most there was; only
 * when more than this game's engine searched on its machine.
 */
export function loadBadge(game: Pick<GameView, 'status' | 'load'>, color: Color): number | null {
  const load: MachineLoad | undefined = game.status === 'running' ? game.load?.now : game.load?.peak;
  const value = load?.[color];
  return value != null && value > 1 ? value : null;
}

/** The badge's tooltip: games at once on the side's client (F22; busy engines before). */
export function loadTitle(value: number, running: boolean): string {
  return running
    ? `${value} games run at once on this engine's machine (this one included).`
    : `Up to ${value} games ran at once on this engine's machine while this game ran (this one included).`;
}
