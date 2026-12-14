import type { PauseMode, PauseView, WaitingGame } from './types';

/** A time of day as the viewer reads it, such as 03:12. */
export function clockTime(iso: string | null | undefined): string {
  if (!iso) {
    return '';
  }
  return new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

/** How a pause stops the tournaments, in words. */
export function modeText(mode: PauseMode): string {
  return mode === 'drain' ? 'after running games' : 'after current moves';
}

/** The badge's word: Paused once the pause has taken effect, Pausing before. */
export function pauseWord(pause: PauseView): string {
  return pause.reached ? 'Paused' : 'Pausing';
}

const games = (n: number, what: string) => `${n} ${n === 1 ? 'game' : 'games'} ${what}`;

/** What a pause does now, in one sentence: who set it, when, and how far it has taken effect. */
export function pauseLine(pause: PauseView, time: (iso: string) => string = clockTime): string {
  const state = pause.reached
    ? pause.mode === 'freeze'
      ? pause.held > 0
        ? `${games(pause.held, 'held')}, their clocks stand still and the engines stay loaded.`
        : 'no game is running and none starts.'
      : 'no game is running and none starts.'
    : pause.mode === 'freeze'
      ? `${games(pause.running, 'still to finish the move under way')}${pause.held > 0 ? `, ${games(pause.held, 'held')}` : ''}.`
      : `${games(pause.running, 'still running')}; no new game starts.`;
  const who = pause.by ? ` by ${pause.by}` : '';
  const what = pause.scope === 'site' ? 'Every tournament is' : 'This tournament is';
  return `${what} ${pause.reached ? 'paused' : 'pausing'} ${modeText(pause.mode)}, set${who} at ${time(pause.since)}: ${state}`;
}

/** The held games that wait for their engines after a resume, in one sentence each. */
export function waitingLines(waiting: WaitingGame[]): string[] {
  return waiting.map((game) =>
    game.clients.length > 0
      ? `Game ${game.label} waits for ${game.clients.join(' and ')} to come back; its clocks stand still until then.`
      : `Game ${game.label} goes on as soon as both engines are ready.`,
  );
}

/** The modes an admin can still choose: a stronger one than the pause there is, or either without one. */
export function pauseChoices(current: PauseMode | null | undefined): PauseMode[] {
  if (current === 'freeze') {
    return [];
  }
  return current === 'drain' ? ['freeze'] : ['drain', 'freeze'];
}
