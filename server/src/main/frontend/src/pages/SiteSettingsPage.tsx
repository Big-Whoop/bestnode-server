import { useEffect, useState } from 'react';
import { Panel, Problem, useSubmit } from '@/components/Form';
import { Switch } from '@/components/ui/switch';
import { accountApi } from '@/lib/api';
import { useSession } from '@/lib/session';

/** The site's settings, for admins: whether anyone may register; and which tablebases the server has (F16). */
export function SiteSettingsPage() {
  const { site, account, refresh } = useSession();
  const [open, setOpen] = useState<boolean | null>(null);
  const [loadFailure, setLoadFailure] = useState<string | null>(null);
  const submit = useSubmit();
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
