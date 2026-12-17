import { Rich } from '@/components/Rich';
import { detect, LANGUAGES, locale, t } from '@/lib/i18n';
import { useState } from 'react';
import { Field, input, NewPassword, Notice, Problem, Redirect, useSubmit } from '@/components/Form';
import { Button } from '@/components/ui/button';
import { Link } from '@/components/Link';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { accountApi, usePolled } from '@/lib/api';
import { passwordOk } from '@/lib/passwords';
import { navigate } from '@/lib/router';
import { useSession } from '@/lib/session';
import type { AccountClient, Closure, NewToken } from '@/lib/types';
import { closureLines, typedName } from '@/lib/users';
import { PrivacyLink } from '@/pages/SitePages';

/** The WebSocket URL of this site, which a client's settings need next to the token. */
export function linkUrl(location: Pick<Location, 'protocol' | 'host'> = window.location): string {
  return `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws/client`;
}

function when(iso: string | null | undefined): string {
  return iso ? new Date(iso).toLocaleString(locale(), { dateStyle: 'medium', timeStyle: 'short' }) : t('account.never');
}

/** A token shown once, with a copy button and where it goes. */
function TokenShown({ token, onClose }: { token: NewToken; onClose: () => void }) {
  const [copied, setCopied] = useState(false);
  return (
    <div className="flex flex-col gap-2 rounded-md border border-warning/50 bg-warning/10 p-3 text-sm">
      <span className="font-medium">{t('account.tokenOf', { name: token.name })}</span>
      <div className="flex gap-2">
        <code className="bg-background min-w-0 flex-1 truncate rounded border border-border px-2 py-1 font-mono text-xs" data-testid="token">
          {token.token}
        </code>
        <Button
          variant="outline"
          onClick={() =>
            navigator.clipboard.writeText(token.token).then(
              () => setCopied(true),
              () => setCopied(false),
            )
          }
        >
          {copied ? t('account.copied') : t('account.copy')}
        </Button>
      </div>
      <span className="text-muted-foreground text-xs">
        <Rich k="account.tokenWhere" params={{ url: linkUrl() }} tags={{ code: (text) => <code className="font-mono">{text}</code> }} />
      </span>
      <Button variant="ghost" className="self-start" onClick={onClose}>
        {t('account.done')}
      </Button>
    </div>
  );
}

/** The longest machine text the server takes. */
export const MAX_MACHINE = 100;

/** What a client's machine is, shown in the rankings next to its setups (F18): shown, or edited in place. */
function Machine({ client, reload }: { client: AccountClient; reload: () => void }) {
  const [editing, setEditing] = useState<string | null>(null);
  const submit = useSubmit();
  if (editing == null) {
    return (
      <span className="flex items-center gap-2 text-xs">
        <span className="text-muted-foreground">{t('account.machine')}</span>
        <span className={client.machine ? '' : 'text-muted-foreground italic'}>{client.machine || t('account.notDescribed')}</span>
        <Button variant="ghost" className="h-6 px-2 text-xs" onClick={() => setEditing(client.machine ?? '')}>
          {t('account.edit')}
        </Button>
      </span>
    );
  }
  return (
    <form
      className="flex flex-col gap-1"
      onSubmit={(event) => {
        event.preventDefault();
        void submit.run(() => accountApi.setMachine(client.name, editing)).then((ok) => {
          if (ok) {
            setEditing(null);
            reload();
          }
        });
      }}
    >
      <div className="flex flex-wrap gap-2">
        <input
          className={`${input} min-w-0 flex-1 sm:max-w-md`}
          value={editing}
          maxLength={MAX_MACHINE}
          placeholder={t('account.machineExample')}
          aria-label={t('account.machineOf', { client: client.fullName })}
          onChange={(e) => setEditing(e.target.value)}
          autoFocus
        />
        <Button type="submit" variant="outline" disabled={submit.busy}>
          {t('common.save')}
        </Button>
        <Button type="button" variant="ghost" onClick={() => setEditing(null)}>
          {t('common.cancel')}
        </Button>
      </div>
      <span className="text-muted-foreground text-xs">{t('account.machineHint', { count: MAX_MACHINE })}</span>
      <Problem text={submit.problems.machine ?? submit.failure} />
    </form>
  );
}

function ClientRow({ client, reload, show }: { client: AccountClient; reload: () => void; show: (token: NewToken) => void }) {
  const [renaming, setRenaming] = useState<string | null>(null);
  const submit = useSubmit();
  // each engine by the name it is shown under, with its UCI name where its owner gave it another (F23)
  const engines = (client.engines ?? []).map((engine) => {
    const shown = engine.displayName ?? engine.idName ?? engine.name;
    return engine.idName && engine.idName !== shown ? t('account.uciName', { name: shown, uci: engine.idName }) : shown;
  });
  return (
    <div className="flex flex-col gap-1 px-3 py-2 text-sm">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        {renaming == null ? (
          <span className="font-medium">{client.fullName}</span>
        ) : (
          <form
            className="flex gap-2"
            onSubmit={(event) => {
              event.preventDefault();
              void submit.run(() => accountApi.renameClient(client.name, renaming.trim())).then((ok) => {
                if (ok) {
                  setRenaming(null);
                  reload();
                }
              });
            }}
          >
            <input className={`${input} w-48`} value={renaming} onChange={(e) => setRenaming(e.target.value)} autoFocus />
            <Button type="submit" variant="outline" disabled={submit.busy}>
              {t('common.save')}
            </Button>
            <Button type="button" variant="ghost" onClick={() => setRenaming(null)}>
              {t('common.cancel')}
            </Button>
          </form>
        )}
        <span className="text-muted-foreground text-xs">{t('account.tokenHint', { hint: client.tokenHint })}</span>
        <span className="flex-1" />
        {renaming == null && (
          <>
            <Button variant="ghost" onClick={() => setRenaming(client.name)}>
              {t('account.rename')}
            </Button>
            <Button
              variant="ghost"
              onClick={() => {
                if (window.confirm(t('account.newTokenQuestion', { client: client.fullName }))) {
                  void submit.run(() => accountApi.newToken(client.name).then(show));
                }
              }}
            >
              {t('account.newToken')}
            </Button>
            <Button
              variant="ghost"
              onClick={() => {
                if (window.confirm(t('account.deleteQuestion', { client: client.fullName }))) {
                  void submit.run(() => accountApi.deleteClient(client.name)).then((ok) => ok && reload());
                }
              }}
            >
              {t('account.delete')}
            </Button>
          </>
        )}
      </div>
      <span className="text-muted-foreground text-xs">
        {t('account.created', { created: when(client.createdAt), seen: when(client.lastSeenAt) })}
        {engines.length > 0 && ` · ${engines.join(', ')}`}
      </span>
      <Machine client={client} reload={reload} />
      <Problem text={submit.problems.name ?? submit.failure} />
    </div>
  );
}

function Clients() {
  const [version, setVersion] = useState(0);
  const { data: clients, error } = usePolled(accountApi.clients, 15_000, [version]);
  const [name, setName] = useState('');
  const [token, setToken] = useState<NewToken | null>(null);
  const submit = useSubmit();
  const reload = () => setVersion((v) => v + 1);
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">{t('account.clients')}</h2>
        <span className="text-muted-foreground text-sm">{clients?.length ?? ''}</span>
      </CardHeader>
      <CardContent className="text-muted-foreground text-xs">
        {t('account.clientsText')}
      </CardContent>
      {token && (
        <CardContent>
          <TokenShown
            token={token}
            onClose={() => {
              setToken(null);
              reload();
            }}
          />
        </CardContent>
      )}
      <Problem text={error} />
      <div className="divide-y divide-border border-y border-border">
        {(clients ?? []).map((client) => (
          <ClientRow
            key={client.name}
            client={client}
            reload={reload}
            show={(shown) => {
              setToken(shown);
              reload();
            }}
          />
        ))}
        {clients && clients.length === 0 && (
          <p className="text-muted-foreground px-3 py-2 text-sm">
            <Rich
              k="account.noClient"
              tags={{
                link: (text) => (
                  <Link href="/play" className="text-foreground underline">
                    {text}
                  </Link>
                ),
              }}
            />
          </p>
        )}
      </div>
      <CardContent>
        <form
          className="flex flex-wrap items-end gap-2"
          onSubmit={(event) => {
            event.preventDefault();
            void submit.run(() => accountApi.createClient(name.trim()).then((created) => {
              setToken(created);
              setName('');
              reload();
            }));
          }}
        >
          <div className="w-60">
            <Field label={t('account.newClient')} problem={submit.problems.name ?? submit.failure ?? undefined} hint={t('account.newClientHint')}>
              <input className={input} value={name} onChange={(e) => setName(e.target.value)} />
            </Field>
          </div>
          <Button type="submit" variant="outline" disabled={submit.busy || !name.trim()} className="mb-5">
            {t('account.create')}
          </Button>
        </form>
      </CardContent>
    </Card>
  );
}

/** The language of the site for this account (F48): Automatic (the browser's) or one per language file. */
function LanguageChoice({ setting }: { setting: string | null }) {
  const { refresh } = useSession();
  const submit = useSubmit();
  const languages = Object.entries(LANGUAGES).sort(([, a], [, b]) => a.name.localeCompare(b.name));
  return (
    <Card data-language>
      <CardHeader>
        <h2 className="font-semibold">{t('account.language')}</h2>
      </CardHeader>
      <CardContent className="flex flex-col gap-1">
        <select
          className={`${input} max-w-xs`}
          aria-label={t('account.language')}
          value={setting ?? ''}
          disabled={submit.busy}
          onChange={(event) =>
            void submit.run(async () => {
              await accountApi.setLanguage(event.target.value || null);
              await refresh();
            })
          }
        >
          <option value="">{t('account.automatic', { language: LANGUAGES[detect(navigator.languages)].name })}</option>
          {languages.map(([code, { name }]) => (
            <option key={code} value={code}>
              {name}
            </option>
          ))}
        </select>
        <span className="text-muted-foreground text-xs">{t('account.languageHint')}</span>
        <Problem text={submit.failure} />
      </CardContent>
    </Card>
  );
}

function ChangePassword() {
  const [current, setCurrent] = useState('');
  const [password, setPassword] = useState('');
  const [done, setDone] = useState(false);
  const submit = useSubmit();
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">{t('account.changePassword')}</h2>
      </CardHeader>
      <CardContent>
        <form
          className="flex max-w-sm flex-col gap-3"
          onSubmit={(event) => {
            event.preventDefault();
            setDone(false);
            void submit.run(() => accountApi.changePassword(current, password)).then((ok) => {
              if (ok) {
                setDone(true);
                setCurrent('');
                setPassword('');
              }
            });
          }}
        >
          <Field label={t('account.currentPassword')} problem={submit.problems.current}>
            <input className={input} type="password" autoComplete="current-password" value={current} onChange={(e) => setCurrent(e.target.value)} />
          </Field>
          <NewPassword value={password} onChange={setPassword} problem={submit.problems.password} label={t('auth.newPassword')} />
          <Problem text={submit.failure} />
          {done && <Notice>{t('account.changed')}</Notice>}
          <Button type="submit" className="self-start" disabled={submit.busy || !current || !passwordOk(password)}>
            {t('account.change')}
          </Button>
        </form>
      </CardContent>
    </Card>
  );
}

/**
 * Closing the account (F42): what will happen, the username typed again and the password. Final: the page says so,
 * and the button stays off until both are given.
 */
function CloseAccount({ username }: { username: string }) {
  const { refresh } = useSession();
  const [open, setOpen] = useState(false);
  const [closure, setClosure] = useState<Closure | null>(null);
  const [typed, setTyped] = useState('');
  const [password, setPassword] = useState('');
  const submit = useSubmit();
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">{t('account.closeTitle')}</h2>
      </CardHeader>
      <CardContent className="flex flex-col gap-3 text-sm">
        {!open ? (
          <>
            <p className="text-muted-foreground">
              {t('account.closeText')}
            </p>
            <Button
              variant="outline"
              className="self-start text-danger"
              onClick={() =>
                void submit.run(async () => {
                  setClosure(await accountApi.closure());
                  setOpen(true);
                })
              }
              data-close-account
            >
              {t('account.closeButton')}
            </Button>
          </>
        ) : (
          <form
            className="flex max-w-lg flex-col gap-3"
            onSubmit={(event) => {
              event.preventDefault();
              void submit.run(() => accountApi.close(password)).then(async (ok) => {
                if (ok) {
                  await refresh();
                  navigate('/?closed');
                }
              });
            }}
          >
            <p>{t('account.whenClosed')}</p>
            <ul className="list-disc pl-5">
              {closure && closureLines(closure).map((line) => <li key={line}>{line[0].toLocaleUpperCase(locale()) + line.slice(1)}.</li>)}
            </ul>
            <p className="font-medium text-danger">{t('account.final')}</p>
            <PrivacyLink text="privacy.closing" />
            <Field label={t('account.typeName', { username })}>
              <input className={input} value={typed} onChange={(e) => setTyped(e.target.value)} autoComplete="off" />
            </Field>
            <Field label={t('auth.password')} problem={submit.problems.password}>
              <input className={input} type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} />
            </Field>
            <Problem text={submit.failure} />
            <div className="flex gap-2">
              <Button type="submit" variant="outline" className="text-danger" disabled={submit.busy || !password || !typedName(typed, username)}>
                {t('account.closeMine')}
              </Button>
              <Button type="button" variant="ghost" onClick={() => setOpen(false)}>
                {t('account.keep')}
              </Button>
            </div>
          </form>
        )}
        {!open && <Problem text={submit.failure} />}
      </CardContent>
    </Card>
  );
}

/** The signed-in user's account: who they are, the password, sessions and clients. */
export function AccountPage() {
  const { account, loaded, refresh } = useSession();
  const submit = useSubmit();
  if (!loaded) {
    return null;
  }
  if (!account) {
    return <Redirect to={`/sign-in?next=${encodeURIComponent('/account')}`} />;
  }
  if (account.yolo) {
    return (
      <Card className="mx-auto max-w-2xl">
        <CardContent className="text-sm">
          {t('account.yolo')}
        </CardContent>
      </Card>
    );
  }
  return (
    <div className="flex flex-col gap-4">
      <Card>
        <CardHeader>
          <div>
            <h1 className="text-lg font-semibold">{account.username}</h1>
            <p className="text-muted-foreground text-sm">
              {account.email}
              {account.admin && ` · ${t('account.admin')}`}
            </p>
          </div>
          <Button
            variant="outline"
            onClick={() => {
              if (window.confirm(t('account.signOutQuestion'))) {
                void submit.run(() => accountApi.signOutEverywhere()).then(async (ok) => {
                  if (ok) {
                    await refresh();
                    navigate('/sign-in');
                  }
                });
              }
            }}
          >
            {t('account.signOutEverywhere')}
          </Button>
        </CardHeader>
        <Problem text={submit.failure} />
      </Card>
      <LanguageChoice setting={account.language ?? null} />
      <Clients />
      <ChangePassword />
      <CloseAccount username={account.username} />
    </div>
  );
}
