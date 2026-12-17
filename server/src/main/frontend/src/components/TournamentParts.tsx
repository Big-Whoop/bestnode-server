import { t } from '@/lib/i18n';
import { terminationText } from '@/lib/gameState';
import type { ReactNode } from 'react';
import { Link } from '@/components/Link';
import { Counts } from '@/components/RoundProgress';
import { SharedList, useStoredFlag } from '@/components/SharedList';
import { StartPosition } from '@/components/StartPosition';
import { Card, CardHeader } from '@/components/ui/card';
import { Switch } from '@/components/ui/switch';
import { chess960Label, positionShort } from '@/lib/chess960';
import { afterBook, openingLabel, openingShort, perPairing } from '@/lib/openings';
import { displayNames } from '@/lib/names';
import { reasonText } from '@/lib/reason';
import { cycleCount, cycleOf } from '@/lib/schedule';
import { failedSide, gameResult, labelOf, progressOf, rounds, shownRounds, type GameCounts } from '@/lib/tournamentState';
import type { Pairing, TournamentSettings, TournamentView } from '@/lib/types';
import { cn } from '@/lib/utils';

/**
 * The columns of a round's rows: label, White, separator, Black, result, the pairing's start position. The names
 * share what is left equally and are cut with an ellipsis, so every Black starts at the same place.
 */
const ROW_COLUMNS = 'grid-cols-[auto_minmax(0,1fr)_auto_minmax(0,1fr)_auto_auto]';
/** Two rounds side by side: the row columns twice, with a gap between them. */
const TWO_COLUMNS =
  'sm:grid-cols-[auto_minmax(0,1fr)_auto_minmax(0,1fr)_auto_auto_1rem_auto_minmax(0,1fr)_auto_minmax(0,1fr)_auto_auto]';

/**
 * A game of a round between two entries (byes are shown apart, see {@link Rounds}), a link to it once it runs;
 * `current` marks the game on screen, `name` shortens the entrants (the whole names are in the tooltips). A row
 * is a subgrid of its round, which lines up the columns of all its rows.
 */
/** What an admin's pause does to a running game, for its row (F24): it waits for a client, or it is held. */
function holdOf(view: TournamentView, game: Pairing): string | undefined {
  if (game.status !== 'playing') {
    return undefined;
  }
  const label = labelOf(game);
  const waiting = (view.waiting ?? []).find((other) => other.label === label);
  if (waiting && waiting.clients.length > 0) {
    return t('rounds.waitsFor', { clients: waiting.clients.join(', ') });
  }
  return view.pause?.heldGames.includes(label) ? t('rounds.held') : undefined;
}

export function GameRow({
  game,
  current,
  name = (entrant) => entrant,
  position,
  hold,
}: {
  game: Pairing;
  /** What an admin's pause does to the running game (F24): held, or waits for a client to come back. */
  hold?: string;
  current?: string;
  name?: (entrant: string) => string;
  /** The pairing's own start position, when each pairing has one (F19). */
  position?: ReactNode;
}) {
  const label = labelOf(game);
  // the engine that failed and the result are red (Peter, 2026-12-14), the tooltips say how it failed
  const failed = failedSide(game);
  const failure = failed ? t('rounds.engineFailed', { Side: t(`common.Side.${failed}`), termination: terminationText(game.termination ?? '') }) : undefined;
  const player = (side: 'white' | 'black', entrant: string | null | undefined) => (
    <span
      className={cn('truncate', failed === side && 'text-danger')}
      title={failed === side ? t('rounds.playerFailed', { name: name(entrant ?? ''), termination: terminationText(game.termination ?? '') }) : undefined}
    >
      {name(entrant ?? '')}
    </span>
  );
  const content = (
    <>
      <span className="text-muted-foreground pr-3 tabular-nums">{label}</span>
      {player('white', game.white)}
      <span className="text-muted-foreground px-1.5">–</span>
      {player('black', game.black)}
      <span
        className={cn(
          'ml-3 justify-self-start',
          game.status === 'playing' && !hold && 'rounded bg-info-strong px-1.5 text-xs font-semibold text-info-foreground',
          game.status === 'playing' && hold && 'text-xs font-semibold text-warning',
          game.status !== 'playing' && 'tabular-nums',
          (game.status === 'interrupted' || failed) && 'text-danger',
        )}
        title={game.status === 'interrupted' ? (reasonText(game.resume?.reason) || undefined) : failure}
      >
        {game.status === 'playing' ? (hold ?? t('rounds.live')) : gameResult(game)}
      </span>
    </>
  );
  const cells = 'col-span-5 grid grid-cols-subgrid items-center px-3 py-1.5';
  const row =
    game.gameId && (game.status === 'playing' || game.status === 'played' || game.status === 'interrupted') ? (
      <Link
        href={`/games/${encodeURIComponent(game.gameId)}`}
        className={cn(cells, 'hover:bg-muted', game.gameId === current && 'bg-primary/15 font-semibold')}
      >
        {content}
      </Link>
    ) : (
      <div className={cells}>{content}</div>
    );
  return (
    <div className="col-span-full grid grid-cols-subgrid">
      {row}
      <span className={cn('text-muted-foreground flex items-center text-xs', position != null && 'pr-3')}>{position}</span>
    </div>
  );
}

/**
 * Every round's games, linked, then who sits the round out; the PGN download once a game is played. In the game
 * page's tournament column (`single`) a list of {@link SharedList} that, while the tournament runs, shows only the
 * rounds being played and the round of the game on screen, and with "Only running games" only those games in them
 * (Peter, 2026-12-14); the tournament page has every round.
 */
export function Rounds({ view, current, single = false }: { view: TournamentView; current?: string; single?: boolean }) {
  const [open, setOpen] = useStoredFlag('bestnode.tournamentColumn.rounds', true);
  const [onlyRunning, setOnlyRunning] = useStoredFlag('bestnode.tournamentColumn.onlyRunning', false);
  if (view.games.length === 0) {
    return null;
  }
  const name = displayNames(view.entries);
  const progress = progressOf(view);
  // once an engine failed, every count shows the failed games, so the counts line up
  const failures = progress.total.failed > 0;
  const gauntlet = view.settings.format === 'gauntlet';
  const swiss = view.settings.format === 'swiss';
  const running = single && view.status === 'running';
  const groups = cyclesOf(view)
    .map((group) => ({ ...group, shown: running ? shownRounds(group.rounds, true, current, onlyRunning) : group.rounds }))
    .filter((group) => group.shown.length > 0);
  const pgn = view.games.some((game) => game.status === 'played') && (
    <a className="text-xs underline" href={`/api/tournaments/${encodeURIComponent(view.id)}/pgn`}>
      {t('rounds.pgn')}
    </a>
  );
  const content = (
    <>
      {groups.length === 0 && <p className="text-muted-foreground px-3 py-2 text-sm">{t('rounds.noneNow')}</p>}
      {groups.map(({ cycle, rounds: inCycle, shown }) => {
        const list = (
          <div className={cn('grid text-sm', ROW_COLUMNS, !single && TWO_COLUMNS)}>
            {shown.map(({ round, games, sittingOut }, index) => (
              <div key={round} className={cn('col-span-6 grid grid-cols-subgrid py-1', !single && index % 2 === 1 && 'sm:col-start-8')}>
                <h3 className="text-muted-foreground col-span-full flex justify-between px-3 text-xs font-semibold">
                  <span>
                    {t('rounds.round', { round })}
                    {!perPairing(view.settings) && <RoundStart settings={view.settings} games={games} />}
                  </span>
                  <Counts
                    counts={progress.rounds.find((counts) => counts.round === round) ?? { completed: 0, failed: 0, running: 0, pending: 0 }}
                    failures={failures}
                  />
                </h3>
                {games.map((game) => (
                  <GameRow
                    key={labelOf(game)}
                    game={game}
                    current={current}
                    name={name}
                    position={perPairing(view.settings) ? <PairingStart settings={view.settings} game={game} /> : undefined}
                    hold={holdOf(view, game)}
                  />
                ))}
                {sittingOut.map((entrant) => (
                  <div key={entrant} className="text-muted-foreground col-span-full grid grid-cols-subgrid py-1.5 pl-3 italic">
                    <span />
                    <span
                      className="col-span-4 truncate pr-3"
                      title={
                        swiss
                          ? t('rounds.byeTitle', { name: name(entrant) })
                          : t('rounds.sitsOutTitle', { name: name(entrant), why: gauntlet ? t('rounds.noOpponent') : t('rounds.oddEntries') })
                      }
                    >
                      {swiss ? t('rounds.bye', { name: name(entrant) }) : t('rounds.sitsOut', { name: name(entrant) })}
                    </span>
                  </div>
                ))}
              </div>
            ))}
          </div>
        );
        if (cycle == null) {
          return <div key="all">{list}</div>;
        }
        const counts = countsOf(progress.rounds.filter((counts) => inCycle.some((each) => each.round === counts.round)));
        return (
          // finished cycles are folded (F17)
          // beside the board the cycle of the game on screen stays open too
          <details
            key={cycle}
            open={counts.running + counts.pending > 0 || (single && shown.some((round) => round.games.some((game) => game.gameId != null && game.gameId === current)))} className="border-t border-border first:border-t-0">
            <summary className="flex cursor-pointer justify-between px-3 py-1.5 text-xs font-semibold">
              <span>
                {t('rounds.cycle', { cycle, cycles: cycleCount(view.settings) })}
              </span>
              <Counts counts={counts} failures={failures} />
            </summary>
            {list}
          </details>
        );
      })}
    </>
  );
  if (single) {
    return (
      <SharedList
        title={<h2 className="font-semibold">{running ? t('rounds.running') : t('rounds.title')}</h2>}
        name={t('rounds.listName')}
        controls={
          <>
            {running && open && <Switch small checked={onlyRunning} onCheckedChange={setOnlyRunning} label={t('rounds.onlyRunning')} />}
            {pgn}
          </>
        }
        open={open}
        onOpen={setOpen}
        scrollKey={`${view.id}.rounds`}
      >
        {content}
      </SharedList>
    );
  }
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">{t('rounds.title')}</h2>
        {pgn}
      </CardHeader>
      {content}
    </Card>
  );

  /** The rounds, by cycle when there is more than one (F17); `cycle` is null for a single cycle. */
  function cyclesOf(of: TournamentView) {
    const all = rounds(of.games, gauntlet ? of.entries.filter((entry) => entry.status === 'active').map((entry) => entry.id) : []);
    const perCycle = of.roundsPerCycle ?? 0;
    if (cycleCount(of.settings) <= 1 || perCycle === 0) {
      return [{ cycle: null as number | null, rounds: all }];
    }
    const byCycle = new Map<number, typeof all>();
    for (const round of all) {
      const cycle = cycleOf(round.round, perCycle);
      byCycle.set(cycle, [...(byCycle.get(cycle) ?? []), round]);
    }
    return [...byCycle.entries()].map(([cycle, list]) => ({ cycle: cycle as number | null, rounds: list }));
  }
}

function countsOf(list: GameCounts[]): GameCounts {
  return list.reduce(
    (sum, each) => ({
      completed: sum.completed + each.completed,
      failed: sum.failed + each.failed,
      running: sum.running + each.running,
      pending: sum.pending + each.pending,
    }),
    { completed: 0, failed: 0, running: 0, pending: 0 },
  );
}

/** What follows "Round 3": the round's opening from a book (F19), or its Chess960 position (F14). */
function RoundStart({ settings, games }: { settings: TournamentSettings; games: Pairing[] }) {
  if (settings.openings) {
    const game = games.find((each) => each.opening);
    return <BookStart game={game ?? null} separator=" · " />;
  }
  return settings.variant === 'chess960' ? <RoundPosition fen={games.find((game) => game.startFen)?.startFen ?? null} /> : null;
}

/** A pairing's own start position (F19): its opening from a book, its Chess960 number, or its FEN. */
function PairingStart({ settings, game }: { settings: TournamentSettings; game: Pairing }) {
  if (game.white == null || game.black == null) {
    return null;
  }
  if (settings.openings) {
    return <BookStart game={game.opening ? game : null} separator="" short />;
  }
  if (game.startFen == null) {
    return settings.variant === 'chess960' || settings.startFens.length > 0 ? (
      // "#?", not "drawn": next to a pending game "drawn" read as its result (Peter, 2026-12-14)
      <span title={settings.variant === 'chess960' ? t('rounds.randomTitle', { variant: settings.chess960Draw === 'dfrc' ? 'DFRC' : 'Chess960' }) : t('rounds.fenLater')}>
        {settings.variant === 'chess960' ? '#?' : 'FEN'}
      </span>
    ) : null;
  }
  const short = settings.variant === 'chess960' ? positionShort(game.startFen) : null;
  return (
    <StartPosition
      fen={game.startFen}
      orientation="white"
      label={short ?? 'FEN'}
      title={settings.variant === 'chess960' ? chess960Label(game.startFen) : t('start.title')}
      bare
    />
  );
}

/** The opening of a round or pairing, opening the position after the book; "book" while it is secret (F19). */
function BookStart({ game, separator, short = false }: { game: Pairing | null; separator: string; short?: boolean }) {
  if (game?.opening == null || game.startFen == null) {
    return (
      <span title={t('rounds.bookTitle')}>
        {separator}
        {t('rounds.book')}
      </span>
    );
  }
  const opening = game.opening;
  return (
    <>
      {separator}
      <StartPosition
        fen={afterBook(game.startFen, opening)}
        orientation="white"
        label={short ? `#${opening.number}` : openingShort(opening)}
        title={openingLabel(opening)}
        bare
      />
    </>
  );
}

/** " · #12" after a round of a Chess960 tournament, opening its start position; "#?" while it is secret (F14). */
function RoundPosition({ fen }: { fen: string | null }) {
  if (fen == null) {
    return <span title={t('rounds.chess960Later')}> · #?</span>;
  }
  return (
    <>
      {' · '}
      <StartPosition fen={fen} orientation="white" label={positionShort(fen) ?? 'FEN'} title={chess960Label(fen)} bare />
    </>
  );
}
