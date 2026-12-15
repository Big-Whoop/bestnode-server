import type { Standing, StandingsColumn } from './types';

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
