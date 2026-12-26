import { Problem } from '@/components/Form';
import { Link } from '@/components/Link';
import { StateBadge } from '@/components/SeriesParts';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { rotationsApi, usePolled } from '@/lib/api';
import { t } from '@/lib/i18n';
import { comesNext } from '@/lib/rotation';
import { mayCreateSeries } from '@/lib/series';
import { useSession } from '@/lib/session';
import type { RotationView } from '@/lib/types';

/** The rotations above the series (F52), or nothing where there is none and the viewer may create none. */
export function RotationsCard() {
  const { account, site } = useSession();
  const { data, error } = usePolled(rotationsApi.list, 30_000, [account?.username]);
  const creates = mayCreateSeries(account, site);
  const rotations = data ?? [];
  if (error) {
    return <Problem text={error} />;
  }
  if (rotations.length === 0 && !creates) {
    return null;
  }
  return (
    <Card data-rotations>
      <CardHeader>
        <h2 className="font-semibold">{t('rotation.title')}</h2>
        <span className="text-muted-foreground text-sm">{rotations.length}</span>
        {creates && (
          <Link
            href="/rotations/new"
            className="border-border bg-background hover:bg-muted ml-auto inline-flex h-8 items-center rounded-md border px-3 text-sm font-medium"
          >
            {t('rotation.new')}
          </Link>
        )}
      </CardHeader>
      {data && rotations.length === 0 && <CardContent className="text-muted-foreground text-sm">{t('rotation.none')}</CardContent>}
      <div className="divide-border divide-y text-sm">
        {rotations.map((each) => (
          <Link key={each.id} href={`/rotations/${encodeURIComponent(each.id)}`} className="hover:bg-muted flex flex-col gap-0.5 px-3 py-2" data-rotation-row>
            <span className="flex flex-wrap items-center gap-2">
              <span className="font-medium">{each.name}</span>
              <StateBadge state={each.state} />
              {each.owner && <span className="text-muted-foreground">{t('seriesPage.by', { owner: each.owner })}</span>}
            </span>
            <span className="text-muted-foreground">
              <Order rotation={each} />
            </span>
          </Link>
        ))}
      </div>
    </Card>
  );
}

/** The series that take part in their order, "A → B → C", the running one in blue. */
export function Order({ rotation }: { rotation: RotationView }) {
  const members = rotation.members.filter((each) => each.active);
  const next = comesNext(rotation);
  return (
    <>
      {members.map((each, index) => {
        const running = rotation.running.some((one) => one.seriesId === each.seriesId);
        return (
          <span key={each.seriesId}>
            {index > 0 && ' → '}
            <span className={running ? 'text-info font-medium' : each.seriesId === next ? 'text-foreground font-medium' : undefined}>{each.name}</span>
          </span>
        );
      })}
    </>
  );
}
