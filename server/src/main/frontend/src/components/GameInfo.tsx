import { type ReactNode, useEffect, useState } from 'react';
import { MiniBoard } from '@/components/MiniBoard';
import { Switch } from '@/components/ui/switch';
import { formatDuration, formatTimeControl } from '@/lib/clock';
import { endReason, endText, gameDurationMs, isStandardStart, statusText } from '@/lib/gameState';
import type { Color, GameView } from '@/lib/types';
import { cn } from '@/lib/utils';

/** The options of the game page, each a switch of the same kind. */
export interface BoardOptions {
  arrows: boolean;
  reply: boolean;
  flipped: boolean;
  setArrows: (on: boolean) => void;
  setReply: (on: boolean) => void;
  setFlipped: (on: boolean) => void;
}

/**
 * The game at a glance, on top of the middle column: mode (Standard or FEN), status, time control, how long it
 * took or, counting, has taken, why it ended, and the start position as FEN. Below it the board's options as
 * switches, and the start position as a small board when it is not the standard one, larger under the pointer.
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
  const standard = isStandardStart(header.startFen);
  const status = statusText(view);
  const reason = running ? '' : endReason(view.end);
  const pgn = view.status === 'finished' && (view.end?.result || view.end?.interrupted);
  const rows: { label: string; value: ReactNode; title?: string }[] = [
    { label: 'Mode', value: standard ? 'Standard' : 'FEN' },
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
    {
      label: 'Start',
      value: <span className="line-clamp-3 font-mono text-[11px] leading-4 break-all select-all" title={header.startFen}>
          {header.startFen}
        </span>,
    },
  ];

  return (
    <div className="game-info bg-card text-card-foreground shrink-0 rounded-lg border border-border text-xs shadow-sm">
      {title && <div className="border-b border-border px-2.5 py-1.5">{title}</div>}
      <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-3 gap-y-0.5 px-2.5 py-1.5 leading-5">
        {rows.map((row) => (
          <div key={row.label} className="contents" title={row.title}>
            <dt className="text-muted-foreground">{row.label}</dt>
            <dd className="min-w-0">{row.value}</dd>
          </div>
        ))}
      </dl>
      <div className="flex flex-wrap gap-x-4 gap-y-1.5 border-t border-border px-2.5 py-1.5">
        <Switch checked={options.arrows} onCheckedChange={options.setArrows} label="Arrows" />
        <Switch checked={options.reply} onCheckedChange={options.setReply} label="Expected reply" />
        <Switch checked={options.flipped} onCheckedChange={options.setFlipped} label="Flip" />
      </div>
      {!standard && (
        <div className="border-t border-border px-2.5 py-1.5">
          <MiniBoard fen={header.startFen} orientation={orientation} label="Start position" />
        </div>
      )}
    </div>
  );
}
