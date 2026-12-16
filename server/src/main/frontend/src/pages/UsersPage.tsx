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
  return iso ? new Date(iso).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' }) : '–';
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
      title={user.configuredAdmin ? 'An admin by bestnode.account.admins in the configuration' : 'An admin by the account'}
    >
      {user.configuredAdmin ? 'Admin (configuration)' : 'Admin'}
    </span>
  );
}

function NotAdmin() {
  return (
    <Card className="mx-auto max-w-md">
      <CardContent className="py-3 text-sm">Only admins manage users.</CardContent>
    </Card>
  );
}

const STATES: { value: '' | UserState; label: string }[] = [
  { value: '', label: 'All but closed' },
  { value: 'active', label: 'Active' },
  { value: 'unconfirmed', label: 'Unconfirmed' },
  { value: 'setting-up', label: 'Setting up' },
  { value: 'blocked', label: 'Blocked' },
  { value: 'closed', label: 'Closed' },
];

const SORTS: { value: UserQuery['sort']; label: string }[] = [
  { value: 'username', label: 'Username' },
  { value: 'registered', label: 'Registered' },
  { value: 'lastActive', label: 'Last active' },
];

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
          <h1 className="text-lg font-semibold">Users</h1>
          <p className="text-muted-foreground text-sm">{data ? `${data.total} ${data.total === 1 ? 'user' : 'users'}` : ''}</p>
        </div>
      </CardHeader>
      <CardContent className="flex flex-col gap-3">
        <div className="flex flex-wrap items-end gap-3 text-sm">
          <label className="flex flex-col gap-1">
            <span className="text-muted-foreground text-xs">Username or e-mail starts with</span>
            <input className={cn(input, 'w-56')} value={query.query} onChange={(e) => change({ query: e.target.value })} data-users-search />
          </label>
          <label className="flex flex-col gap-1">
            <span className="text-muted-foreground text-xs">State</span>
            <select className={input} value={query.state} onChange={(e) => change({ state: e.target.value as '' | UserState })}>
              {STATES.map((state) => (
                <option key={state.value} value={state.value}>
                  {state.label}
                </option>
              ))}
            </select>
          </label>
          <label className="flex flex-col gap-1">
            <span className="text-muted-foreground text-xs">Sort by</span>
            <select className={input} value={query.sort} onChange={(e) => change({ sort: e.target.value as UserQuery['sort'] })}>
              {SORTS.map((sort) => (
                <option key={sort.value} value={sort.value}>
                  {sort.label}
                </option>
              ))}
            </select>
          </label>
          <label className="flex items-center gap-1.5 pb-1.5">
            <input type="checkbox" checked={query.descending} onChange={(e) => change({ descending: e.target.checked })} />
            Reversed
          </label>
          <label className="flex items-center gap-1.5 pb-1.5">
            <input type="checkbox" checked={query.adminsOnly} onChange={(e) => change({ adminsOnly: e.target.checked })} />
            Admins only
          </label>
        </div>
        <Problem text={error} />
        <div className="overflow-x-auto">
          <table className="w-full text-sm" data-users>
            <thead className="text-muted-foreground text-left text-xs">
              <tr className="border-b border-border">
                <th className="px-2 py-1.5 font-medium">Username</th>
                <th className="px-2 py-1.5 font-medium">E-mail</th>
                <th className="px-2 py-1.5 font-medium">State</th>
                <th className="px-2 py-1.5 font-medium">Online</th>
                <th className="px-2 py-1.5 font-medium">Registered</th>
                <th className="px-2 py-1.5 font-medium">Last active</th>
                <th className="px-2 py-1.5 text-right font-medium">Clients</th>
                <th className="px-2 py-1.5 text-right font-medium">Tournaments</th>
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
                        online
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
                    No user matches.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
        {pages > 1 && (
          <div className="flex items-center gap-2 text-sm">
            <Button variant="outline" disabled={query.page === 0} onClick={() => setQuery({ ...query, page: query.page - 1 })}>
              Previous
            </Button>
            <span>
              Page {query.page + 1} of {pages}
            </span>
            <Button variant="outline" disabled={query.page + 1 >= pages} onClick={() => setQuery({ ...query, page: query.page + 1 })}>
              Next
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
        ← Users
      </Link>
      <Card>
        <CardHeader>
          <div className="flex flex-col gap-1">
            <h1 className="flex flex-wrap items-center gap-2 text-lg font-semibold">
              {user.username} <StateBadge state={user.state} /> <AdminBadge user={user} />
            </h1>
            <p className="text-muted-foreground text-sm">
              {user.email ?? 'no e-mail address'} · registered {when(user.registered)} · last active {when(user.lastActive)}
            </p>
            {user.state === 'blocked' && (
              <p className="text-sm text-danger" data-blocked>
                Blocked {detail.blockedBy ? `by ${detail.blockedBy} ` : ''}on {when(detail.blockedAt)}
                {detail.blockNote ? `: ${detail.blockNote}` : ''}
              </p>
            )}
            {closed && (
              <p className="text-muted-foreground text-sm" data-closed>
                {detail.closedBy ? `Deleted by ${detail.closedBy}` : 'Closed by the user'} on {when(user.closedAt)}. A closed account
                cannot be changed.
              </p>
            )}
          </div>
        </CardHeader>
      </Card>
      {!closed && <EditUser detail={detail} reload={reload} self={account.username === user.username} />}
      {!closed && <UserActions detail={detail} reload={reload} self={account.username === user.username} />}
      <Card>
        <CardHeader>
          <h2 className="font-semibold">Clients</h2>
        </CardHeader>
        <CardContent className="text-sm">
          {detail.clients.length === 0 ? (
            <p className="text-muted-foreground">None.</p>
          ) : (
            <ul className="flex flex-col gap-1">
              {detail.clients.map((client) => (
                <li key={client.name}>
                  <span className="font-medium">{client.name}</span>
                  {client.connected ? <span className="text-success"> · connected</span> : ` · last seen ${when(client.lastSeen)}`}
                  {client.machine && <span className="text-muted-foreground"> · {client.machine}</span>}
                </li>
              ))}
            </ul>
          )}
        </CardContent>
      </Card>
      <Card>
        <CardHeader>
          <h2 className="font-semibold">Tournaments and series</h2>
        </CardHeader>
        <CardContent className="text-sm">
          {detail.tournaments.length === 0 && detail.series.length === 0 ? (
            <p className="text-muted-foreground">None.</p>
          ) : (
            <ul className="flex flex-col gap-1">
              {detail.tournaments.map((tournament) => (
                <li key={tournament.id}>
                  <Link href={`/tournaments/${tournament.id}`} className="font-medium">
                    {tournament.name}
                  </Link>
                  <span className="text-muted-foreground">
                    {' '}
                    · {tournament.status}
                    {tournament.owned ? ' · owner' : ''}
                    {tournament.activeEntries > 0 ? ` · ${tournament.activeEntries} active ${tournament.activeEntries === 1 ? 'entry' : 'entries'}` : ''}
                  </span>
                </li>
              ))}
              {detail.series.map((series) => (
                <li key={series.id}>
                  <Link href={`/series/${series.id}`} className="font-medium">
                    {series.name}
                  </Link>
                  <span className="text-muted-foreground"> · series, {series.state}</span>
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
        <h2 className="font-semibold">Edit</h2>
      </CardHeader>
      <CardContent className="flex flex-col gap-3 text-sm">
        <form
          className="flex max-w-sm flex-col gap-3"
          onSubmit={(event) => {
            event.preventDefault();
            save({ username: username.trim(), email: email.trim() });
          }}
        >
          <Field label="Username" problem={submit.problems.username} hint="Past games keep the old name, which stays taken.">
            <input className={input} value={username} onChange={(e) => setUsername(e.target.value)} />
          </Field>
          <Field label="E-mail address" problem={submit.problems.email} hint="Valid at once; the old address gets a notice.">
            <input className={input} type="email" value={email} onChange={(e) => setEmail(e.target.value)} />
          </Field>
          <Button type="submit" className="self-start" disabled={submit.busy}>
            Save
          </Button>
        </form>
        <div className="flex flex-wrap gap-2">
          {user.configuredAdmin ? (
            <span className="text-muted-foreground">An admin by the configuration (bestnode.account.admins).</span>
          ) : user.adminFlag && self ? (
            <span className="text-muted-foreground">You are an admin; another admin can take the role.</span>
          ) : user.adminFlag ? (
            <Button variant="outline" disabled={submit.busy} onClick={() => save({ admin: false })}>
              Take the admin role
            </Button>
          ) : (
            <Button variant="outline" disabled={submit.busy} onClick={() => save({ admin: true })}>
              Make admin
            </Button>
          )}
          {user.state === 'unconfirmed' && (
            <Button variant="outline" disabled={submit.busy} onClick={() => save({ confirmed: true })}>
              Confirm the address
            </Button>
          )}
        </div>
        <Problem text={submit.problems.admin ?? submit.failure} />
        {saved && <Notice>Saved.</Notice>}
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
        <h2 className="font-semibold">Actions</h2>
      </CardHeader>
      <CardContent className="flex flex-col gap-3 text-sm">
        <div className="flex flex-wrap gap-2">
          <Button variant="outline" disabled={submit.busy || !user.email} onClick={() => act(() => usersApi.sendReset(user.id), 'The reset link is sent.')}>
            Send a password reset link
          </Button>
          <Button variant="outline" disabled={submit.busy} onClick={() => act(() => usersApi.signOut(user.id), 'Signed out everywhere.')}>
            Sign out everywhere
          </Button>
        </div>
        {self ? (
          <p className="text-muted-foreground">To close your own account, use the account page.</p>
        ) : (
          <>
            {user.state === 'blocked' ? (
              <Button variant="outline" className="self-start" disabled={submit.busy} onClick={() => act(async () => reload(await usersApi.unblock(user.id)), 'Unblocked.')}>
                Unblock
              </Button>
            ) : (
              <div className="flex max-w-lg flex-col gap-2">
                <Field label="Note to the user (optional)" hint="Mailed to the user and shown to admins.">
                  <input className={input} value={note} maxLength={500} onChange={(e) => setNote(e.target.value)} />
                </Field>
                <Button
                  variant="outline"
                  className="self-start text-danger"
                  disabled={submit.busy}
                  onClick={() => {
                    if (window.confirm(`Block ${user.username}? Their sessions end, their clients are disconnected and their entries are withdrawn.`)) {
                      act(async () => reload(await usersApi.block(user.id, note)), 'Blocked.');
                    }
                  }}
                  data-block
                >
                  Block
                </Button>
              </div>
            )}
            {!deleting ? (
              <Button variant="outline" className="self-start text-danger" onClick={() => setDeleting(true)} data-delete-user>
                Delete…
              </Button>
            ) : (
              <div className="flex max-w-lg flex-col gap-2 rounded-md border border-danger/50 p-3">
                <p>When you delete {user.username}:</p>
                <ul className="list-disc pl-5">
                  {closureLines(detail.closure).map((line) => (
                    <li key={line}>{(line[0].toUpperCase() + line.slice(1)).replaceAll('of yours', 'of theirs')}.</li>
                  ))}
                </ul>
                <p className="font-medium text-danger">This cannot be undone.</p>
                <Field label={`Type the username, ${user.username}`}>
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
                    Delete {user.username}
                  </Button>
                  <Button variant="ghost" onClick={() => setDeleting(false)}>
                    Keep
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
