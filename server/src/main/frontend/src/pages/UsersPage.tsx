import { locale, t } from '@/lib/i18n';
import { stateWord } from '@/lib/series';
import { useState } from 'react';
import { Field, input, Notice, Problem, useSubmit } from '@/components/Form';
import { Link } from '@/components/Link';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { onlineApi, usersApi, usePolled, type UserQuery } from '@/lib/api';
import { navigate } from '@/lib/router';
import { useSession } from '@/lib/session';
import type { UserDetail, UserState, UserSummary } from '@/lib/types';
import { closureLines, stateClass, stateLabel, typedName } from '@/lib/users';
import { cn } from '@/lib/utils';

function when(iso: string | null | undefined): string {
  return iso ? new Date(iso).toLocaleString(locale(), { dateStyle: 'medium', timeStyle: 'short' }) : '–';
}

function StateBadge({ state }: { state: UserState }) {
  return <span className={cn('rounded border px-1.5 py-0.5 text-xs font-medium', stateClass(state))}>{stateLabel(state)}</span>;
}

function AdminBadge({ user }: { user: UserSummary }) {
  if (!user.admin) {
    return null;
  }
  return (
    <span
      className="rounded border border-info/50 px-1.5 py-0.5 text-xs font-medium text-info"
      title={user.configuredAdmin ? t('users.adminConfigTitle') : t('users.adminAccountTitle')}
    >
      {user.configuredAdmin ? t('users.adminConfig') : t('users.admin')}
    </span>
  );
}

function NotAdmin() {
  return (
    <Card className="mx-auto max-w-md">
      <CardContent className="py-3 text-sm">{t('users.notAdmin')}</CardContent>
    </Card>
  );
}

const STATES: ('' | UserState)[] = ['', 'active', 'unconfirmed', 'setting-up', 'blocked', 'closed'];

const SORTS: UserQuery['sort'][] = ['username', 'registered', 'lastActive'];

/** The admins' list of users (F42): search, filters, order and pages of 50. */
export function UsersPage() {
  const { account, loaded } = useSession();
  const [query, setQuery] = useState<UserQuery>({ query: new URLSearchParams(window.location.search).get('q') ?? '', state: '', adminsOnly: false, sort: 'username', descending: false, page: 0 });
  const { data, error } = usePolled(() => usersApi.list(query), null, [JSON.stringify(query)]);
  // who is connected or has the site open now (F43)
  const { data: online } = usePolled(() => onlineApi.get(), 30_000);
  const onlineUsers = new Set((online?.users ?? []).filter((user) => user.onSite || user.clients.some((client) => client.connectedAt != null)).map((user) => user.username));
  if (!loaded) {
    return null;
  }
  if (!account?.admin || account.yolo) {
    return <NotAdmin />;
  }
  const change = (next: Partial<UserQuery>) => setQuery({ ...query, page: 0, ...next });
  const pages = data ? Math.max(1, Math.ceil(data.total / data.pageSize)) : 1;
  return (
    <Card>
      <CardHeader>
        <div>
          <h1 className="text-lg font-semibold">{t('users.title')}</h1>
          <p className="text-muted-foreground text-sm">{data ? t('users.count', { count: data.total }) : ''}</p>
        </div>
      </CardHeader>
      <CardContent className="flex flex-col gap-3">
        <div className="flex flex-wrap items-end gap-3 text-sm">
          <label className="flex flex-col gap-1">
            <span className="text-muted-foreground text-xs">{t('users.search')}</span>
            <input className={cn(input, 'w-56')} value={query.query} onChange={(e) => change({ query: e.target.value })} data-users-search />
          </label>
          <label className="flex flex-col gap-1">
            <span className="text-muted-foreground text-xs">{t('users.state')}</span>
            <select className={input} value={query.state} onChange={(e) => change({ state: e.target.value as '' | UserState })}>
              {STATES.map((state) => (
                <option key={state} value={state}>
                  {state === '' ? t('users.allButClosed') : stateLabel(state)}
                </option>
              ))}
            </select>
          </label>
          <label className="flex flex-col gap-1">
            <span className="text-muted-foreground text-xs">{t('users.sortBy')}</span>
            <select className={input} value={query.sort} onChange={(e) => change({ sort: e.target.value as UserQuery['sort'] })}>
              {SORTS.map((sort) => (
                <option key={sort} value={sort}>
                  {t(`users.sort.${sort}`)}
                </option>
              ))}
            </select>
          </label>
          <label className="flex items-center gap-1.5 pb-1.5">
            <input type="checkbox" checked={query.descending} onChange={(e) => change({ descending: e.target.checked })} />
            {t('users.reversed')}
          </label>
          <label className="flex items-center gap-1.5 pb-1.5">
            <input type="checkbox" checked={query.adminsOnly} onChange={(e) => change({ adminsOnly: e.target.checked })} />
            {t('users.adminsOnly')}
          </label>
        </div>
        <Problem text={error} />
        <div className="overflow-x-auto">
          <table className="w-full text-sm" data-users>
            <thead className="text-muted-foreground text-left text-xs">
              <tr className="border-b border-border">
                <th className="px-2 py-1.5 font-medium">{t('users.col.username')}</th>
                <th className="px-2 py-1.5 font-medium">{t('users.col.email')}</th>
                <th className="px-2 py-1.5 font-medium">{t('users.col.state')}</th>
                <th className="px-2 py-1.5 font-medium">{t('users.col.online')}</th>
                <th className="px-2 py-1.5 font-medium">{t('users.col.registered')}</th>
                <th className="px-2 py-1.5 font-medium">{t('users.col.lastActive')}</th>
                <th className="px-2 py-1.5 text-right font-medium">{t('users.col.clients')}</th>
                <th className="px-2 py-1.5 text-right font-medium">{t('users.col.tournaments')}</th>
              </tr>
            </thead>
            <tbody>
              {data?.users.map((user) => (
                <tr key={user.id} className="hover:bg-muted cursor-pointer border-b border-border last:border-0" onClick={() => navigate(`/admin/users/${user.id}`)}>
                  <td className="px-2 py-1.5">
                    <span className="flex flex-wrap items-center gap-1.5">
                      <Link href={`/admin/users/${user.id}`} className="font-medium">
                        {user.username}
                      </Link>
                      <AdminBadge user={user} />
                    </span>
                  </td>
                  <td className="text-muted-foreground px-2 py-1.5">{user.email ?? '–'}</td>
                  <td className="px-2 py-1.5">
                    <StateBadge state={user.state} />
                  </td>
                  <td className="px-2 py-1.5">
                    {onlineUsers.has(user.username) && (
                      <Link href="/online" className="rounded border border-success/60 px-1.5 py-0.5 text-xs text-success" onClick={(event) => event.stopPropagation()}>
                        {t('users.online')}
                      </Link>
                    )}
                  </td>
                  <td className="px-2 py-1.5 whitespace-nowrap">{when(user.registered)}</td>
                  <td className="px-2 py-1.5 whitespace-nowrap">{when(user.lastActive)}</td>
                  <td className="px-2 py-1.5 text-right tabular-nums">
                    {user.connected > 0 ? `${user.connected}/${user.clients}` : user.clients}
                  </td>
                  <td className="px-2 py-1.5 text-right tabular-nums">{user.owned}</td>
                </tr>
              ))}
              {data && data.users.length === 0 && (
                <tr>
                  <td colSpan={8} className="text-muted-foreground px-2 py-3 text-center">
                    {t('users.noMatch')}
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
        {pages > 1 && (
          <div className="flex items-center gap-2 text-sm">
            <Button variant="outline" disabled={query.page === 0} onClick={() => setQuery({ ...query, page: query.page - 1 })}>
              {t('books.previous')}
            </Button>
            <span>
              {t('pager.page', { page: query.page + 1, pages })}
            </span>
            <Button variant="outline" disabled={query.page + 1 >= pages} onClick={() => setQuery({ ...query, page: query.page + 1 })}>
              {t('books.next')}
            </Button>
          </div>
        )}
      </CardContent>
    </Card>
  );
}

/** One user for the admins (F42): who, what they have, and the actions. */
export function UserPage({ id }: { id: string }) {
  const { account, loaded } = useSession();
  const [version, setVersion] = useState(0);
  const [shown, setShown] = useState<UserDetail | null>(null);
  const { data, error } = usePolled(() => usersApi.get(id), null, [id, version]);
  const detail = shown ?? data;
  if (!loaded) {
    return null;
  }
  if (!account?.admin || account.yolo) {
    return <NotAdmin />;
  }
  if (!detail) {
    return <Problem text={error} />;
  }
  const reload = (next?: UserDetail) => {
    setShown(next ?? null);
    if (!next) {
      setVersion(version + 1);
    }
  };
  const user = detail.user;
  const closed = user.state === 'closed';
  return (
    <div className="flex flex-col gap-4">
      <Link href="/admin/users" className="text-muted-foreground hover:text-foreground text-sm">
        {t('user.back')}
      </Link>
      <Card>
        <CardHeader>
          <div className="flex flex-col gap-1">
            <h1 className="flex flex-wrap items-center gap-2 text-lg font-semibold">
              {user.username} <StateBadge state={user.state} /> <AdminBadge user={user} />
            </h1>
            <p className="text-muted-foreground text-sm">
              {t('user.line', { email: user.email ?? t('user.noEmail'), registered: when(user.registered), active: when(user.lastActive) })}
            </p>
            {user.state === 'blocked' && (
              <p className="text-sm text-danger" data-blocked>
                {(() => {
                  const text = detail.blockedBy
                    ? t('user.blockedBy', { by: detail.blockedBy, when: when(detail.blockedAt) })
                    : t('user.blocked', { when: when(detail.blockedAt) });
                  return detail.blockNote ? t('user.because', { text, note: detail.blockNote }) : text;
                })()}
              </p>
            )}
            {closed && (
              <p className="text-muted-foreground text-sm" data-closed>
                {detail.closedBy ? t('user.deletedBy', { by: detail.closedBy, when: when(user.closedAt) }) : t('user.closedSelf', { when: when(user.closedAt) })}
              </p>
            )}
          </div>
        </CardHeader>
      </Card>
      {!closed && <EditUser detail={detail} reload={reload} self={account.username === user.username} />}
      {!closed && <UserActions detail={detail} reload={reload} self={account.username === user.username} />}
      <Card>
        <CardHeader>
          <h2 className="font-semibold">{t('user.clients')}</h2>
        </CardHeader>
        <CardContent className="text-sm">
          {detail.clients.length === 0 ? (
            <p className="text-muted-foreground">{t('user.none')}</p>
          ) : (
            <ul className="flex flex-col gap-1">
              {detail.clients.map((client) => (
                <li key={client.name}>
                  <span className="font-medium">{client.name}</span>
                  {client.connected ? <span className="text-success"> · {t('user.connected')}</span> : ` · ${t('user.lastSeen', { when: when(client.lastSeen) })}`}
                  {client.machine && <span className="text-muted-foreground"> · {client.machine}</span>}
                </li>
              ))}
            </ul>
          )}
        </CardContent>
      </Card>
      <Card>
        <CardHeader>
          <h2 className="font-semibold">{t('user.tournaments')}</h2>
        </CardHeader>
        <CardContent className="text-sm">
          {detail.tournaments.length === 0 && detail.series.length === 0 ? (
            <p className="text-muted-foreground">{t('user.none')}</p>
          ) : (
            <ul className="flex flex-col gap-1">
              {detail.tournaments.map((tournament) => (
                <li key={tournament.id}>
                  <Link href={`/tournaments/${tournament.id}`} className="font-medium">
                    {tournament.name}
                  </Link>
                  <span className="text-muted-foreground">
                    {' '}
                    · {t(`user.status.${tournament.status}`)}
                    {tournament.owned ? ` · ${t('user.owner')}` : ''}
                    {tournament.activeEntries > 0 ? ` · ${t('user.activeEntries', { count: tournament.activeEntries })}` : ''}
                  </span>
                </li>
              ))}
              {detail.series.map((series) => (
                <li key={series.id}>
                  <Link href={`/series/${series.id}`} className="font-medium">
                    {series.name}
                  </Link>
                  <span className="text-muted-foreground"> · {t('user.series', { state: stateWord(series.state) })}</span>
                </li>
              ))}
            </ul>
          )}
        </CardContent>
      </Card>
    </div>
  );
}

/** Username, e-mail address, the admin flag and confirming by hand. */
function EditUser({ detail, reload, self }: { detail: UserDetail; reload: (next?: UserDetail) => void; self: boolean }) {
  const user = detail.user;
  const [username, setUsername] = useState(user.username);
  const [email, setEmail] = useState(user.email ?? '');
  const [saved, setSaved] = useState(false);
  const submit = useSubmit();
  const save = (edit: Parameters<typeof usersApi.edit>[1]) => {
    setSaved(false);
    void submit
      .run(async () => reload(await usersApi.edit(user.id, edit)))
      .then((ok) => setSaved(ok));
  };
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">{t('user.edit')}</h2>
      </CardHeader>
      <CardContent className="flex flex-col gap-3 text-sm">
        <form
          className="flex max-w-sm flex-col gap-3"
          onSubmit={(event) => {
            event.preventDefault();
            save({ username: username.trim(), email: email.trim() });
          }}
        >
          <Field label={t('user.username')} problem={submit.problems.username} hint={t('user.usernameHint')}>
            <input className={input} value={username} onChange={(e) => setUsername(e.target.value)} />
          </Field>
          <Field label={t('user.email')} problem={submit.problems.email} hint={t('user.emailHint')}>
            <input className={input} type="email" value={email} onChange={(e) => setEmail(e.target.value)} />
          </Field>
          <Button type="submit" className="self-start" disabled={submit.busy}>
            {t('user.save')}
          </Button>
        </form>
        <div className="flex flex-wrap gap-2">
          {user.configuredAdmin ? (
            <span className="text-muted-foreground">{t('user.configAdmin')}</span>
          ) : user.adminFlag && self ? (
            <span className="text-muted-foreground">{t('user.selfAdmin')}</span>
          ) : user.adminFlag ? (
            <Button variant="outline" disabled={submit.busy} onClick={() => save({ admin: false })}>
              {t('user.takeAdmin')}
            </Button>
          ) : (
            <Button variant="outline" disabled={submit.busy} onClick={() => save({ admin: true })}>
              {t('user.makeAdmin')}
            </Button>
          )}
          {user.state === 'unconfirmed' && (
            <Button variant="outline" disabled={submit.busy} onClick={() => save({ confirmed: true })}>
              {t('user.confirm')}
            </Button>
          )}
        </div>
        <Problem text={submit.problems.admin ?? submit.failure} />
        {saved && <Notice>{t('user.saved')}</Notice>}
      </CardContent>
    </Card>
  );
}

/** Reset link, sign out everywhere, block or unblock, delete. */
function UserActions({ detail, reload, self }: { detail: UserDetail; reload: (next?: UserDetail) => void; self: boolean }) {
  const user = detail.user;
  const [note, setNote] = useState('');
  const [deleting, setDeleting] = useState(false);
  const [typed, setTyped] = useState('');
  const [done, setDone] = useState<string | null>(null);
  const submit = useSubmit();
  const act = (action: () => Promise<unknown>, message: string | null) => {
    setDone(null);
    void submit.run(action).then((ok) => ok && setDone(message));
  };
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">{t('user.actions')}</h2>
      </CardHeader>
      <CardContent className="flex flex-col gap-3 text-sm">
        <div className="flex flex-wrap gap-2">
          <Button variant="outline" disabled={submit.busy || !user.email} onClick={() => act(() => usersApi.sendReset(user.id), t('user.resetSent'))}>
            {t('user.sendReset')}
          </Button>
          <Button variant="outline" disabled={submit.busy} onClick={() => act(() => usersApi.signOut(user.id), t('user.signedOut'))}>
            {t('user.signOut')}
          </Button>
        </div>
        {self ? (
          <p className="text-muted-foreground">{t('user.useAccountPage')}</p>
        ) : (
          <>
            {user.state === 'blocked' ? (
              <Button variant="outline" className="self-start" disabled={submit.busy} onClick={() => act(async () => reload(await usersApi.unblock(user.id)), t('user.unblocked'))}>
                {t('user.unblock')}
              </Button>
            ) : (
              <div className="flex max-w-lg flex-col gap-2">
                <Field label={t('user.note')} hint={t('user.noteHint')}>
                  <input className={input} value={note} maxLength={500} onChange={(e) => setNote(e.target.value)} />
                </Field>
                <Button
                  variant="outline"
                  className="self-start text-danger"
                  disabled={submit.busy}
                  onClick={() => {
                    if (window.confirm(t('user.blockQuestion', { username: user.username }))) {
                      act(async () => reload(await usersApi.block(user.id, note)), t('user.blockedDone'));
                    }
                  }}
                  data-block
                >
                  {t('user.block')}
                </Button>
              </div>
            )}
            {!deleting ? (
              <Button variant="outline" className="self-start text-danger" onClick={() => setDeleting(true)} data-delete-user>
                {t('user.deleteButton')}
              </Button>
            ) : (
              <div className="flex max-w-lg flex-col gap-2 rounded-md border border-danger/50 p-3">
                <p>{t('user.whenDeleted', { username: user.username })}</p>
                <ul className="list-disc pl-5">
                  {closureLines(detail.closure, true).map((line) => (
                    <li key={line}>{line[0].toLocaleUpperCase(locale()) + line.slice(1)}.</li>
                  ))}
                </ul>
                <p className="font-medium text-danger">{t('user.final')}</p>
                <Field label={t('user.typeName', { username: user.username })}>
                  <input className={input} value={typed} onChange={(e) => setTyped(e.target.value)} autoComplete="off" />
                </Field>
                <div className="flex gap-2">
                  <Button
                    variant="outline"
                    className="text-danger"
                    disabled={submit.busy || !typedName(typed, user.username)}
                    onClick={() =>
                      act(async () => {
                        await usersApi.remove(user.id);
                        navigate('/admin/users');
                      }, null)
                    }
                  >
                    {t('user.delete', { username: user.username })}
                  </Button>
                  <Button variant="ghost" onClick={() => setDeleting(false)}>
                    {t('user.keep')}
                  </Button>
                </div>
              </div>
            )}
          </>
        )}
        <Problem text={submit.failure} />
        {done && <Notice>{done}</Notice>}
      </CardContent>
    </Card>
  );
}
