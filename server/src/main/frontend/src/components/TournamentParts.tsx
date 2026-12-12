import { Link } from '@/components/Link';
import { Card, CardHeader } from '@/components/ui/card';
import { formatPoints, gameResult, rounds } from '@/lib/tournamentState';
import type { Pairing, TournamentView } from '@/lib/types';
import { cn } from '@/lib/utils';

/** Standings with points, Sonneborn-Berger, wins, games and the crosstable. */
export function StandingsTable({ view }: { view: TournamentView }) {
  const { standings, crosstable } = view.standings;
  if (standings.length === 0) {
    return null;
  }
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">Standings</h2>
      </CardHeader>
      <div className="overflow-x-auto">
        <table className="w-full text-sm whitespace-nowrap tabular-nums">
          <thead className="text-muted-foreground text-xs">
            <tr className="border-b border-border">
              <th className="px-3 py-1 text-left">#</th>
              <th className="px-3 py-1 text-left">Entry</th>
              <th className="px-2 py-1 text-right">Pts</th>
              <th className="px-2 py-1 text-right" title="Sonneborn-Berger">SB</th>
              <th className="px-2 py-1 text-right">Wins</th>
              <th className="px-2 py-1 text-right">Games</th>
              {crosstable.map((row, index) => (
                <th key={row.client} className="px-2 py-1 text-center" title={row.client}>
                  {index + 1}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {standings.map((standing, index) => {
              const row = crosstable.find((candidate) => candidate.client === standing.client);
              return (
                <tr key={standing.client} className="border-b border-border last:border-0">
                  <td className="px-3 py-1">{standing.shared ? `${standing.place}=` : standing.place}</td>
                  <td className={`px-3 py-1 font-medium ${standing.withdrawn ? 'text-muted-foreground line-through' : ''}`}>
                    {index + 1}. {standing.client}
                  </td>
                  <td className="px-2 py-1 text-right font-semibold">{formatPoints(standing.points)}</td>
                  <td className="px-2 py-1 text-right">{standing.sonnebornBerger.toFixed(2)}</td>
                  <td className="px-2 py-1 text-right">{standing.wins}</td>
                  <td className="px-2 py-1 text-right">{standing.played}</td>
                  {crosstable.map((opponent) => (
                    <td key={opponent.client} className="px-2 py-1 text-center">
                      {opponent.client === standing.client ? (
                        <span className="text-muted-foreground">×</span>
                      ) : (
                        (row?.results[opponent.client] ?? []).join(' ')
                      )}
                    </td>
                  ))}
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    </Card>
  );
}

/** A game of a round, a link to it once it runs; `current` marks the game on screen. */
export function GameRow({ game, current }: { game: Pairing; current?: string }) {
  const label = `${game.round}.${game.board}.${game.game}`;
  const players = game.white && game.black ? `${game.white} – ${game.black}` : `${game.white ?? game.black} (bye)`;
  const content = (
    <>
      <span className="text-muted-foreground w-12 tabular-nums">{label}</span>
      <span className="min-w-0 flex-1 truncate">{players}</span>
      <span className={game.status === 'playing' ? 'rounded bg-red-600 px-1.5 text-xs font-semibold text-white' : 'tabular-nums'}>
        {game.status === 'playing' ? 'live' : gameResult(game)}
      </span>
    </>
  );
  return game.gameId && (game.status === 'playing' || game.status === 'played') ? (
    <Link
      href={`/games/${encodeURIComponent(game.gameId)}`}
      className={cn('flex items-center gap-3 px-3 py-1.5 hover:bg-muted', game.gameId === current && 'bg-primary/15 font-semibold')}
    >
      {content}
    </Link>
  ) : (
    <div className="flex items-center gap-3 px-3 py-1.5">{content}</div>
  );
}

/** Every round's games, linked, the PGN download once a game is played. */
export function Rounds({ view, current }: { view: TournamentView; current?: string }) {
  if (view.games.length === 0) {
    return null;
  }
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
      <div className="grid gap-x-4 text-sm sm:grid-cols-2">
        {rounds(view.games).map(({ round, games }) => (
          <div key={round} className="py-1">
            <h3 className="text-muted-foreground px-3 text-xs font-semibold">Round {round}</h3>
            {games.map((game) => (
              <GameRow key={`${game.round}.${game.board}.${game.game}`} game={game} current={current} />
            ))}
          </div>
        ))}
      </div>
    </Card>
  );
}
