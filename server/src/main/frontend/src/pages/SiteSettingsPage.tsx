import { useEffect, useState } from 'react';
import { Panel, Problem, useSubmit } from '@/components/Form';
import { PauseBadge, PauseButtons } from '@/components/Pause';
import { UpdateCard } from '@/components/UpdateCard';
import { Switch } from '@/components/ui/switch';
import { accountApi, pauseApi } from '@/lib/api';
import { pauseLine } from '@/lib/pause';
import type { PauseView } from '@/lib/types';
import { useSession } from '@/lib/session';

/**
 * The site's settings, for admins: whether anyone may register, the pause (F24), the scheduled update (F27); and which
 * tablebases the server has (F16).
 */
export function SiteSettingsPage() {
  const { site, account, refresh } = useSession();
  const [open, setOpen] = useState<boolean | null>(null);
  const [loadFailure, setLoadFailure] = useState<string | null>(null);
  const [pause, setPause] = useState<PauseView | null | undefined>(undefined);
  const submit = useSubmit();
  useEffect(() => {
    pauseApi
      .site()
      .then((answer) => setPause(answer.pause ?? null))
      .catch((error: Error) => setLoadFailure(error.message));
  }, []);
  useEffect(() => {
    accountApi
      .siteSettings()
      .then((settings) => setOpen(settings.registrationOpen))
      .catch((error: Error) => setLoadFailure(error.message));
  }, []);
  if (account && !account.admin) {
    return (
      <Panel title="Site settings">
        <p className="text-sm">Only admins change the site's settings.</p>
      </Panel>
    );
  }
  return (
    <Panel title="Site settings">
      <Problem text={loadFailure ?? submit.failure} />
      {open != null && (
        <div className="flex flex-col gap-1">
          <Switch
            checked={open}
            label="Registration open"
            onCheckedChange={(checked) =>
              void submit.run(async () => {
                const saved = await accountApi.saveSiteSettings(checked);
                setOpen(saved.registrationOpen);
                await refresh();
              })
            }
          />
          <span className="text-muted-foreground text-xs">When closed, nobody can register and the link is hidden.</span>
        </div>
      )}
      {pause !== undefined && (
        <div className="flex flex-col gap-2" data-site-pause>
          <div className="flex flex-wrap items-center gap-2">
            <span className="text-sm font-semibold">Pause every tournament</span>
            {pause && <PauseBadge pause={pause} />}
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <PauseButtons
              mode={pause?.mode}
              resumable={pause != null}
              onPause={(mode) => void submit.run(async () => setPause((await pauseApi.pauseSite(mode)).pause ?? null))}
              onResume={() => void submit.run(async () => setPause((await pauseApi.resumeSite()).pause ?? null))}
            />
          </div>
          <span className={pause ? 'text-sm text-warning' : 'text-muted-foreground text-xs'}>
            {pause
              ? pauseLine(pause)
              : 'After running games: no new game starts, running games play to their end. After current moves: also no new move once each engine to move has moved; the clients keep their engines loaded, even across a server restart.'}
          </span>
        </div>
      )}
      <UpdateCard />
      {site && (
        <p className="text-sm" data-tablebases>
          {site.tablebasePieces > 0
            ? `Syzygy tablebases: complete up to ${site.tablebasePieces} pieces.`
            : 'Syzygy tablebases: none configured.'}{' '}
          <span className="text-muted-foreground text-xs">Set in the server's configuration (bestnode.tablebases).</span>
        </p>
      )}
    </Panel>
  );
}
