import { ResumeButton } from '@/components/Interruption';
import { Link } from '@/components/Link';
import { Counts } from '@/components/RoundProgress';
import { Card, CardHeader } from '@/components/ui/card';
import { shortNames } from '@/lib/names';
import { gameResult, labelOf, progressOf, rounds } from '@/lib/tournamentState';
import type { Pairing, TournamentView } from '@/lib/types';
import { cn } from '@/lib/utils';

/**
 * A game of a round, a link to it once it runs; `current` marks the game on screen, `name` shortens the
 * entrants (the whole names are in the tooltip). An interrupted game waiting for a resume has the Resume
 * button when the row knows its tournament (F06).
 */
export function GameRow({
  game,
  current,
  name = (entrant) => entrant,
  tournamentId,
}: {
  game: Pairing;
  current?: string;
  name?: (entrant: string) => string;
  tournamentId?: string;
}) {
  const label = labelOf(game);
  const players =
    game.white && game.black ? `${name(game.white)} – ${name(game.black)}` : `${name((game.white ?? game.black)!)} (bye)`;
  const full = game.white && game.black ? `${game.white} – ${game.black}` : `${game.white ?? game.black}`;
  const content = (
    <>
      <span className="text-muted-foreground w-12 tabular-nums">{label}</span>
      <span className="min-w-0 flex-1 truncate" title={full}>
        {players}
      </span>
      <span
        className={cn(
          game.status === 'playing' ? 'rounded bg-blue-600 px-1.5 text-xs font-semibold text-white' : 'tabular-nums',
          game.status === 'interrupted' && 'text-amber-700 dark:text-amber-400',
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
  if (tournamentId && game.status === 'interrupted' && game.resume && !game.resume.ready) {
    return (
      <div className="flex items-center gap-1 pr-2">
        {row}
        <ResumeButton tournamentId={tournamentId} label={label} />
      </div>
    );
  }
  return <div className="flex">{row}</div>;
}

/** Every round's games, linked, the PGN download once a game is played. */
export function Rounds({ view, current, single = false }: { view: TournamentView; current?: string; single?: boolean }) {
  if (view.games.length === 0) {
    return null;
  }
  const name = shortNames(view.entries.map((entry) => entry.id));
  const progress = progressOf(view);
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
      <div className={cn('grid gap-x-4 text-sm', !single && 'sm:grid-cols-2')}>
        {rounds(view.games).map(({ round, games }) => (
          <div key={round} className="py-1">
            <h3 className="text-muted-foreground flex justify-between px-3 text-xs font-semibold">
              <span>Round {round}</span>
              <Counts counts={progress.rounds.find((counts) => counts.round === round) ?? { completed: 0, running: 0, pending: 0 }} />
            </h3>
            {games.map((game) => (
              <GameRow
                key={labelOf(game)}
                game={game}
                current={current}
                name={name}
                tournamentId={view.status === 'running' ? view.id : undefined}
              />
            ))}
          </div>
        ))}
      </div>
    </Card>
  );
}
