import { t } from '@/lib/i18n';
import { Chessground } from '@lichess-org/chessground';
import type { Api } from '@lichess-org/chessground/api';
import type { Config } from '@lichess-org/chessground/config';
import type { Key } from '@lichess-org/chessground/types';
import { memo, useEffect, useLayoutEffect, useRef, useState, type ReactNode, type RefObject } from 'react';
import { EndOverlay } from '@/components/EndOverlay';
import { Link } from '@/components/Link';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { useBoardStream } from '@/lib/api';
import { ARROW_COLORS, arrows, geometry, type Arrow } from '@/lib/arrows';
import {
  ALL_STATUSES,
  NO_FILTERS,
  SETTLE_MS,
  SORTS,
  allowed,
  MAX_COLUMNS,
  MAX_ROWS,
  chipsOf,
  choicesOf,
  endedOnTiles,
  formatEval,
  heldOrder,
  kept,
  matches,
  nameOf,
  nextOrder,
  parseSettings,
  sortBoards,
  sortValue,
  storageKey,
  storedSettings,
  toMove,
  whiteShare,
  type BoardFilters,
  type BoardSettings,
  type BoardView,
  type PageKind,
  type Received,
  type SortKey,
  type StatusFilter,
} from '@/lib/boards';
import { formatClock, remaining } from '@/lib/clock';
import { ownerLine } from '@/lib/names';
import { useMediaQuery } from '@/lib/useToggle';
import { cn } from '@/lib/utils';
import type { Analysis, Color } from '@/lib/types';

/** The live boards (F26): running games as mini boards in a grid, filtered and sorted, on three pages. */

/** Bars (1.75 rem and the gap), eval bar (6 px and the gap), caption and padding around a board, in px. */
const TILE_CHROME = 72;
/** The same with the bars stacked, one above and one below the board. */
const STACKED_CHROME = TILE_CHROME + 32;
const GAP = 8;
/** Below this board size the names no longer fit beside the clocks, so the bars are stacked. */
const STACK_BELOW = 200;
const MIN_BOARD = 96;

/** At most three arrows: the side to move's lines of rank 1 to 3, no reply arrow (ADR 0017 colours). */
function boardArrows(board: BoardView): Arrow[] {
  if (board.state === 'ended' || board.lines.length === 0) {
    return [];
  }
  const analysis: Analysis = {
    ply: board.moves,
    color: toMove(board),
    lines: board.lines.filter((line) => line.rank <= 3).map((line) => ({ rank: line.rank, score: line.score, pv: [line.move], san: [] })),
  };
  return arrows(analysis, { arrows: true, reply: false });
}

function lastMoveOf(board: BoardView): [string, string] | undefined {
  const move = board.lastMove;
  return move && move.length >= 4 ? [move.slice(0, 2), move.slice(2, 4)] : undefined;
}

/** Memoized: the clocks tick ten times a second, the board changes only with a new view of the game. */
const MiniBoard = memo(function MiniBoard({ board }: { board: BoardView }) {
  const element = useRef<HTMLDivElement>(null);
  const api = useRef<Api | null>(null);
  const config: Config = {
    fen: board.fen,
    orientation: 'white',
    turnColor: toMove(board),
    lastMove: lastMoveOf(board) as Key[] | undefined,
    viewOnly: true,
    coordinates: false,
    animation: { enabled: true, duration: 150 },
    drawable: { enabled: false, visible: false },
  };
  useEffect(() => {
    if (element.current && !api.current) {
      api.current = Chessground(element.current, config);
    }
    return () => {
      api.current?.destroy();
      api.current = null;
    };
    // The board is created once; later changes go through set().
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  useEffect(() => {
    api.current?.set(config);
    // config is derived from the board alone
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [board]);
  const shown = boardArrows(board);
  return (
    <div className="board-host relative aspect-square w-full">
      {/* chessground owns the inner element's classes: the dimming goes on a wrapper */}
      <div className={cn('h-full w-full', board.state === 'ended' && 'opacity-50')}>
        <div ref={element} className="h-full w-full" />
      </div>
      <svg className="pointer-events-none absolute inset-0 z-[3] h-full w-full" viewBox="0 0 8 8" aria-label={t('boards.arrowsLabel')}>
        {shown.map((arrow, index) => {
          const g = geometry(arrow, 'white');
          const color = ARROW_COLORS[arrow.kind];
          return (
            <g key={`${index}-${arrow.orig}${arrow.dest}`} opacity={g.opacity} data-kind={arrow.kind}>
              <line x1={g.x1} y1={g.y1} x2={g.x2} y2={g.y2} style={{ stroke: color }} strokeWidth={g.strokeWidth} />
              <polygon points={g.head} style={{ fill: color, stroke: color }} strokeWidth={g.strokeWidth} strokeLinejoin="miter" />
            </g>
          );
        })}
      </svg>
      {board.state === 'ended' && <EndOverlay result={board.end?.result ?? t('boards.notCounted')} reason={board.end?.reason} />}
    </div>
  );
});

function MiniBar({ entry, color, now, stacked = false }: { entry: Received; color: Color; now: number; stacked?: boolean }) {
  const { board } = entry;
  const side = color === 'white' ? board.white : board.black;
  const running = board.state !== 'ended' && board.clocks.running === color;
  const mirrored = color === 'black' && !stacked;
  const ms = board.state === 'paused' ? (color === 'white' ? board.clocks.whiteMs : board.clocks.blackMs) : remaining(board.clocks, color, entry.receivedAt, now);
  return (
    <div
      className={cn(
        'player-bar flex h-7 min-w-0 shrink-0 items-center gap-1.5 rounded-md py-0.5 text-xs',
        !stacked && 'flex-1',
        mirrored ? 'flex-row-reverse pr-1.5 pl-0.5' : 'pr-0.5 pl-1.5',
        color === 'white' ? 'player-bar-white' : 'player-bar-black',
      )}
      data-turn={running || undefined}
    >
      <span className={cn('min-w-0 flex-1 truncate font-medium', mirrored && 'text-right')}>{nameOf(side)}</span>
      <span
        className={cn('shrink-0 rounded px-1 py-0.5 font-mono text-[12px] leading-none tabular-nums', running ? 'bg-info-strong text-info-foreground' : 'bg-muted')}
        aria-label={`${color} clock`}
      >
        {formatClock(ms)}
      </span>
    </div>
  );
}

/** Who stands better and by how much: White's share from the left, Black's from the right (Peter 2026-12-17). */
function EvalBar({ board }: { board: BoardView }) {
  // Each move clears the analysis until the new side to move reports: keep the last share meanwhile (one tile per game).
  const last = useRef(0.5);
  const share = whiteShare(board) ?? last.current;
  last.current = share;
  const shown = formatEval(board);
  return (
    <div
      className={cn('eval-bar relative h-1.5 shrink-0 overflow-hidden rounded-full', board.state === 'ended' && 'opacity-50')}
      role="meter"
      aria-label={shown ? t('boards.evaluation', { value: shown }) : t('boards.noEvaluation')}
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={Math.round(share * 100)}
      data-eval-bar
    >
      <div className="eval-bar-white absolute inset-y-0 left-0 transition-[width] duration-500" style={{ width: `${share * 100}%` }} />
      <div className="eval-bar-middle absolute inset-y-0 left-1/2 w-px" />
    </div>
  );
}

function tooltip(board: BoardView): string {
  const side = (color: Color, s: BoardView['white']) => t('boards.tooltipSide', { Side: t(`common.Side.${color}`), name: nameOf(s), owner: ownerLine(s.client) });
  return [
    side('white', board.white),
    side('black', board.black),
    `${board.tournament ? `${board.tournament} · ` : ''}${t('boards.tooltipRound', { round: board.round })}`,
    board.opening?.name ? `${board.opening.name} (${board.opening.book})` : board.opening ? board.opening.book : null,
  ]
    .filter(Boolean)
    .join('\n');
}

function Tile({ entry, sort, now, showTournament, stacked }: { entry: Received; sort: SortKey; now: number; showTournament: boolean; stacked: boolean }) {
  const { board } = entry;
  const value = sortValue(entry, sort, now, formatClock);
  return (
    <Link
      href={`/games/${encodeURIComponent(board.id)}`}
      className="flex min-w-0 flex-col gap-1 rounded-lg p-1 outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring"
      title={tooltip(board)}
      data-board={board.id}
    >
      {stacked ? (
        <MiniBar entry={entry} color="black" now={now} stacked />
      ) : (
        <div className="flex gap-1">
          <MiniBar entry={entry} color="white" now={now} />
          <MiniBar entry={entry} color="black" now={now} />
        </div>
      )}
      <EvalBar board={board} />
      <MiniBoard board={board} />
      {stacked && <MiniBar entry={entry} color="white" now={now} stacked />}
      <div className="text-muted-foreground flex min-w-0 justify-between gap-2 px-0.5 text-[10px] leading-tight tabular-nums">
        <span className="truncate">
          {board.variant === 'chess960' && (
            <span className="bg-muted mr-1 rounded px-0.5 font-semibold" title={board.dfrc ? `DFRC ${board.dfrc}` : 'Chess960'}>
              {board.dfrc ? `DFRC ${board.dfrc}` : '960'}
            </span>
          )}
          {showTournament && board.tournament ? `${board.tournament} · ` : ''}
          {board.round}
        </span>
        {board.state === 'waiting' ? (
          <span className="text-warning shrink-0">{t('boards.waiting')}</span>
        ) : board.state === 'paused' ? (
          <span className="shrink-0">{t('boards.paused')}</span>
        ) : (
          value && <span className="text-foreground shrink-0 font-semibold">{value}</span>
        )}
      </div>
    </Link>
  );
}

const PICKER_COLUMNS = Array.from({ length: MAX_COLUMNS }, (_, i) => i + 1);
const PICKER_ROWS = Array.from({ length: MAX_ROWS }, (_, i) => i + 1);

function GridPicker({ cols, rows, onPick }: { cols: number; rows: number; onPick: (cols: number, rows: number) => void }) {
  const [hover, setHover] = useState<[number, number] | null>(null);
  const [hc, hr] = hover ?? [cols, rows];
  return (
    <div className="bg-card absolute top-full right-0 z-20 mt-1 w-56 rounded-md border border-border p-3 shadow-md" role="dialog" aria-label={t('boards.title')}>
      <div className="mb-2 flex items-baseline justify-between text-sm">
        <span className="font-medium">{t('boards.title')}</span>
        <span className="text-muted-foreground tabular-nums">
          {hc} × {hr} = {hc * hr}
        </span>
      </div>
      {/* grid-cols-5 is MAX_COLUMNS: Tailwind needs the class written out. */}
      <div className="grid grid-cols-5 gap-1" onMouseLeave={() => setHover(null)}>
        {PICKER_ROWS.flatMap((r) =>
          PICKER_COLUMNS.map((c) => {
            const ok = allowed(c, r);
            const inside = c <= hc && r <= hr;
            return (
              <button
                key={`${c}x${r}`}
                type="button"
                disabled={!ok}
                onMouseEnter={() => ok && setHover([c, r])}
                onClick={() => onPick(c, r)}
                className={cn(
                  'aspect-square rounded-sm border',
                  !ok ? 'border-dashed border-border opacity-40' : inside ? 'border-primary bg-primary' : 'bg-muted border-border hover:border-primary',
                )}
                aria-label={t('boards.gridSize', { cols: c, rows: r })}
              />
            );
          }),
        )}
      </div>
      <p className="text-muted-foreground mt-2 text-xs">{t('boards.gridHint', { cols: MAX_COLUMNS, rows: MAX_ROWS })}</p>
    </div>
  );
}

function Field({ label, children, wide }: { label: string; children: ReactNode; wide?: boolean }) {
  return (
    <div className={cn('flex min-w-0 flex-col gap-1 text-xs', wide && 'col-span-2')}>
      <span className="text-muted-foreground font-medium">{label}</span>
      {children}
    </div>
  );
}

const input = 'bg-background h-7 w-full min-w-0 rounded-md border border-border px-2 text-sm';

function Chip({ children, onRemove }: { children: ReactNode; onRemove: () => void }) {
  return (
    <span className="bg-muted inline-flex h-6 items-center gap-1 rounded-full border border-border pr-1 pl-2 text-xs whitespace-nowrap">
      {children}
      <button type="button" className="text-muted-foreground hover:text-foreground px-0.5" aria-label={t('boards.remove')} onClick={onRemove}>
        ×
      </button>
    </span>
  );
}

function numberOrNull(text: string): number | null {
  if (text.trim() === '') {
    return null;
  }
  const value = Number(text.replace(',', '.').replace('−', '-'));
  return Number.isFinite(value) ? value : null;
}

/** A number input that keeps what is typed and reports the number, or null when empty. */
function NumberInput({ value, onChange, placeholder, label }: { value: number | null; onChange: (value: number | null) => void; placeholder: string; label: string }) {
  const [text, setText] = useState(value == null ? '' : String(value));
  useEffect(() => {
    if (numberOrNull(text) !== value) {
      setText(value == null ? '' : String(value));
    }
    // only an outside change (a chip removed, Reset) replaces what is typed
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [value]);
  return (
    <input
      className={input}
      inputMode="decimal"
      aria-label={label}
      placeholder={placeholder}
      value={text}
      onChange={(event) => {
        setText(event.target.value);
        onChange(numberOrNull(event.target.value));
      }}
    />
  );
}

function AddList({ label, options, onAdd }: { label: string; options: { value: string; label: string }[]; onAdd: (value: string) => void }) {
  if (options.length === 0) {
    return null;
  }
  return (
    <select
      className="bg-background h-6 rounded-md border border-border px-1 text-xs"
      aria-label={label}
      value=""
      onChange={(event) => event.target.value && onAdd(event.target.value)}
    >
      <option value="">{t('boards.add')}</option>
      {options.map((option) => (
        <option key={option.value} value={option.value}>
          {option.label}
        </option>
      ))}
    </select>
  );
}

function FilterPanel({
  filters,
  boards,
  withTournaments,
  onChange,
  onDone,
}: {
  filters: BoardFilters;
  boards: BoardView[];
  withTournaments: boolean;
  onChange: (filters: BoardFilters) => void;
  onDone: () => void;
}) {
  const choices = choicesOf(boards);
  const set = (change: Partial<BoardFilters>) => onChange({ ...filters, ...change });
  const tournamentName = (id: string) => choices.tournaments.find((t) => t.id === id)?.name ?? t('boards.f.tournament');
  return (
    <div className="bg-muted/40 grid grid-cols-2 gap-x-4 gap-y-3 border-b border-border px-3 py-3 lg:grid-cols-6" data-filter-panel>
      {withTournaments && (
        <Field label={t('boards.f.tournament')} wide>
          <div className="flex flex-wrap items-center gap-1">
            {filters.tournaments.map((id) => (
              <Chip key={id} onRemove={() => set({ tournaments: filters.tournaments.filter((other) => other !== id) })}>
                {tournamentName(id)}
              </Chip>
            ))}
            <AddList
              label={t('boards.f.addTournament')}
              options={choices.tournaments.filter((t) => !filters.tournaments.includes(t.id)).map((t) => ({ value: t.id, label: t.name }))}
              onAdd={(id) => set({ tournaments: [...filters.tournaments, id] })}
            />
          </div>
        </Field>
      )}
      <Field label={t('boards.f.engine')} wide>
        <div className="flex flex-wrap items-center gap-1">
          {filters.engines.map((engine) => (
            <Chip key={engine} onRemove={() => set({ engines: filters.engines.filter((other) => other !== engine) })}>
              {engine}
            </Chip>
          ))}
          <AddList
            label={t('boards.f.addEngine')}
            options={choices.engines.filter((engine) => !filters.engines.includes(engine)).map((engine) => ({ value: engine, label: engine }))}
            onAdd={(engine) => set({ engines: [...filters.engines, engine] })}
          />
        </div>
      </Field>
      <Field label={t('boards.f.user')}>
        <select className={input} aria-label={t('boards.f.user')} value={filters.user} onChange={(event) => set({ user: event.target.value })}>
          <option value="">{t('boards.f.any')}</option>
          {[...new Set([...choices.users, filters.user].filter(Boolean))].map((user) => (
            <option key={user}>{user}</option>
          ))}
        </select>
      </Field>
      <Field label={t('boards.f.machineClient')}>
        <select className={input} aria-label={t('boards.f.machine')} value={filters.client} onChange={(event) => set({ client: event.target.value })}>
          <option value="">{t('boards.f.any')}</option>
          {[...new Set([...choices.clients, filters.client].filter(Boolean))].map((client) => (
            <option key={client}>{client}</option>
          ))}
        </select>
      </Field>
      <Field label={t('boards.f.roundCycle')}>
        <input className={input} aria-label={t('boards.f.round')} placeholder={t('boards.f.roundExample')} value={filters.round} onChange={(event) => set({ round: event.target.value })} />
      </Field>
      <Field label={t('boards.f.variant')}>
        <div className="flex overflow-hidden rounded-md border border-border text-xs" role="radiogroup" aria-label={t('boards.f.variant')}>
          {(
            [
              ['any', t('boards.f.variantAny')],
              ['standard', t('common.standard')],
              ['chess960', '960'],
            ] as const
          ).map(([variant, label]) => (
            <button
              key={variant}
              type="button"
              role="radio"
              aria-checked={filters.variant === variant}
              onClick={() => set({ variant })}
              className={cn('flex-1 py-1 text-center', filters.variant === variant ? 'bg-primary text-primary-foreground' : 'bg-background hover:bg-muted')}
            >
              {label}
            </button>
          ))}
        </div>
      </Field>
      <Field label={t('boards.f.opening')}>
        <input className={input} aria-label={t('boards.f.openingLabel')} placeholder={t('boards.f.openingPlaceholder')} value={filters.opening} onChange={(event) => set({ opening: event.target.value })} />
      </Field>
      <Field label={t('boards.f.eval')}>
        <div className="flex items-center gap-1">
          <NumberInput label={t('boards.f.evalFrom')} placeholder="−∞" value={filters.evalFrom} onChange={(evalFrom) => set({ evalFrom })} />
          <span className="text-muted-foreground">{t('boards.f.to')}</span>
          <NumberInput label={t('boards.f.evalTo')} placeholder="+∞" value={filters.evalTo} onChange={(evalTo) => set({ evalTo })} />
        </div>
      </Field>
      <Field label={t('boards.f.move')}>
        <div className="flex items-center gap-1">
          <NumberInput label={t('boards.f.moveFrom')} placeholder={t('boards.f.any')} value={filters.moveFrom} onChange={(moveFrom) => set({ moveFrom })} />
          <span className="text-muted-foreground">{t('boards.f.to')}</span>
          <NumberInput label={t('boards.f.moveTo')} placeholder={t('boards.f.any')} value={filters.moveTo} onChange={(moveTo) => set({ moveTo })} />
        </div>
      </Field>
      <Field label={t('boards.f.timeLeft')}>
        <div className="flex items-center gap-1">
          <span className="text-muted-foreground">{t('boards.f.under')}</span>
          <NumberInput label={t('boards.f.timeLeftUnder')} placeholder={t('boards.f.any')} value={filters.timeLeftUnder} onChange={(timeLeftUnder) => set({ timeLeftUnder })} />
          <span className="text-muted-foreground">s</span>
        </div>
      </Field>
      <Field label={t('boards.f.timeControl')}>
        <select className={input} aria-label={t('boards.f.timeControl')} value={filters.timeControl} onChange={(event) => set({ timeControl: event.target.value })}>
          <option value="">{t('boards.f.any')}</option>
          {[...new Set([...choices.timeControls, filters.timeControl].filter(Boolean))].map((tc) => (
            <option key={tc}>{tc}</option>
          ))}
        </select>
      </Field>
      <Field label={t('boards.f.elo')}>
        <NumberInput label={t('boards.f.eloAtLeast')} placeholder={t('boards.f.any')} value={filters.eloAtLeast} onChange={(eloAtLeast) => set({ eloAtLeast })} />
      </Field>
      <Field label={t('boards.f.load')}>
        <NumberInput label={t('boards.f.loadAtLeast')} placeholder={t('boards.f.any')} value={filters.loadAtLeast} onChange={(loadAtLeast) => set({ loadAtLeast })} />
      </Field>
      <Field label={t('boards.f.status')} wide>
        <div className="flex flex-wrap gap-3 pt-1">
          {(
            [
              ['playing', t('boards.f.playing')],
              ['waiting', t('boards.f.waiting')],
              ['paused', t('boards.f.paused')],
            ] as [StatusFilter, string][]
          ).map(([status, label]) => (
            <label key={status} className="flex items-center gap-1.5 text-xs">
              <input
                type="checkbox"
                className="accent-primary"
                checked={filters.status.includes(status)}
                onChange={(event) =>
                  set({ status: event.target.checked ? ALL_STATUSES.filter((s) => s === status || filters.status.includes(s)) : filters.status.filter((s) => s !== status) })
                }
              />
              {label}
            </label>
          ))}
        </div>
      </Field>
      <div className={cn('col-span-2 flex items-end justify-end gap-2', withTournaments ? 'lg:col-span-6' : 'lg:col-span-2')}>
        <Button variant="ghost" className="h-7 text-xs" onClick={() => onChange(NO_FILTERS)}>
          {t('boards.f.reset')}
        </Button>
        <Button variant="outline" className="h-7 text-xs" onClick={onDone}>
          {t('boards.f.done')}
        </Button>
      </div>
    </div>
  );
}

/** The settings of a page kind, kept in the browser. */
function useSettings(kind: PageKind): [BoardSettings, (change: Partial<BoardSettings>) => void] {
  const [settings, setSettings] = useState(() => parseSettings(kind, storedSettings(kind, (key) => window.localStorage.getItem(key))));
  const update = (change: Partial<BoardSettings>) =>
    setSettings((previous) => {
      const next = { ...previous, ...change };
      try {
        window.localStorage.setItem(storageKey(kind), JSON.stringify(next));
      } catch {
        // storage full or off: the settings hold for this page
      }
      return next;
    });
  return [settings, update];
}

/**
 * The width of the host and the height it would have if the widget began right below the site's header: the
 * widget sits below lists of varying length, and the boards' size depends only on the grid and the window. The open
 * filter panel above the host is not counted, so that opening it pushes the boards down instead of shrinking them.
 */
function useRoom(
  host: RefObject<HTMLDivElement | null>,
  widget: RefObject<HTMLElement | null>,
  above: RefObject<HTMLDivElement | null>,
  active: boolean,
): { width: number; height: number } {
  const [room, setRoom] = useState({ width: 0, height: 0 });
  useLayoutEffect(() => {
    const element = host.current;
    if (!element || !active) {
      return;
    }
    const measure = () => {
      const page = element.closest('main')?.getBoundingClientRect().top ?? 0;
      const inWidget = element.getBoundingClientRect().top - (widget.current?.getBoundingClientRect().top ?? 0);
      const top = page + window.scrollY + inWidget - (above.current?.offsetHeight ?? 0);
      setRoom({ width: element.clientWidth, height: Math.max(0, window.innerHeight - top - 16) });
    };
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    observer.observe(document.body);
    window.addEventListener('resize', measure);
    return () => {
      observer.disconnect();
      window.removeEventListener('resize', measure);
    };
  }, [host, widget, above, active]);
  return room;
}

export function LiveBoards({ kind, tournament, title = t('boards.liveGames') }: { kind: PageKind; tournament?: string; title?: string }) {
  const stream = useBoardStream(tournament ?? null);
  const [settings, update] = useSettings(kind);
  const phone = useMediaQuery('(max-width: 1023px)');
  const [now, setNow] = useState(() => performance.now());
  const [settleTick, setSettleTick] = useState(0);
  const [page, setPage] = useState(0);
  const [panel, setPanel] = useState(false);
  const [picker, setPicker] = useState(false);
  const [fullscreen, setFullscreen] = useState(false);
  const [hovered, setHovered] = useState(false);
  const card = useRef<HTMLDivElement>(null);
  const host = useRef<HTMLDivElement>(null);
  const panelHost = useRef<HTMLDivElement>(null);
  const order = useRef<string[]>([]);
  // the ended games that keep a held tile with their result while no game waits for it, as last seen
  const lingering = useRef<Map<string, Received>>(new Map());
  const settledBy = useRef('');

  useEffect(() => {
    const clock = window.setInterval(() => setNow(performance.now()), 100);
    const settle = window.setInterval(() => setSettleTick((tick) => tick + 1), SETTLE_MS);
    return () => {
      window.clearInterval(clock);
      window.clearInterval(settle);
    };
  }, []);

  useEffect(() => {
    const onChange = () => setFullscreen(document.fullscreenElement === card.current && card.current != null);
    document.addEventListener('fullscreenchange', onChange);
    return () => document.removeEventListener('fullscreenchange', onChange);
  }, []);

  const entries = [...stream.boards.values()].filter((entry) => kept(entry, now));
  const visible = stream.loaded && (entries.length > 0 || lingering.current.size > 0);

  const filters = settings.filters;
  const matching = entries.filter((entry) => matches(entry.board, filters, entry.receivedAt, now));
  const sorted = sortBoards(matching, settings.sort, settings.reversed, now).map((entry) => entry.board.id);
  const cols = phone ? 1 : settings.cols;
  const room = useRoom(host, card, panelHost, visible && !settings.folded);
  const width = room.width - 16;
  const height = fullscreen ? window.innerHeight - (host.current?.getBoundingClientRect().top ?? 0) - 16 : room.height - 16;
  const fitRows = phone ? Math.max(1, Math.min(3, Math.floor((height + GAP) / (width + TILE_CHROME + GAP)) || 1)) : settings.rows;
  const rows = fitRows;
  const fit = (chrome: number) =>
    Math.floor(Math.min((width - (cols - 1) * GAP) / cols - 8, phone ? Infinity : (height - (rows - 1) * GAP) / rows - chrome));
  const stacked = fit(TILE_CHROME) < STACK_BELOW;
  const board = Math.max(MIN_BOARD, fit(stacked ? STACKED_CHROME : TILE_CHROME));
  const perPage = cols * rows;
  // holding, games move only when the filter or the sort changes; otherwise the order settles every 10 s. Turning Hold
  // on keeps the order on screen. The tiles held are those of the pages up to the one shown.
  const by = `${JSON.stringify([tournament, filters, settings.sort, settings.reversed])}|${settings.hold ? '' : settleTick}`;
  const tiles = perPage * (page + 1);
  if (settings.hold) {
    const ended = endedOnTiles(order.current, tiles, stream.boards, lingering.current);
    const stay = [...ended.values()].filter((entry) => matches(entry.board, filters, entry.receivedAt, now)).map((entry) => entry.board.id);
    order.current = heldOrder(order.current, sorted, tiles, settledBy.current !== by, new Set(stay));
    lingering.current = endedOnTiles(order.current, tiles, stream.boards, ended);
  } else {
    order.current = nextOrder(order.current, sorted, new Set(entries.map((entry) => entry.board.id)), settledBy.current !== by);
    lingering.current = new Map();
  }
  settledBy.current = by;
  const pages = Math.max(1, Math.ceil(order.current.length / perPage));
  const current = Math.min(page, pages - 1);
  const byId = new Map([...lingering.current, ...entries.map((entry) => [entry.board.id, entry] as const)]);
  const shown = order.current
    .slice(current * perPage, (current + 1) * perPage)
    .map((id) => byId.get(id))
    .filter((entry): entry is Received => entry != null);

  useEffect(() => {
    if (!hovered) {
      return;
    }
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'PageDown') {
        event.preventDefault();
        setPage(Math.min(pages - 1, current + 1));
      } else if (event.key === 'PageUp') {
        event.preventDefault();
        setPage(Math.max(0, current - 1));
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [hovered, pages, current]);

  if (!visible) {
    return null;
  }
  const tournamentNames = new Map(entries.map((entry) => [entry.board.tournamentId ?? '', entry.board.tournament ?? t('boards.f.tournament')]));
  const chips = chipsOf(filters, (id) => tournamentNames.get(id) ?? t('boards.f.tournament'));
  const setFilters = (next: BoardFilters) => {
    update({ filters: next });
    setPage(0);
  };
  const toggleFullscreen = () => {
    if (document.fullscreenElement) {
      void document.exitFullscreen();
    } else {
      void card.current?.requestFullscreen();
    }
  };

  return (
    <Card
      ref={card}
      className={cn(fullscreen && 'overflow-auto rounded-none border-0')}
      onMouseEnter={() => setHovered(true)}
      onMouseLeave={() => setHovered(false)}
      data-live-boards={kind}
    >
      <CardHeader className="flex-wrap gap-y-2">
        <div className="flex min-w-0 items-baseline gap-2">
          <button
            type="button"
            className="text-muted-foreground hover:text-foreground w-4 text-sm"
            onClick={() => update({ folded: !settings.folded })}
            aria-label={settings.folded ? t('boards.show') : t('boards.fold')}
            title={settings.folded ? t('boards.show') : t('boards.fold')}
          >
            {settings.folded ? '˅' : '˄'}
          </button>
          <h2 className="font-semibold">{title}</h2>
          <span className="text-muted-foreground text-sm tabular-nums">
            {t('boards.count', { shown: shown.length, all: order.current.length })}
          </span>
        </div>
        {!phone && chips.length > 0 && (
          <div className="flex min-w-0 flex-1 flex-wrap gap-1">
            {chips.map((chip) => (
              <Chip key={chip.label} onRemove={() => setFilters(chip.without)}>
                {chip.label}
              </Chip>
            ))}
          </div>
        )}
        {!settings.folded && (
          <div className="relative flex items-center gap-1.5">
            <label className="flex items-center gap-1 text-sm">
              {!phone && <span className="text-muted-foreground">{t('boards.sort')}</span>}
              <select
                className="bg-background h-8 rounded-md border border-border px-2 text-sm"
                aria-label={t('boards.sort')}
                value={settings.sort}
                onChange={(event) => update({ sort: event.target.value as SortKey })}
              >
                {SORTS.map((entry) => (
                  <option key={entry.key} value={entry.key}>
                    {entry.label}
                  </option>
                ))}
              </select>
            </label>
            <Button
              variant={settings.reversed ? 'default' : 'outline'}
              className="px-2"
              onClick={() => update({ reversed: !settings.reversed })}
              aria-pressed={settings.reversed}
              title={t('boards.reverse')}
            >
              ⇅
            </Button>
            <Button
              variant={settings.hold ? 'default' : 'outline'}
              onClick={() => update({ hold: !settings.hold })}
              aria-pressed={settings.hold}
              title={settings.hold ? t('boards.holdOn') : t('boards.holdOff')}
              data-hold
            >
              {t('boards.hold')}
            </Button>
            {!phone && (
              <>
                <Button variant={panel ? 'default' : 'outline'} onClick={() => setPanel(!panel)} aria-expanded={panel}>
                  {t('boards.filter')}
                  {chips.length > 0 && (
                    <span className={cn('rounded-full px-1.5 text-xs tabular-nums', panel ? 'bg-primary-foreground text-primary' : 'bg-primary text-primary-foreground')}>
                      {chips.length}
                    </span>
                  )}
                </Button>
                <Button variant={picker ? 'default' : 'outline'} className="tabular-nums" onClick={() => setPicker(!picker)} aria-expanded={picker} title={t('boards.perRow')}>
                  <span aria-hidden className="grid grid-cols-2 gap-px">
                    {[0, 1, 2, 3].map((i) => (
                      <span key={i} className={cn('h-1.5 w-1.5 rounded-[1px]', picker ? 'bg-primary-foreground' : 'bg-foreground')} />
                    ))}
                  </span>
                  {settings.cols} × {settings.rows}
                </Button>
                {picker && (
                  <GridPicker
                    cols={settings.cols}
                    rows={settings.rows}
                    onPick={(c, r) => {
                      update({ cols: c, rows: r });
                      setPicker(false);
                      setPage(0);
                    }}
                  />
                )}
              </>
            )}
            {pages > 1 && (
              <div className="flex items-center text-sm tabular-nums">
                <Button variant="ghost" className="px-2" disabled={current === 0} onClick={() => setPage(current - 1)} aria-label={t('boards.previousPage')}>
                  ‹
                </Button>
                <span className="text-muted-foreground">
                  {current + 1} / {pages}
                </span>
                <Button variant="ghost" className="px-2" disabled={current >= pages - 1} onClick={() => setPage(current + 1)} aria-label={t('boards.nextPage')}>
                  ›
                </Button>
              </div>
            )}
            {!phone && (
              <Button variant="ghost" className="px-2" onClick={toggleFullscreen} title={fullscreen ? t('boards.leaveFull') : t('boards.full')}>
                ⤢
              </Button>
            )}
          </div>
        )}
      </CardHeader>
      {!settings.folded && panel && !phone && (
        <div ref={panelHost}>
          <FilterPanel
            filters={filters}
            boards={entries.map((entry) => entry.board)}
            withTournaments={kind !== 'tournament'}
            onChange={setFilters}
            onDone={() => setPanel(false)}
          />
        </div>
      )}
      {!settings.folded && (
        <div ref={host} className="p-2">
          {shown.length === 0 ? (
            <CardContent className="text-muted-foreground flex items-center gap-3 text-sm">
              {t('boards.noMatch')}
              <Button variant="outline" className="h-7 text-xs" onClick={() => setFilters(NO_FILTERS)}>
                {t('boards.resetFilter')}
              </Button>
            </CardContent>
          ) : (
            width > 0 && (
              <div
                className="mx-auto grid gap-2"
                style={{ gridTemplateColumns: `repeat(${cols}, ${board + 8}px)`, width: cols * (board + 8) + (cols - 1) * GAP }}
              >
                {shown.map((entry) => (
                  <Tile key={entry.board.id} entry={entry} sort={settings.sort} now={now} showTournament={kind !== 'tournament'} stacked={stacked} />
                ))}
              </div>
            )
          )}
        </div>
      )}
    </Card>
  );
}
