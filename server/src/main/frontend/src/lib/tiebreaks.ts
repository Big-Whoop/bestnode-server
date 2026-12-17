import { has, t } from './i18n';
import type { Format, Standing, StandingsColumn } from './types';

/** The tiebreaks an owner may choose (F38), as the server's `Tiebreak` names them. */
export const TIEBREAKS: StandingsColumn[] = (
  [
    'sonneborn-berger',
    'direct-encounter',
    'wins',
    'wins-black',
    'games-black',
    'buchholz',
    'buchholz-cut-1',
    'median-buchholz',
    'progressive',
    'koya',
  ] as const
).map((key) => ({
  key,
  get label() {
    return t(`tiebreak.${key}.label`);
  },
  get name() {
    return t(`tiebreak.${key}.name`);
  },
}));

/** A standings column the server names, in the chosen language where the key has a text (F48). */
export function columnShown(column: StandingsColumn): StandingsColumn {
  const label = `tiebreak.${column.key}.label`;
  const name = `tiebreak.${column.key}.name`;
  return { ...column, label: has(label) ? t(label) : column.label, name: has(name) ? t(name) : column.name };
}

/** The most tiebreaks a tournament may have (F38). */
export const MAX_TIEBREAKS = 5;

/** A format's tiebreaks when the owner chose none (F38). */
export function defaultTiebreaks(format: Format): string[] {
  switch (format) {
    case 'gauntlet':
      return ['sonneborn-berger', 'wins'];
    case 'swiss':
      return ['buchholz-cut-1', 'buchholz', 'sonneborn-berger', 'direct-encounter', 'wins'];
    default:
      return ['sonneborn-berger', 'direct-encounter', 'wins'];
  }
}

/** The short labels of tiebreaks, "SB, DE, W"; "points only" for none. */
export function tiebreakLabels(keys: string[]): string {
  return keys.length === 0 ? t('tiebreak.none') : keys.map((key) => TIEBREAKS.find((each) => each.key === key)?.label ?? key).join(', ');
}

/**
 * A tiebreak value as the standings show it (F38): halves as ½, quarters with two decimals, whole numbers plain;
 * nothing for a direct encounter that does not apply.
 */
export function formatTiebreak(value: number | null | undefined): string {
  if (value == null) {
    return '';
  }
  const whole = Math.floor(value);
  const rest = value - whole;
  if (Math.abs(rest) < 1e-9) {
    return String(whole);
  }
  if (Math.abs(rest - 0.5) < 1e-9) {
    return whole === 0 ? '½' : `${whole}½`;
  }
  return value.toFixed(2);
}

/**
 * For each row, the index of the tiebreak that put it below the row above, or -1: the first row, a row with fewer
 * points, a shared place, or rows of different groups (F17 gauntlet tables).
 */
export function decidingTiebreaks(standings: Standing[], columns: StandingsColumn[]): number[] {
  return standings.map((standing, at) => {
    const above = at > 0 ? standings[at - 1] : null;
    if (!above || above.points !== standing.points || (above.group ?? null) !== (standing.group ?? null)) {
      return -1;
    }
    if (standing.shared && above.place === standing.place) {
      return -1;
    }
    for (let index = 0; index < columns.length; index++) {
      const mine = standing.tiebreaks?.[index] ?? null;
      const theirs = above.tiebreaks?.[index] ?? null;
      if ((mine ?? 0) !== (theirs ?? 0)) {
        return index;
      }
    }
    return -1;
  });
}
