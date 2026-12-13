import { Modal } from '@/components/Follow';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { formatElo, formatError, formatPercent, headToHead } from '@/lib/elo';
import type { StandingsSummary, TournamentView } from '@/lib/types';

const select =
  'h-8 min-w-0 max-w-full rounded-md border border-border bg-background px-2 text-sm focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring';

const PENTANOMIAL = ['LL', 'LD', 'DD+WL', 'WD', 'WW'];

const MODELS = {
  trinomial: 'Each game counted on its own (wins, draws, losses).',
  pentanomial: 'Each pair of games from one opening with colours swapped counted as one unit, as Fishtest does.',
} as const;

/** The head-to-head of `a` against `b`: Elo difference with its 95 % interval, LOS, results and pairs (F18). */
export function HeadToHeadBody({ view, a, b, name }: { view: TournamentView; a: string; b: string; name: (entrant: string) => string }) {
  const result = headToHead(view.games, a, b);
  if (!result) {
    return <p className="text-muted-foreground">No counted game between {name(a)} and {name(b)} yet.</p>;
  }
  return (
    <div className="flex flex-col gap-2 tabular-nums">
      <p className="font-semibold">
        {name(a)} vs {name(b)}: {formatElo(result.elo, 1)} <span className="text-muted-foreground">{formatError(result.error, 1)}</span> Elo, LOS{' '}
        {formatPercent(result.los, 1)}
      </p>
      <p>
        W {result.wins} · D {result.draws} · L {result.losses} ({result.games} {result.games === 1 ? 'game' : 'games'}), score{' '}
        {formatPercent(result.score, 1)}, draws {formatPercent(result.drawRatio, 1)}
      </p>
      {result.pairs && (
        <table className="w-full max-w-xs text-center text-xs">
          <thead className="text-muted-foreground">
            <tr>
              {PENTANOMIAL.map((label) => (
                <th key={label} className="px-1 font-normal">
                  {label}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            <tr>
              {result.pairs.map((count, k) => (
                <td key={PENTANOMIAL[k]} className="px-1">
                  {count}
                </td>
              ))}
            </tr>
          </tbody>
        </table>
      )}
      <p className="text-muted-foreground text-xs">
        <span title={MODELS[result.model]} className="underline decoration-dotted">
          {result.model}
        </span>
        {result.pairs && ` · ${result.pairs.reduce((sum, count) => sum + count, 0)} pairs`}
        {result.waiting && ' · 1 game waiting for its pair'}
      </p>
    </div>
  );
}

/** A dialog with the head-to-head of two entries, either of which can be changed; live with the view. */
export function HeadToHeadDialog({
  view,
  pair,
  onPair,
  onClose,
  name,
}: {
  view: TournamentView;
  pair: [string, string];
  onPair: (pair: [string, string]) => void;
  onClose: () => void;
  name: (entrant: string) => string;
}) {
  const entrants = view.standings.standings.length > 0 ? view.standings.standings.map((standing) => standing.entrant) : view.entries.map((entry) => entry.id);
  const [a, b] = pair;
  const chooser = (value: string, other: string, change: (entrant: string) => void, label: string) => (
    <select className={select} value={value} aria-label={label} onChange={(event) => change(event.target.value)}>
      {entrants
        .filter((entrant) => entrant !== other)
        .map((entrant) => (
          <option key={entrant} value={entrant}>
            {name(entrant)}
          </option>
        ))}
    </select>
  );
  return (
    <Modal label="Head-to-head" onCancel={onClose}>
      <h2 className="font-semibold">Head-to-head</h2>
      <div className="flex flex-wrap items-center gap-2">
        {chooser(a, b, (entrant) => onPair([entrant, b]), 'First entry')}
        <span className="text-muted-foreground">vs</span>
        {chooser(b, a, (entrant) => onPair([a, entrant]), 'Second entry')}
      </div>
      <HeadToHeadBody view={view} a={a} b={b} name={name} />
      <div className="flex justify-end">
        <Button data-default onClick={onClose}>
          Close
        </Button>
      </div>
    </Modal>
  );
}

/** A tournament of two entries: their match as testers read it, above the standings. */
export function MatchBox({ view, name }: { view: TournamentView; name: (entrant: string) => string }) {
  const entrants = view.standings.standings.length > 0 ? view.standings.standings.map((standing) => standing.entrant) : view.entries.map((entry) => entry.id);
  if (entrants.length !== 2 || !headToHead(view.games, entrants[0], entrants[1])) {
    return null;
  }
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">Match</h2>
      </CardHeader>
      <CardContent className="text-sm">
        <HeadToHeadBody view={view} a={entrants[0]} b={entrants[1]} name={name} />
      </CardContent>
    </Card>
  );
}

/** `30 games: White 9, draws 17, Black 4 (57 % draws)`; null before the first counted game. */
export function summaryText(summary: StandingsSummary | null | undefined): string | null {
  if (!summary || summary.games === 0) {
    return null;
  }
  const games = `${summary.games} ${summary.games === 1 ? 'game' : 'games'}`;
  return `${games}: White ${summary.whiteWins}, draws ${summary.draws}, Black ${summary.blackWins} (${Math.round((summary.draws / summary.games) * 100)} % draws)`;
}
