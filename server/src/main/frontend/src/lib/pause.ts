import { locale, t } from './i18n';
import type { PauseMode, PauseView, WaitingGame } from './types';

/** A time of day as the viewer reads it, such as 03:12. */
export function clockTime(iso: string | null | undefined): string {
  if (!iso) {
    return '';
  }
  return new Date(iso).toLocaleTimeString(locale(), { hour: '2-digit', minute: '2-digit' });
}

/** How a pause stops the tournaments, in words. */
export function modeText(mode: PauseMode): string {
  return mode === 'drain' ? t('pause.mode.drain') : t('pause.mode.freeze');
}

/** The badge's word: Paused once the pause has taken effect, Pausing before. */
export function pauseWord(pause: PauseView): string {
  return pause.reached ? t('pause.word.paused') : t('pause.word.pausing');
}

/** What a pause does now, in one sentence: who set it, when, and how far it has taken effect. */
export function pauseLine(pause: PauseView, time: (iso: string) => string = clockTime): string {
  const state = pause.reached
    ? pause.mode === 'freeze'
      ? pause.held > 0
        ? t('pause.state.held', { held: t('pause.games.held', { count: pause.held }) })
        : t('pause.state.none')
      : t('pause.state.none')
    : pause.mode === 'freeze'
      ? pause.held > 0
        ? t('pause.state.finishingHeld', {
            finishing: t('pause.games.finishing', { count: pause.running }),
            held: t('pause.games.held', { count: pause.held }),
          })
        : t('pause.state.finishing', { finishing: t('pause.games.finishing', { count: pause.running }) })
      : t('pause.state.running', { running: t('pause.games.running', { count: pause.running }) });
  const what = t(`pause.what.${pause.scope === 'site' ? 'site' : 'tournament'}.${pause.reached ? 'paused' : 'pausing'}`);
  if (pause.scope === 'update') {
    return t('pause.lineUpdate', { state });
  }
  const params = { what, mode: modeText(pause.mode), time: time(pause.since), state };
  return pause.by ? t('pause.lineBy', { ...params, by: pause.by }) : t('pause.line', params);
}

/** The held games that wait for their engines after a resume, in one sentence each. */
export function waitingLines(waiting: WaitingGame[]): string[] {
  return waiting.map((game) =>
    game.clients.length > 0
      ? t('pause.waiting.clients', { label: game.label, clients: andList(game.clients) })
      : t('pause.waiting.ready', { label: game.label }),
  );
}

/** "A and B", or "A, B and C", in the chosen language. */
export function andList(items: string[]): string {
  return new Intl.ListFormat(locale(), { type: 'conjunction' }).format(items);
}

/** The modes an admin can choose: the other one while paused (the mode may change at any time), else either. */
export function pauseChoices(current: PauseMode | null | undefined): PauseMode[] {
  return (['drain', 'freeze'] as PauseMode[]).filter((mode) => mode !== current);
}
