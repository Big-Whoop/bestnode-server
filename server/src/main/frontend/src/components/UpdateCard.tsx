import { useContext, useEffect, useState } from 'react';
import { SiteUpdateChanged } from '@/components/UpdateNotice';
import { Field, Problem, input, useSubmit } from '@/components/Form';
import { ReleaseSection } from '@/components/ReleaseSection';
import { Button } from '@/components/ui/button';
import { seriesApi, updateApi } from '@/lib/api';
import { clockTime } from '@/lib/pause';
import type { SeriesUpcoming, SiteUpdate, UpdateCutoff } from '@/lib/types';
import { isoToLocal, localToIso, updateNotice, when } from '@/lib/update';

/**
 * The site settings' card "Update" (F27): an admin schedules an update of server and clients at T, sees what the
 * cutoffs mean for the tournaments, changes or cancels it until T; above it the server's own version and releases (F28).
 */
export function UpdateCard() {
  const [update, setUpdate] = useState<SiteUpdate | null | undefined>(undefined);
  const [at, setAt] = useState('');
  const [serverVersion, setServerVersion] = useState('');
  const [clientVersion, setClientVersion] = useState('');
  const [preview, setPreview] = useState<UpdateCutoff[] | null>(null);
  const [occurrences, setOccurrences] = useState<SeriesUpcoming[]>([]);
  const submit = useSubmit();
  const changed = useContext(SiteUpdateChanged);
  const show = (next: SiteUpdate | null | undefined, tell = false) => {
    setUpdate(next ?? null);
    if (tell) {
      changed(next ?? null);
    }
    if (next && next.state === 'scheduled') {
      setAt(isoToLocal(next.at));
      setServerVersion(next.serverVersion ?? '');
      setClientVersion(next.clientVersion ?? '');
    }
  };
  useEffect(() => {
    updateApi
      .get()
      .then((answer) => show(answer.update))
      .catch(() => setUpdate(null));
  }, []);
  const iso = localToIso(at);
  useEffect(() => {
    if (!iso) {
      setPreview(null);
      return;
    }
    let active = true;
    updateApi
      .preview(iso)
      .then((cutoffs) => active && setPreview(cutoffs))
      .catch(() => active && setPreview(null));
    // F34: tournaments of series that open and start before T + 30 min; the open ones are among the cutoffs already
    seriesApi
      .occurrences(iso)
      .then((found) => active && setOccurrences(found.filter((each) => !each.tournamentId)))
      .catch(() => active && setOccurrences([]));
    return () => {
      active = false;
    };
  }, [iso]);
  if (update === undefined) {
    return null;
  }
  const scheduled = update?.state === 'scheduled';
  const underWay = update?.state === 'updating';
  const ended = update && (update.state === 'done' || update.state === 'failed') ? updateNotice(update) : null;
  return (
    <div className="flex flex-col gap-2" data-site-update>
      <span className="text-sm font-semibold">Update server and clients</span>
      <ReleaseSection update={update} onSkip={async () => show((await updateApi.skip()).update, true)} />
      {scheduled && update && !update.earlyAccess && (
        <span className="text-sm text-warning">
          Scheduled {when(update.at)} by {update.by ?? 'an admin'}
          {update.clientVersion ? `; clients need ${update.clientVersion}` : ''}. Clients reconnect from{' '}
          {clockTime(update.reconnectAt)}.
        </span>
      )}
      {underWay && <span className="text-sm text-warning">The update is under way.</span>}
      {ended && <span className="text-sm">{ended}</span>}
      {!underWay && (
        <>
          <div className="grid gap-2 sm:grid-cols-3">
            <Field label="At" problem={submit.problems.at}>
              <input className={input} type="datetime-local" value={at} onChange={(e) => setAt(e.target.value)} />
            </Field>
            <Field label="Server version" problem={submit.problems.serverVersion}>
              <input className={input} placeholder="0.11.0" value={serverVersion} onChange={(e) => setServerVersion(e.target.value)} />
            </Field>
            <Field label="Client version" problem={submit.problems.clientVersion}>
              <input className={input} placeholder="keep" value={clientVersion} onChange={(e) => setClientVersion(e.target.value)} />
            </Field>
          </div>
          {preview && preview.length > 0 && (
            <ul className="flex flex-col gap-0.5 text-sm" data-update-preview>
              {preview.map((cutoff) => (
                <li key={cutoff.tournamentId}>
                  {cutoff.name}:{' '}
                  {cutoff.passed
                    ? `no new game from now on, ${cutoff.notStarted} not started yet`
                    : `no new game after ${clockTime(cutoff.cutoff)}, ${cutoff.notStarted} not started yet`}
                </li>
              ))}
            </ul>
          )}
          {preview && preview.length === 0 && <span className="text-muted-foreground text-xs">No tournament registers or runs.</span>}
          {iso && occurrences.length > 0 && (
            <ul className="flex flex-col gap-0.5 text-sm" data-update-series>
              {occurrences.map((occurrence) => (
                <li key={`${occurrence.name}-${occurrence.due}`}>
                  {occurrence.due ? (
                    <>
                      {occurrence.name} (series): opens {when(occurrence.opensAt)}, starts {clockTime(occurrence.due)}
                      {new Date(occurrence.due) >= new Date(iso) ? ', after the update' : ''}
                    </>
                  ) : (
                    `${occurrence.name} (series) may start before the update, when ${occurrence.after ?? 'the one before'} ends`
                  )}
                </li>
              ))}
            </ul>
          )}
          <span className="text-muted-foreground text-xs">
            Each tournament gets no new game after T − (2 × clock + 120 × increment) − the margin
            {update ? ` (${Math.round(update.marginMs / 60_000)} min)` : ''}. At T the clients are told to update and to
            reconnect a little later{update ? ` (at ${clockTime(update.reconnectAt)})` : ''}; games still running continue as
            replacement games. Without self-update the server then stops: start the new version.
          </span>
          <Problem text={submit.failure} />
          <div className="flex flex-wrap gap-2">
            <Button
              disabled={!iso || submit.busy}
              onClick={() =>
                void submit.run(async () => show((await updateApi.schedule(iso as string, serverVersion, clientVersion)).update, true))
              }
            >
              {scheduled ? 'Change' : 'Schedule'}
            </Button>
            {scheduled && (
              <Button
                variant="outline"
                disabled={submit.busy}
                onClick={() => {
                  if (window.confirm('Cancel the update? Every tournament assigns games again at once.')) {
                    void submit.run(async () => {
                      show((await updateApi.cancel()).update, true);
                    });
                  }
                }}
              >
                Cancel update
              </Button>
            )}
          </div>
        </>
      )}
    </div>
  );
}
