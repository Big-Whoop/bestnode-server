import { t } from '@/lib/i18n';
import { Rich } from '@/components/Rich';
import { useEffect, useState } from 'react';
import { Problem, useSubmit } from '@/components/Form';
import { Button } from '@/components/ui/button';
import { releaseApi } from '@/lib/api';
import type { ReleaseView, SiteUpdate } from '@/lib/types';
import { when } from '@/lib/update';

/**
 * The Update card's part on the server's own version (F28): the running version, the newest release with a check,
 * whether and where the server updates itself, and in early access the version it waits to install, which an admin
 * may skip.
 */
export function ReleaseSection({ update, onSkip }: { update: SiteUpdate | null; onSkip: () => Promise<void> }) {
  const [release, setRelease] = useState<ReleaseView | null>(null);
  const submit = useSubmit();
  useEffect(() => {
    releaseApi
      .get()
      .then(setRelease)
      .catch(() => setRelease(null));
  }, []);
  if (!release) {
    return null;
  }
  const earlyAccess = release.mode === 'early-access';
  const waiting = update?.state === 'scheduled' && update.earlyAccess ? update : null;
  return (
    <div className="flex flex-col gap-1 text-sm" data-release>
      <span>
        <Rich
          k={earlyAccess ? 'release.runsEarly' : 'release.runs'}
          params={{ version: release.version }}
          tags={{ b: (text) => <span className="font-semibold">{text}</span> }}
        />
      </span>
      <span className="text-muted-foreground text-xs">
        {release.selfUpdate ? t('release.selfUpdateOn') : t('release.selfUpdateOff')}
        {release.selfUpdateNote ? `: ${release.selfUpdateNote}` : ''}.
      </span>
      {release.latest ? (
        <span>
          {t('release.newest', { version: release.latest })}
          {release.notes && (
            <>
              {' '}
              (
              <a className="underline" href={release.notes} target="_blank" rel="noreferrer">
                {t('release.notes')}
              </a>
              )
            </>
          )}
          {release.prepared.includes(release.latest) ? t('release.verified') : '.'}
        </span>
      ) : (
        <span className="text-muted-foreground">
          {release.checking ?? t('release.noNewer')}
          {release.lastCheck ? ` ${t('release.checked', { when: when(release.lastCheck) })}` : ''}.
        </span>
      )}
      {release.preparing && <span className="text-muted-foreground">{t('release.downloading', { version: release.preparing })}</span>}
      {release.failure && <span className="text-danger">{release.failure}</span>}
      {release.broken && (
        <span className="text-danger">
          {t('release.undone', { version: release.broken.version, reason: release.broken.reason })}
        </span>
      )}
      {waiting && (
        <span className="text-warning" data-early-access>
          {t('release.earlyWaits', { version: waiting.serverVersion ?? '', count: waiting.runningGames ?? 0 })}
        </span>
      )}
      {release.skipped.length > 0 && (
        <span className="text-muted-foreground text-xs">{t('release.skipped', { versions: release.skipped.join(', ') })}</span>
      )}
      <Problem text={submit.failure} />
      <div className="flex flex-wrap gap-2">
        <Button
          variant="outline"
         
          disabled={submit.busy || release.checking != null}
          onClick={() => void submit.run(async () => setRelease(await releaseApi.check()))}
        >
          {t('release.check')}
        </Button>
        {waiting && (
          <Button
            variant="outline"
           
            disabled={submit.busy}
            onClick={() => {
              if (window.confirm(t('release.skipQuestion', { version: waiting.serverVersion ?? '' }))) {
                void submit.run(async () => {
                  await onSkip();
                  setRelease(await releaseApi.get());
                });
              }
            }}
          >
            {t('release.skip', { version: waiting.serverVersion ?? '' })}
          </Button>
        )}
      </div>
    </div>
  );
}
