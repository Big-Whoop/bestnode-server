import { type ReactNode, useEffect, useState } from 'react';
import { StartPosition } from '@/components/StartPosition';
import { pliesOf, progress } from '@/lib/adjudication';
import { Switch } from '@/components/ui/switch';
import { ARROW_MODES, type ArrowMode } from '@/lib/arrows';
import { formatDuration, formatTimeControl } from '@/lib/clock';
import { chess960Label, numberOf } from '@/lib/chess960';
import { afterBook, openingLabel } from '@/lib/openings';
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
 * The mode of a game: Standard, or FEN with its start position; Chess960 with its number, or "Chess960, FEN" from
 * another position such as a replacement game's (F14).
 */
function Mode({ fen, chess960, orientation }: { fen: string; chess960: boolean; orientation: Color }) {
  if (chess960) {
    const n = numberOf(fen);
    return (
      <span>
        {n == null ? 'Chess960, FEN' : `Chess960 #${n}`} <StartPosition fen={fen} orientation={orientation} title={chess960Label(fen)} />
      </span>
    );
  }
  return isStandardStart(fen) ? (
    'Standard'
  ) : (
    <span>
      FEN <StartPosition fen={fen} orientation={orientation} />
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
  /** The positions of the game, `fens[p]` after p moves, for the adjudication line (F15). */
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

  const rules = adjudicationText(view, fens, ply);
  const duration = gameDurationMs(view, now);
  const status = statusText(view);
  const reason = running ? '' : endReason(view.end);
  const pgn = view.status === 'finished' && (view.end?.result || view.end?.interrupted);
  const rows: { label: string; value: ReactNode; title?: string }[] = [
    { label: 'Mode', value: <Mode fen={header.startFen} chess960={header.variant === 'chess960'} orientation={orientation} /> },
    ...(header.opening
      ? [
          {
            label: 'Opening',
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
      label: 'Status',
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
              PGN
            </a>
          )}
        </span>
      ),
      title: running ? undefined : endText(view.end),
    },
    { label: 'Time', value: formatTimeControl(header.timeControl.initialMs, header.timeControl.incrementMs) },
    { label: 'Duration', value: <span className="tabular-nums">{duration == null ? '–' : formatDuration(duration)}</span> },
    ...(reason ? [{ label: 'Reason', value: reason, title: view.end?.reason ?? undefined }] : []),
    { label: 'Round', value: header.round },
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
        {rules && (
          // across the whole box, so that the counts fit in one line beside the label where the column allows
          <div className="col-span-2" title={rules.title}>
            <span className="text-muted-foreground">{rules.label}</span> {rules.value}
          </div>
        )}
      </dl>
      <div className="flex items-end justify-between gap-x-2 border-t border-border px-2.5 py-1.5 @[15rem]:justify-start @[15rem]:gap-x-6">
        <div className="flex flex-col gap-0.5">
          <span className="text-muted-foreground text-[10px] leading-3" id={`${id}-arrows`}>
            Arrows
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
          <span className="text-muted-foreground text-[10px] leading-3">Flip board</span>
          <span className="flex h-[1.375rem] items-center">
            <Switch small checked={options.flipped} onCheckedChange={options.setFlipped} label="" ariaLabel="Flip board" />
          </span>
        </div>
      </div>
    </div>
  );
}

/**
 * How far the adjudication rules (F15) have got in the position on screen, such as "Draw 5/8 · Win 2/3 (white) ·
 * Moves 61/200 · Tablebases ≤5 · 50 moves 12/50"; without rules only the 50-move count, once it is above 0.
 */
function adjudicationText(view: GameView, fens: string[], ply: number): { label: string; value: ReactNode; title: string } | null {
  const rules = view.header.adjudication;
  const fen = fens[Math.min(ply, fens.length - 1)];
  if (fen == null) {
    return null;
  }
  const shown = progress(rules, pliesOf(view.moves.slice(0, ply), fens.slice(0, ply + 1)), fen);
  const fifty = shown.fifty > 0 ? `50 moves ${shown.fifty}/50` : null;
  if (!rules) {
    return fifty ? { label: '50 moves', value: <span className="tabular-nums">{`${shown.fifty}/50`}</span>, title: 'Moves without a capture or pawn move' } : null;
  }
  const parts = [
    shown.draw ? `Draw ${shown.draw.count}/${shown.draw.of}` : null,
    shown.win ? `Win ${shown.win.count}/${shown.win.of}${shown.win.winner && shown.win.count > 0 ? ` (${shown.win.winner})` : ''}` : null,
    shown.moves ? `Moves ${shown.moves.number}/${shown.moves.of}` : null,
    // the tablebase rule (F16) has no count: it names its piece limit, so that the line says it is on
    rules.tablebase ? `Tablebases ≤${rules.tablebase.maxPieces}` : null,
    fifty,
  ].filter(Boolean);
  if (parts.length === 0) {
    return null;
  }
  return {
    label: 'Adjudication',
    // each count stays whole (no-break spaces) when the narrow column wraps the line between counts
    value: <span className="tabular-nums">{parts.map((part) => part!.replaceAll(' ', '\u00a0')).join('\u00a0· ')}</span>,
    title: 'How far each rule has got in the position on screen',
  };
}
