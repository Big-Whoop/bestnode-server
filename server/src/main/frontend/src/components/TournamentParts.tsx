import type { ReactNode } from 'react';
import { Link } from '@/components/Link';
import { Counts } from '@/components/RoundProgress';
import { StartPosition } from '@/components/StartPosition';
import { Card, CardHeader } from '@/components/ui/card';
import { chess960Label, numberOf } from '@/lib/chess960';
import { afterBook, openingLabel, openingShort, perPairing } from '@/lib/openings';
import { shortNames } from '@/lib/names';
import { cycleCount, cycleOf } from '@/lib/schedule';
import { gameResult, labelOf, progressOf, rounds, type GameCounts } from '@/lib/tournamentState';
import type { Pairing, TournamentSettings, TournamentView } from '@/lib/types';
import { cn } from '@/lib/utils';

/**
 * A game of a round between two entries (byes are shown apart, see {@link Rounds}), a link to it once it runs;
 * `current` marks the game on screen, `name` shortens the entrants (the whole names are in the tooltip).
 */
export function GameRow({
  game,
  current,
  name = (entrant) => entrant,
  position,
}: {
  game: Pairing;
  current?: string;
  name?: (entrant: string) => string;
  /** The pairing's own start position, when each pairing has one (F19). */
  position?: ReactNode;
}) {
  const label = labelOf(game);
  const players = `${name(game.white ?? '')} – ${name(game.black ?? '')}`;
  const full = `${game.white} – ${game.black}`;
  const content = (
    <>
      <span className="text-muted-foreground w-12 tabular-nums">{label}</span>
      <span className="min-w-0 flex-1 truncate" title={full}>
        {players}
      </span>
      <span
        className={cn(
          game.status === 'playing' ? 'rounded bg-info-strong px-1.5 text-xs font-semibold text-info-foreground' : 'tabular-nums',
          game.status === 'interrupted' && 'text-danger',
        )}
        title={game.status === 'interrupted' ? (game.resume?.reason ?? undefined) : undefined}
      >
        {game.status === 'playing' ? 'live' : gameResult(game)}
      </span>
    </>
  );
  const row =
    game.gameId && (game.status === 'playing' || game.status === 'played' || game.status === 'interrupted') ? (
      <Link
        href={`/games/${encodeURIComponent(game.gameId)}`}
        className={cn('flex min-w-0 flex-1 items-center gap-3 px-3 py-1.5 hover:bg-muted', game.gameId === current && 'bg-primary/15 font-semibold')}
      >
        {content}
      </Link>
    ) : (
      <div className="flex min-w-0 flex-1 items-center gap-3 px-3 py-1.5">{content}</div>
    );
  return (
    <div className="flex">
      {row}
      {position && <span className="text-muted-foreground flex shrink-0 items-center pr-3 text-xs">{position}</span>}
    </div>
  );
}

/** Every round's games, linked, then who sits the round out; the PGN download once a game is played. */
export function Rounds({ view, current, single = false }: { view: TournamentView; current?: string; single?: boolean }) {
  if (view.games.length === 0) {
    return null;
  }
  const name = shortNames(view.entries.map((entry) => entry.id));
  const progress = progressOf(view);
  const gauntlet = view.settings.format === 'gauntlet';
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">Rounds</h2>
        {view.games.some((game) => game.status === 'played') && (
          <a className="text-xs underline" href={`/api/tournaments/${encodeURIComponent(view.id)}/pgn`}>
            PGN
          </a>
        )}
      </CardHeader>
      {cyclesOf(view).map(({ cycle, rounds: inCycle }) => {
        const list = (
          <div className={cn('grid gap-x-4 text-sm', !single && 'sm:grid-cols-2')}>
            {inCycle.map(({ round, games, sittingOut }) => (
              <div key={round} className="py-1">
                <h3 className="text-muted-foreground flex justify-between px-3 text-xs font-semibold">
                  <span>
                    Round {round}
                    {!perPairing(view.settings) && <RoundStart settings={view.settings} games={games} />}
                  </span>
                  <Counts counts={progress.rounds.find((counts) => counts.round === round) ?? { completed: 0, running: 0, pending: 0 }} />
                </h3>
                {games.map((game) => (
                  <GameRow
                    key={labelOf(game)}
                    game={game}
                    current={current}
                    name={name}
                    position={perPairing(view.settings) ? <PairingStart settings={view.settings} game={game} /> : undefined}
                  />
                ))}
                {sittingOut.map((entrant) => (
                  <div key={entrant} className="text-muted-foreground flex min-w-0 gap-3 px-3 py-1.5 italic">
                    <span className="w-12 shrink-0" />
                    <span
                      className="min-w-0 flex-1 truncate"
                      title={`${entrant} sits this round out (${gauntlet ? 'no opponent in this round' : 'odd number of entries'})`}
                    >
                      {name(entrant)} sits out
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
          <details key={cycle} open={counts.running + counts.pending > 0} className="border-t border-border">
            <summary className="flex cursor-pointer justify-between px-3 py-1.5 text-xs font-semibold">
              <span>
                Cycle {cycle} of {cycleCount(view.settings)}
              </span>
              <Counts counts={counts} />
            </summary>
            {list}
          </details>
        );
      })}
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
    (sum, each) => ({ completed: sum.completed + each.completed, running: sum.running + each.running, pending: sum.pending + each.pending }),
    { completed: 0, running: 0, pending: 0 },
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
      <span title="Shown when the pairing's first game starts">{settings.variant === 'chess960' ? 'drawn' : 'FEN'}</span>
    ) : null;
  }
  const n = settings.variant === 'chess960' ? numberOf(game.startFen) : null;
  return (
    <StartPosition
      fen={game.startFen}
      orientation="white"
      label={n == null ? 'FEN' : `#${n}`}
      title={settings.variant === 'chess960' ? chess960Label(game.startFen) : 'Start position'}
      bare
    />
  );
}

/** The opening of a round or pairing, opening the position after the book; "book" while it is secret (F19). */
function BookStart({ game, separator, short = false }: { game: Pairing | null; separator: string; short?: boolean }) {
  if (game?.opening == null || game.startFen == null) {
    return (
      <span title="Taken from the book, shown when its first game starts">
        {separator}book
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

/** " · #12" after a round of a Chess960 tournament, opening its start position; "drawn" while it is secret (F14). */
function RoundPosition({ fen }: { fen: string | null }) {
  if (fen == null) {
    return <span title="Drawn at the start, shown when the round's first game starts"> · drawn</span>;
  }
  const n = numberOf(fen);
  return (
    <>
      {' · '}
      <StartPosition fen={fen} orientation="white" label={n == null ? 'FEN' : `#${n}`} title={chess960Label(fen)} bare />
    </>
  );
}
