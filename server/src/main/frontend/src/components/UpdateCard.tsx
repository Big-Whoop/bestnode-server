import { t } from '@/lib/i18n';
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
      <span className="text-sm font-semibold">{t('updateCard.title')}</span>
      <ReleaseSection update={update} onSkip={async () => show((await updateApi.skip()).update, true)} />
      {scheduled && update && !update.earlyAccess && (
        <span className="text-sm text-warning">
          {t(update.clientVersion ? 'updateCard.scheduledClients' : 'updateCard.scheduled', {
            when: when(update.at),
            by: update.by ?? t('updateCard.anAdmin'),
            version: update.clientVersion ?? '',
            time: clockTime(update.reconnectAt),
          })}
        </span>
      )}
      {underWay && <span className="text-sm text-warning">{t('updateCard.underWay')}</span>}
      {ended && <span className="text-sm">{ended}</span>}
      {!underWay && (
        <>
          <div className="grid gap-2 sm:grid-cols-3">
            <Field label={t('updateCard.at')} problem={submit.problems.at}>
              <input className={input} type="datetime-local" value={at} onChange={(e) => setAt(e.target.value)} />
            </Field>
            <Field label={t('updateCard.serverVersion')} problem={submit.problems.serverVersion}>
              <input className={input} placeholder="0.11.0" value={serverVersion} onChange={(e) => setServerVersion(e.target.value)} />
            </Field>
            <Field label={t('updateCard.clientVersion')} problem={submit.problems.clientVersion}>
              <input className={input} placeholder={t('updateCard.keep')} value={clientVersion} onChange={(e) => setClientVersion(e.target.value)} />
            </Field>
          </div>
          {preview && preview.length > 0 && (
            <ul className="flex flex-col gap-0.5 text-sm" data-update-preview>
              {preview.map((cutoff) => (
                <li key={cutoff.tournamentId}>
                  {cutoff.passed
                    ? t('updateCard.cutoffPassed', { name: cutoff.name, count: cutoff.notStarted })
                    : t('updateCard.cutoff', { name: cutoff.name, time: clockTime(cutoff.cutoff), count: cutoff.notStarted })}
                </li>
              ))}
            </ul>
          )}
          {preview && preview.length === 0 && <span className="text-muted-foreground text-xs">{t('updateCard.nothing')}</span>}
          {iso && occurrences.length > 0 && (
            <ul className="flex flex-col gap-0.5 text-sm" data-update-series>
              {occurrences.map((occurrence) => (
                <li key={`${occurrence.name}-${occurrence.due}`}>
                  {occurrence.due ? (
                    t(new Date(occurrence.due) >= new Date(iso) ? 'updateCard.seriesAfterUpdate' : 'updateCard.seriesDue', {
                      name: occurrence.name,
                      opens: when(occurrence.opensAt),
                      time: clockTime(occurrence.due),
                    })
                  ) : (
                    t('updateCard.seriesMay', { name: occurrence.name, after: occurrence.after ?? t('updateCard.theOneBefore') })
                  )}
                </li>
              ))}
            </ul>
          )}
          <span className="text-muted-foreground text-xs">
            {update
              ? t('updateCard.explainKnown', { minutes: Math.round(update.marginMs / 60_000), time: clockTime(update.reconnectAt) })
              : t('updateCard.explain')}
          </span>
          <Problem text={submit.failure} />
          <div className="flex flex-wrap gap-2">
            <Button
              disabled={!iso || submit.busy}
              onClick={() =>
                void submit.run(async () => show((await updateApi.schedule(iso as string, serverVersion, clientVersion)).update, true))
              }
            >
              {scheduled ? t('updateCard.change') : t('updateCard.schedule')}
            </Button>
            {scheduled && (
              <Button
                variant="outline"
                disabled={submit.busy}
                onClick={() => {
                  if (window.confirm(t('updateCard.cancelQuestion'))) {
                    void submit.run(async () => {
                      show((await updateApi.cancel()).update, true);
                    });
                  }
                }}
              >
                {t('updateCard.cancel')}
              </Button>
            )}
          </div>
        </>
      )}
    </div>
  );
}
