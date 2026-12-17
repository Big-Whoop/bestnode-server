import { useEffect, useState } from 'react';
import { Field, input, Notice, Panel, Problem, useSubmit } from '@/components/Form';
import { PauseBadge, PauseButtons } from '@/components/Pause';
import { ContactCard } from '@/components/ContactCard';
import { SitePagesCard } from '@/components/SitePagesCard';
import { TablebaseCard } from '@/components/TablebaseCard';
import { UpdateCard } from '@/components/UpdateCard';
import { Button } from '@/components/ui/button';
import { Switch } from '@/components/ui/switch';
import { accountApi, pauseApi, seriesApi } from '@/lib/api';
import { pauseLine } from '@/lib/pause';
import type { PauseView, SeriesView } from '@/lib/types';
import { when } from '@/lib/update';
import { useSession } from '@/lib/session';

/**
 * The site's settings, for admins: whether anyone may register, the pause (F24), the site's own pages and the contact
 * form (F47), where admin notifications go (F50), the scheduled update (F27), and the tablebases the server has and
 * downloads (F16, F32).
 */
export function SiteSettingsPage() {
  const { account, site, refresh } = useSession();
  const [notifications, setNotifications] = useState<{ address: string; mailWorks: boolean } | null>(null);
  const [open, setOpen] = useState<boolean | null>(null);
  const [usersSeries, setUsersSeries] = useState<boolean | null>(null);
  const [soon, setSoon] = useState<SeriesView[]>([]);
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
      .then((settings) => {
        setOpen(settings.registrationOpen);
        setUsersSeries(settings.usersMayCreateSeries);
        setNotifications({ address: settings.adminNotificationAddress ?? '', mailWorks: settings.mailWorks });
      })
      .catch((error: Error) => setLoadFailure(error.message));
  }, []);
  // F34: while the site is paused, the series with a start in the next 24 hours, which an admin may pause too
  useEffect(() => {
    if (!pause) {
      setSoon([]);
      return;
    }
    const horizon = Date.now() + 24 * 3_600_000;
    seriesApi
      .list()
      .then((all) => setSoon(all.filter((each) => each.state === 'active' && (each.rule.backToBack || (each.nextStart && Date.parse(each.nextStart) <= horizon)))))
      .catch(() => setSoon([]));
  }, [pause]);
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
      {usersSeries != null && (
        <div className="flex flex-col gap-1">
          <Switch
            checked={usersSeries}
            label="Users may create series"
            onCheckedChange={(checked) =>
              void submit.run(async () => {
                const saved = await accountApi.saveUsersMayCreateSeries(checked);
                setUsersSeries(saved.usersMayCreateSeries);
                await refresh();
              })
            }
          />
          <span className="text-muted-foreground text-xs">
            When on, every user may create recurring tournaments (series), up to the server's limit each; admins always may.
          </span>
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
          {soon.length > 0 && (
            <div className="flex flex-col gap-1 text-sm" data-pause-series-offer>
              <span>Series that start a tournament within 24 hours (it starts, its games wait for the pause):</span>
              <ul className="text-muted-foreground flex flex-col gap-0.5">
                {soon.map((each) => (
                  <li key={each.id}>
                    {each.name}: {each.nextStart ? when(each.nextStart) : 'back to back, when the running one ends'}
                  </li>
                ))}
              </ul>
              <div>
                <Button
                  variant="outline"
                  onClick={() =>
                    void submit.run(async () => {
                      await Promise.all(soon.map((each) => seriesApi.pause(each.id)));
                      setSoon([]);
                    })
                  }
                >
                  Also pause these series
                </Button>
              </div>
            </div>
          )}
        </div>
      )}
      <SitePagesCard onChanged={() => void refresh()} />
      <ContactCard onChanged={() => void refresh()} />
      {notifications && !site?.yolo && <AdminNotificationsSection saved={notifications.address} mailWorks={notifications.mailWorks} />}
      <UpdateCard />
      <TablebaseCard onChanged={() => void refresh()} />
    </Panel>
  );
}

/** The address that admin notifications go to, with a test mail (F50). */
function AdminNotificationsSection({ saved: initial, mailWorks }: { saved: string; mailWorks: boolean }) {
  const [saved, setSaved] = useState(initial);
  const [address, setAddress] = useState(initial);
  const [sent, setSent] = useState<string | null>(null);
  const submit = useSubmit();
  const changed = address.trim().toLowerCase() !== saved;
  return (
    <form
      className="flex flex-col gap-2"
      data-admin-notifications
      onSubmit={(event) => {
        event.preventDefault();
        setSent(null);
        void submit.run(async () => {
          const answer = await accountApi.saveAdminNotificationAddress(address.trim());
          const stored = answer.adminNotificationAddress ?? '';
          setSaved(stored);
          setAddress(stored);
        });
      }}
    >
      <span className="text-sm font-semibold">Admin notifications</span>
      <Field
        label="Notification address"
        problem={submit.problems.adminNotificationAddress}
        hint="New confirmed registrations are mailed to this address. Leave empty for none."
      >
        <input className={input} type="email" value={address} onChange={(e) => setAddress(e.target.value)} />
      </Field>
      {!mailWorks && <span className="text-sm text-warning">This server cannot send mail: its operator has not set up a mail server.</span>}
      <Problem text={submit.failure} />
      {sent && <Notice>A test mail was sent to {sent}.</Notice>}
      <div className="flex flex-wrap gap-2">
        <Button type="submit" disabled={submit.busy || !changed}>
          Save
        </Button>
        <Button
          type="button"
          variant="outline"
          disabled={submit.busy || changed || saved === ''}
          onClick={() => {
            setSent(null);
            void submit.run(async () => {
              await accountApi.testAdminNotification();
              setSent(saved);
            });
          }}
        >
          Send test mail
        </Button>
      </div>
    </form>
  );
}
