import { t } from '@/lib/i18n';
import { useEffect, useState } from 'react';
import { kinds } from '@/lib/arrows';
import { formatClock, remaining } from '@/lib/clock';
import { lineRows } from '@/lib/gameState';
import { formatElo, formatError } from '@/lib/elo';
import { ownerLine } from '@/lib/names';
import { loadTitle } from '@/lib/parallel';
import { numberedLine } from '@/lib/positions';
import { count, formatCp, formatScore, formatWdl } from '@/lib/score';
import type { Analysis, Clocks, Color, Competitor, PonderView, Standing } from '@/lib/types';
import { cn } from '@/lib/utils';

/** The height of a side's lines below the board: rows of 0.875rem, its padding and border. */
export function linesHeight(rows: number): string {
  return `calc(${rows} * 0.875rem + 0.625rem)`;
}

/** The analysis a side shows: its ponder analysis while it ponders, else its own. */
function shownOf(analysis: Analysis | null, ponder?: PonderView | null): Analysis | null {
  return ponder ? ponder.analysis : analysis;
}

/**
 * A side's bar in the colour of its pieces, half the board's width, above the board beside the other side's:
 * White's player on the left and clock on the right, Black's mirrored, so the clocks meet in the middle. The
 * player in three rows (F23: the name it is shown under, `user · client`, and its place and Elo estimate in the
 * game's tournament as the standings are now; no colour dot, the bar's colour is the side), beside it behind a hairline the engine's
 * numbers for its best line in four small rows (cp, wdl, nps, depth); the clock as high as the bar leaves it above
 * the tolerance budget for moves its client reports late (F12), which sits under it, halfway between the clock
 * and the bar's edge, flush with the clock's outer edge (right for White, left for Black). Where the
 * bars have no room beside each other (a phone, a tablet) White's is above the board and Black's below it, each as
 * wide as the column and both the same way round (GamePage).
 * The three columns line up: the tops of the first rows' capitals with the clock's top, the baselines of the
 * last rows with the budget's (text-box trimmed to cap height and baseline). The running clock ticks every
 * 100 ms and its bar pulses gently.
 */
export function PlayerBar({
  color,
  competitor,
  name,
  clocks,
  clocksAt,
  analysis,
  ponder,
  load,
  loadRunning = false,
  standing,
  toControl,
  odds,
  beside,
}: {
  color: Color;
  competitor: Competitor;
  /** The side's short name; the whole entrant is in the tooltip. */
  name: string;
  clocks: Clocks;
  clocksAt: number;
  analysis: Analysis | null;
  ponder?: PonderView | null;
  /** The engines searching at once on this side's machine (F20), shown as a badge only above 1. */
  load?: number | null;
  /** Whether `load` is the load now (the game runs) or the most there was. */
  loadRunning?: boolean;
  /** The side's line in its tournament's standings now (F23); absent outside a tournament. */
  standing?: Pick<Standing, 'place' | 'shared' | 'elo' | 'eloError'> | null;
  /** "12 moves to the control" in a stage with moves (F35), shown under the clock; absent otherwise. */
  toControl?: string | null;
  /** The side's time odds, "×2: 120+2" (F35); absent without odds. */
  odds?: string | null;
  /** Whether the other side's bar is beside it, not on the other side of the board. */
  beside: boolean;
}) {
  const running = clocks.running === color;
  const [now, setNow] = useState(() => performance.now());
  useEffect(() => {
    if (!running) {
      return undefined;
    }
    const timer = window.setInterval(() => setNow(performance.now()), 100);
    return () => window.clearInterval(timer);
  }, [running]);
  const ms = remaining(clocks, color, clocksAt, running ? now : clocksAt);
  const budget = color === 'white' ? clocks.whiteBudgetMs : clocks.blackBudgetMs;
  const mirrored = beside && color === 'black';

  const shown = shownOf(analysis, ponder);
  const best = shown ? [...shown.lines].sort((a, b) => a.rank - b.rank)[0] : undefined;
  const stats = [
    { text: (best && formatCp(best.score, shown!.color)) || 'cp –', strong: true },
    { text: (best && formatWdl(best.score, shown!.color)) || 'wdl –' },
    { text: `nps ${count(best?.nps)}`, title: `nodes ${count(best?.nodes)}` },
    { text: `depth ${best?.depth ?? '–'}/${best?.selDepth ?? '–'}` },
  ];

  return (
    <div
      className={cn(
        'player-bar flex min-w-0 items-stretch gap-x-2 rounded-lg px-2',
        beside ? 'h-[4.125rem] flex-1 py-2' : 'h-14 py-1.5',
        mirrored && 'flex-row-reverse',
        color === 'white' ? 'player-bar-white' : 'player-bar-black',
      )}
      data-turn={running || undefined}
    >
      <div className={cn('flex min-w-0 shrink flex-col justify-between', mirrored && 'text-right')}>
        <div className={cn('flex min-w-0 items-center gap-2 font-medium', mirrored && 'flex-row-reverse')}>
          <span className="[text-box:trim-both_cap_alphabetic] min-w-0 overflow-x-clip overflow-y-visible text-ellipsis whitespace-nowrap" title={nameTitle(competitor)}>
            {name}
          </span>
          {load != null && (
            <span className="text-muted-foreground shrink-0 text-xs tabular-nums" title={loadTitle(load, loadRunning)} data-load>
              ×{load}
            </span>
          )}
        </div>
        <div className="[text-box:trim-both_cap_alphabetic] text-muted-foreground overflow-x-clip overflow-y-visible text-xs text-ellipsis whitespace-nowrap" title={competitor.client}>
          {ownerLine(competitor.client)}
        </div>
        <div
          className="[text-box:trim-both_cap_alphabetic] text-muted-foreground overflow-x-clip overflow-y-visible text-xs text-ellipsis whitespace-nowrap"
          title={standing ? t('player.standingTitle') : undefined}
          data-standing={standing ? '' : undefined}
        >
          {standing ? standingText(standing) : odds ? '' : '\u00a0'}
          {odds && (
            <span title={t('player.oddsTitle')} data-odds>
              {standing ? ' · ' : ''}
              {odds}
            </span>
          )}
        </div>
      </div>
      <div
        className={cn(
          'flex w-[5.25rem] shrink-0 flex-col justify-between overflow-x-clip border-border text-[10px] tabular-nums whitespace-nowrap',
          mirrored ? 'border-r pr-2 text-right' : 'border-l pl-2',
        )}
        aria-label={t('player.statsLabel', { side: t(`common.side.${color}`) })}
        title={ponder ? t('player.pondering', { move: ponder.san }) : undefined}
      >
        {stats.map((stat) => (
          <span
            key={stat.text.split(' ')[0]}
            className={cn('[text-box:trim-both_cap_alphabetic] overflow-x-clip overflow-y-visible text-ellipsis whitespace-nowrap', stat.strong ? 'font-semibold' : 'text-muted-foreground')}
            title={stat.title}
          >
            {stat.text}
          </span>
        ))}
      </div>
      {/* Keeps the engine figures at least 10px off the clock: longer names are cut instead. */}
      <div className="min-w-2.5 flex-1" />
      <div className={cn('flex shrink-0 flex-col items-end', mirrored && 'items-start')}>
        <div
          className={cn(
            'flex min-h-0 flex-1 items-center rounded-md px-2 font-mono text-[1.75rem] leading-none tabular-nums',
            running ? 'bg-info-strong text-info-foreground' : 'bg-muted',
          )}
          aria-label={`${color} clock`}
        >
          <span className="[text-box:trim-both_cap_alphabetic]">{formatClock(ms)}</span>
        </div>
        {(budget != null || toControl) && (
          <span
            className={cn('mt-2 flex gap-2 [text-box:trim-both_cap_alphabetic]', mirrored && 'flex-row-reverse')}
          >
            {toControl && (
              <span className="text-muted-foreground text-[10px] tabular-nums whitespace-nowrap" aria-label={t('player.toControlLabel', { side: t(`common.side.${color}`) })} data-to-control>
                {toControl}
              </span>
            )}
            {budget != null && (
          <span
            className="[text-box:trim-both_cap_alphabetic] text-muted-foreground font-mono text-[10px] tabular-nums"
            title={t('player.toleranceTitle')}
            aria-label={t('player.toleranceLabel', { side: t(`common.side.${color}`) })}
          >
            ±{(budget / 1000).toFixed(2)} s
          </span>
            )}
          </span>
        )}
      </div>
    </div>
  );
}

/**
 * A side's lines, in the colour of its pieces beside the other side's or, where there is no room for
 * that, under its own side's bar: two lines a row, as
 * many rows as the most lines the game had need (MultiPV 1 or 2 one row, 3 or 4 two, ...), all the same tiny
 * size, each cut where it overflows. Each line starts with its rank (MultiPV) in place of the move number of
 * its first move, which is the same in every line. The score is coloured like the line's arrow (best, good,
 * bad), in a shade that reads on the bar's colour. While the engine ponders, its ponder analysis, marked.
 */
export function EngineLines({
  color,
  analysis,
  ponder,
  startFen,
  slots,
  beside,
}: {
  color: Color;
  analysis: Analysis | null;
  ponder?: PonderView | null;
  startFen: string;
  slots: number;
  /** Whether the other side's lines are beside them. */
  beside: boolean;
}) {
  const shown = shownOf(analysis, ponder);
  const lines = shown ? [...shown.lines].sort((a, b) => a.rank - b.rank).slice(0, slots) : [];
  const marks = kinds(shown);
  const rows = lineRows(slots);
  return (
    <div
      className={cn(
        'player-bar min-w-0 rounded-lg px-2 py-1 text-[10px] leading-[0.875rem]',
        beside && 'flex-1',
        color === 'white' ? 'player-bar-white' : 'player-bar-black',
      )}
      style={{ height: linesHeight(rows) }}
      aria-label={t('player.linesLabel', { side: t(`common.side.${color}`) })}
    >
      {lines.length === 0 ? (
        <p className="text-muted-foreground truncate">{ponder ? t('player.pondering', { move: ponder.san }) : t('player.noAnalysis')}</p>
      ) : (
        <div className={cn('grid gap-x-3', slots > 1 ? 'grid-cols-2' : 'grid-cols-1')}>
          {lines.map((line, index) => {
            const text = numberedLine(line.san, startFen, shown!.ply, false);
            const full = numberedLine(line.san, startFen, shown!.ply);
            return (
              <div key={line.rank} className="flex min-w-0 gap-1.5 whitespace-nowrap" title={`${line.rank}: ${full}`}>
                <span className={cn('text-muted-foreground shrink-0 text-right tabular-nums', slots > 9 ? 'w-[2ch]' : 'w-[1ch]')}>
                  {line.rank}
                </span>
                <span className="shrink-0 font-semibold tabular-nums" style={{ color: `var(--line-${marks.get(line.rank) ?? 'bad'})` }}>
                  {formatScore(line.score, shown!.color) || '–'}
                </span>
                {index === 0 && ponder && (
                  <span className="text-warning shrink-0" title={t('player.pondering', { move: ponder.san })}>
                    {t('player.ponderShort', { move: ponder.san })}
                  </span>
                )}
                <span className="truncate">{text}</span>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}

/** The tooltip of a side's name: its UCI name and its engine's key (F23). */
function nameTitle(competitor: Competitor): string {
  return [competitor.idName && `UCI: ${competitor.idName}`, `key ${competitor.engine}`].filter(Boolean).join(' · ');
}

/** A side's place and Elo estimate in its tournament (F23): `#2 · Elo +35 ±45`, `#2=` for a shared place. */
export function standingText(standing: Pick<Standing, 'place' | 'shared' | 'elo' | 'eloError'>): string {
  const place = `#${standing.place}${standing.shared ? '=' : ''}`;
  if (standing.elo == null) {
    return place;
  }
  return `${place} · Elo ${formatElo(standing.elo)}${standing.eloError == null ? '' : ` ${formatError(standing.eloError)}`}`;
}
