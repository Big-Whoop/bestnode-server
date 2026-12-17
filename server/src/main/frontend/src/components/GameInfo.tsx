import { t } from '@/lib/i18n';
import { type ReactNode, useEffect, useState } from 'react';
import { StartPosition } from '@/components/StartPosition';
import { pliesOf, progress } from '@/lib/adjudication';
import { Switch } from '@/components/ui/switch';
import { ARROW_MODES, type ArrowMode } from '@/lib/arrows';
import { formatDuration, headerShortForm } from '@/lib/clock';
import { chess960Label } from '@/lib/chess960';
import { afterBook, openingLabel } from '@/lib/openings';
import { reasonText } from '@/lib/reason';
import { endReason, endText, gameDurationMs, isStandardStart, statusText } from '@/lib/gameState';
import type { Color, GameView } from '@/lib/types';
import { cn } from '@/lib/utils';

/** The options of the game page: which arrows, and whether the board is flipped. */
export interface BoardOptions {
  arrows: ArrowMode;
  flipped: boolean;
  setArrows: (mode: ArrowMode) => void;
  setFlipped: (on: boolean) => void;
}

/**
 * The mode of a game: Standard, or FEN with its start position; Chess960 with its number, DFRC with its two (F39), or
 * "Chess960, FEN" from
 * another position such as a replacement game's (F14).
 */
function Mode({ fen, chess960, orientation }: { fen: string; chess960: boolean; orientation: Color }) {
  if (chess960) {
    const label = chess960Label(fen);
    return (
      <span>
        {label === 'Chess960' ? t('game.info.chess960Fen') : label} <StartPosition fen={fen} orientation={orientation} title={label} />
      </span>
    );
  }
  return isStandardStart(fen) ? (
    t('common.standard')
  ) : (
    <span>
      {t('game.info.fen')} <StartPosition fen={fen} orientation={orientation} />
    </span>
  );
}

/**
 * The game at a glance, on top of the middle column: mode (Standard, FEN or Chess960), status, time control, how long it
 * took or, counting, has taken, and why it ended; a game from a FEN can show its start position.
 * Below it the board's options side by side, small enough for the narrow column: the arrows (active player,
 * both or none) and Flip board, each with a small caption that says what it sets.
 */
export function GameInfo({
  id,
  view,
  title,
  options,
  orientation,
  fens,
  ply,
}: {
  id: string;
  view: GameView;
  /** The game's title, for a game outside a tournament. */
  title?: ReactNode;
  options: BoardOptions;
  orientation: Color;
  /** The positions of the game, `fens[p]` after p moves, for the adjudication rows (F15). */
  fens: string[];
  /** The ply on screen. */
  ply: number;
}) {
  const { header } = view;
  const running = view.status === 'running';
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!running) {
      return undefined;
    }
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [running]);

  const adjudication = adjudicationRows(view, fens, ply);
  const duration = gameDurationMs(view, now);
  const status = statusText(view);
  const reason = running ? '' : endReason(view.end);
  const pgn = view.status === 'finished' && (view.end?.result || view.end?.interrupted);
  const rows: { label: string; value: ReactNode; title?: string }[] = [
    { label: t('game.info.mode'), value: <Mode fen={header.startFen} chess960={header.variant === 'chess960'} orientation={orientation} /> },
    ...(header.opening
      ? [
          {
            label: t('game.info.opening'),
            value: (
              <span data-opening>
                {openingLabel(header.opening)}{' '}
                {/* a replacement game starts after the book, from where the interrupted game stood (F06) */}
                {!header.continues && (
                  <StartPosition fen={afterBook(header.startFen, header.opening)} orientation={orientation} title={openingLabel(header.opening)} />
                )}
              </span>
            ),
          },
        ]
      : []),
    {
      label: t('game.info.status'),
      value: (
        <span className="flex flex-wrap items-center gap-x-2">
          <span
            className={cn(
              'font-semibold',
              running && !view.held && 'bg-info-strong text-info-foreground rounded px-1.5',
              running && view.held && 'text-warning',
              view.end?.interrupted && 'text-danger',
            )}
          >
            {status}
          </span>
          {pgn && (
            <a className="underline" href={`/api/games/${encodeURIComponent(id)}/pgn`}>
              {t('game.info.pgn')}
            </a>
          )}
        </span>
      ),
      title: running ? undefined : endText(view.end),
    },
    { label: t('game.info.time'), value: headerShortForm(header) },
    { label: t('game.info.duration'), value: <span className="tabular-nums">{duration == null ? '–' : formatDuration(duration)}</span> },
    ...(reason ? [{ label: t('game.info.reason'), value: reason, title: reasonText(view.end?.reason) || undefined }] : []),
    { label: t('game.info.round'), value: header.round },
    ...adjudication,
  ];

  return (
    <div className="game-info @container bg-card text-card-foreground shrink-0 rounded-lg border border-border text-xs shadow-sm">
      {title && <div className="border-b border-border px-2.5 py-1.5">{title}</div>}
      <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-3 gap-y-0.5 px-2.5 py-1.5 leading-5">
        {rows.map((row) => (
          <div key={row.label} className="contents" title={row.title}>
            <dt className="text-muted-foreground">{row.label}</dt>
            <dd className="min-w-0">{row.value}</dd>
          </div>
        ))}
      </dl>
      <div className="flex items-end justify-between gap-x-2 border-t border-border px-2.5 py-1.5 @[15rem]:justify-start @[15rem]:gap-x-6">
        <div className="flex flex-col gap-0.5">
          <span className="text-muted-foreground text-[10px] leading-3" id={`${id}-arrows`}>
            {t('game.info.arrows')}
          </span>
          <div className="flex rounded-md border border-border" role="group" aria-labelledby={`${id}-arrows`}>
            {ARROW_MODES.map((choice, index) => (
              <button
                key={choice.mode}
                type="button"
                aria-pressed={options.arrows === choice.mode}
                title={choice.title}
                onClick={() => options.setArrows(choice.mode)}
                className={cn(
                  'px-1 leading-5',
                  index > 0 && 'border-l border-border',
                  options.arrows === choice.mode ? 'bg-primary text-primary-foreground' : 'hover:bg-muted',
                )}
              >
                {choice.label}
              </button>
            ))}
          </div>
        </div>
        <div className="flex flex-col items-end gap-0.5 @[15rem]:items-start">
          <span className="text-muted-foreground text-[10px] leading-3">{t('game.info.flip')}</span>
          <span className="flex h-[1.375rem] items-center">
            <Switch small checked={options.flipped} onCheckedChange={options.setFlipped} label="" ariaLabel={t('game.info.flip')} />
          </span>
        </div>
      </div>
    </div>
  );
}

/**
 * How far the adjudication rules (F15) have got in the position on screen, one row per rule that is on, such as
 * "Draw rule 5/8", "Win rule 2/3 (white)", "Move limit 61/200", "Tablebases ≤5" and "50 moves 12/50"; without rules
 * only the 50-move count. The rows depend only on the rules, not on the position (the 50-move count is there also at
 * 0), and each is short enough for one line in the narrow column, so the box keeps its height while the game goes on.
 */
function adjudicationRows(view: GameView, fens: string[], ply: number): { label: string; value: ReactNode; title: string }[] {
  const rules = view.header.adjudication;
  const fen = fens[Math.min(ply, fens.length - 1)];
  if (fen == null) {
    return [];
  }
  const shown = progress(rules, pliesOf(view.moves.slice(0, ply), fens.slice(0, ply + 1)), fen);
  const count = (value: number, of: number) => <span className="tabular-nums">{`${value}/${of}`}</span>;
  const rows: { label: string; value: ReactNode; title: string }[] = [];
  if (shown.draw) {
    rows.push({ label: t('game.info.drawRule'), value: count(shown.draw.count, shown.draw.of), title: t('game.info.drawRuleTitle') });
  }
  if (shown.win) {
    const winner = shown.win.count > 0 ? shown.win.winner : null;
    rows.push({
      label: t('game.info.winRule'),
      value: (
        <span className="whitespace-nowrap">
          {count(shown.win.count, shown.win.of)}
          {winner && ` (${t(`common.side.${winner}`)})`}
        </span>
      ),
      title: t('game.info.winRuleTitle'),
    });
  }
  if (shown.moves) {
    rows.push({ label: t('game.info.moveLimit'), value: count(shown.moves.number, shown.moves.of), title: t('game.info.moveLimitTitle') });
  }
  if (rules?.tablebase) {
    // the tablebase rule (F16) has no count: it names its piece limit, so that the box says it is on
    rows.push({ label: t('game.info.tablebases'), value: t('game.info.tablebasePieces', { count: rules.tablebase.maxPieces }), title: t('game.info.tablebasesTitle') });
  }
  rows.push({ label: t('game.info.fifty'), value: count(shown.fifty, 50), title: t('game.info.fiftyTitle') });
  return rows;
}
