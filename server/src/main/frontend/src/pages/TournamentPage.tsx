import { TournamentFollow } from '@/components/Follow';
import { Link } from '@/components/Link';
import { TournamentDetail } from '@/components/TournamentDetail';
import { useTournamentStream } from '@/lib/api';

/** One tournament, live: its detail view. */
export function TournamentPage({ id }: { id: string }) {
  const state = useTournamentStream(id);
  if (state.deleted) {
    return (
      <p className="text-muted-foreground p-4 text-sm">
        The tournament was deleted. <Link href="/tournaments" className="underline">All tournaments</Link>
      </p>
    );
  }
  if (!state.view) {
    return <p className="text-muted-foreground p-4 text-sm">{state.error ?? 'Loading the tournament…'}</p>;
  }
  return <TournamentDetail view={state.view} error={state.error} follow={<TournamentFollow view={state.view} />} />;
}
