import { t } from '@/lib/i18n';
import { useContext, useEffect, useState } from 'react';
import { SiteUpdateChanged } from '@/components/UpdateNotice';
import { Field, Problem, input, useSubmit } from '@/components/Form';
import { ReleaseSection } from '@/components/ReleaseSection';
import { Button } from '@/components/ui/button';
import { updateApi } from '@/lib/api';
import { clockTime } from '@/lib/pause';
import type { SiteUpdate, SiteUpdateView } from '@/lib/types';
import { isoToLocal, localToIso, updateNotice, when } from '@/lib/update';

/**
 * The site settings' card "Update" (F27): an admin schedules an update of server and clients at T, and changes or
 * cancels it until then; the games are held for it (F53). Above it the server's own version and releases (F28).
 */
export function UpdateCard() {
  const [update, setUpdate] = useState<SiteUpdate | null | undefined>(undefined);
  const [at, setAt] = useState('');
  const [serverVersion, setServerVersion] = useState('');
  const [clientVersion, setClientVersion] = useState('');
  const submit = useSubmit();
  const changed = useContext(SiteUpdateChanged);
  const show = (answer: SiteUpdateView, tell = false) => {
    const next = answer.update ?? null;
    setUpdate(next);
    if (tell) {
      changed(answer);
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
      .then((answer) => show(answer))
      .catch(() => setUpdate(null));
  }, []);
  const iso = localToIso(at);
  if (update === undefined) {
    return null;
  }
  const scheduled = update?.state === 'scheduled';
  const underWay = update?.state === 'updating';
  const ended = update && (update.state === 'done' || update.state === 'failed') ? updateNotice({ update }) : null;
  return (
    <div className="flex flex-col gap-2" data-site-update>
      <span className="text-sm font-semibold">{t('updateCard.title')}</span>
      <ReleaseSection update={update} onSkip={async () => show(await updateApi.skip(), true)} />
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
      {scheduled && update && update.waitingGames > 0 && (
        <span className="text-sm text-warning">{t('update.waiting', { count: update.waitingGames })}</span>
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
          <span className="text-muted-foreground text-xs">{t('updateCard.explain')}</span>
          <Problem text={submit.failure} />
          <div className="flex flex-wrap gap-2">
            <Button
              disabled={!iso || submit.busy}
              onClick={() =>
                void submit.run(async () => show(await updateApi.schedule(iso as string, serverVersion, clientVersion), true))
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
                      show(await updateApi.cancel(), true);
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
