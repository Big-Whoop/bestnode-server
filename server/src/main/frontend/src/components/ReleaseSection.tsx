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
        This server runs <span className="font-semibold">{release.version}</span>
        {earlyAccess ? ' in early access: it installs every release once no game runs.' : '.'}
      </span>
      <span className="text-muted-foreground text-xs">
        {release.selfUpdate ? 'Self-update on' : 'Self-update off'}
        {release.selfUpdateNote ? `: ${release.selfUpdateNote}` : ''}.
      </span>
      {release.latest ? (
        <span>
          Newest release: {release.latest}
          {release.notes && (
            <>
              {' '}
              (
              <a className="underline" href={release.notes} target="_blank" rel="noreferrer">
                notes
              </a>
              )
            </>
          )}
          {release.prepared.includes(release.latest) ? ', downloaded and verified.' : '.'}
        </span>
      ) : (
        <span className="text-muted-foreground">
          {release.checking ?? 'No newer release'}
          {release.lastCheck ? ` (checked ${when(release.lastCheck)})` : ''}.
        </span>
      )}
      {release.preparing && <span className="text-muted-foreground">Downloading {release.preparing}…</span>}
      {release.failure && <span className="text-danger">{release.failure}</span>}
      {release.broken && (
        <span className="text-danger">
          {release.broken.version} was undone: {release.broken.reason}
        </span>
      )}
      {waiting && (
        <span className="text-warning" data-early-access>
          Early access installs {waiting.serverVersion} once {waiting.runningGames ?? 0} running{' '}
          {waiting.runningGames === 1 ? 'game has' : 'games have'} ended.
        </span>
      )}
      {release.skipped.length > 0 && (
        <span className="text-muted-foreground text-xs">Skipped: {release.skipped.join(', ')}.</span>
      )}
      <Problem text={submit.failure} />
      <div className="flex flex-wrap gap-2">
        <Button
          variant="outline"
         
          disabled={submit.busy || release.checking != null}
          onClick={() => void submit.run(async () => setRelease(await releaseApi.check()))}
        >
          Check now
        </Button>
        {waiting && (
          <Button
            variant="outline"
           
            disabled={submit.busy}
            onClick={() => {
              if (window.confirm(`Skip ${waiting.serverVersion}? Early access waits for the next release.`)) {
                void submit.run(async () => {
                  await onSkip();
                  setRelease(await releaseApi.get());
                });
              }
            }}
          >
            Skip {waiting.serverVersion}
          </Button>
        )}
      </div>
    </div>
  );
}
