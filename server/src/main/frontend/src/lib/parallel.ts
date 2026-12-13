// Parallel games per engine (F20, ADR 0032): the tournament's setting, an entry's games, an engine's details and the
// machine load of a game's sides.
import type { Color, EngineView, EntryView, GameView, MachineLoad, Pairing, TournamentSettings } from './types';

/** `maxParallel` for automatic: half the cores of each engine's machine, 1 to 4. */
export const AUTO_PARALLEL = 0;

/** The choices of the form and of the owner's control while the tournament runs. */
export const PARALLEL_CHOICES: number[] = [AUTO_PARALLEL, 1, 2, 3, 4, 6, 8, 12, 16, 24, 32];

/** The choices, with a current value set through the API that is not among them, so that a select shows it. */
export function parallelChoices(current: number | null | undefined): number[] {
  if (current == null || PARALLEL_CHOICES.includes(current)) return PARALLEL_CHOICES;
  return [...PARALLEL_CHOICES, current].sort((a, b) => a - b);
}

/** A choice in words: `auto` or the number. */
export function parallelChoiceText(value: number): string {
  return value === AUTO_PARALLEL ? 'Auto (half the cores, 1 to 4)' : value === 1 ? '1 (one game at a time)' : String(value);
}

/** The setting among the tournament's settings; settings stored before F20 play one game per engine at a time. */
export function maxParallelText(settings: Pick<TournamentSettings, 'maxParallel'>): string {
  const value = settings.maxParallel;
  if (value == null || value === 1) {
    return 'One game per engine at a time';
  }
  return value === AUTO_PARALLEL ? 'Games per engine at once: auto' : `Up to ${value} games per engine at once`;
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

/** What an engine tells about itself: `1 thread · 256 MB · up to 6 games at once`. */
export function engineDetailsText(engine: Pick<EngineView, 'threads' | 'hashMb' | 'parallel'>): string {
  return [
    engine.threads != null ? `${engine.threads} thread${engine.threads === 1 ? '' : 's'}` : null,
    engine.hashMb != null ? `${engine.hashMb} MB` : null,
    engine.parallel != null ? (engine.parallel === 1 ? 'one game at a time' : `up to ${engine.parallel} games at once`) : null,
  ]
    .filter(Boolean)
    .join(' · ');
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

/** The badge's tooltip. */
export function loadTitle(value: number, running: boolean): string {
  return running
    ? `${value} engines search at once on this engine's machine (this one included).`
    : `Up to ${value} engines searched at once on this engine's machine while this game ran (this one included).`;
}
