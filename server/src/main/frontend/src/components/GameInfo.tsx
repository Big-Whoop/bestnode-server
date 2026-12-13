import { type ReactNode, useEffect, useState } from 'react';
import { StartPosition } from '@/components/StartPosition';
import { Switch } from '@/components/ui/switch';
import { ARROW_MODES, type ArrowMode } from '@/lib/arrows';
import { formatDuration, formatTimeControl } from '@/lib/clock';
import { chess960Label, numberOf } from '@/lib/chess960';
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
}: {
  id: string;
  view: GameView;
  /** The game's title, for a game outside a tournament. */
  title?: ReactNode;
  options: BoardOptions;
  orientation: Color;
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

  const duration = gameDurationMs(view, now);
  const status = statusText(view);
  const reason = running ? '' : endReason(view.end);
  const pgn = view.status === 'finished' && (view.end?.result || view.end?.interrupted);
  const rows: { label: string; value: ReactNode; title?: string }[] = [
    { label: 'Mode', value: <Mode fen={header.startFen} chess960={header.variant === 'chess960'} orientation={orientation} /> },
    {
      label: 'Status',
      value: (
        <span className="flex flex-wrap items-center gap-x-2">
          <span
            className={cn(
              'font-semibold',
              running && 'bg-info-strong text-info-foreground rounded px-1.5',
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
