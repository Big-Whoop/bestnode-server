import { t } from '@/lib/i18n';
import { Rich } from '@/components/Rich';
import { useEffect, useRef, useState } from 'react';
import { Field, input, NewPassword, Notice, Panel, Problem, useSubmit } from '@/components/Form';
import { Link } from '@/components/Link';
import { Button } from '@/components/ui/button';
import { accountApi } from '@/lib/api';
import { fragmentOf, passwordOk } from '@/lib/passwords';
import { navigate } from '@/lib/router';
import { useSession } from '@/lib/session';
import { PrivacyLink } from '@/pages/SitePages';

/** Where to go after signing in: `?next=` when it is a path of this site, the start page otherwise. */
export function nextOf(search: string): string {
  const next = new URLSearchParams(search).get('next');
  return next && next.startsWith('/') && !next.startsWith('//') ? next : '/';
}

/** A device authorization's code carried along, `?connect=ABCD-EFGH`. */
function connectOf(search: string): string | null {
  const code = new URLSearchParams(search).get('connect');
  return code && /^[A-Z]{4}-[A-Z]{4}$/.test(code) ? code : null;
}

export function SignInPage() {
  const { site, refresh } = useSession();
  const [login, setLogin] = useState('');
  const [password, setPassword] = useState('');
  const [stay, setStay] = useState(true);
  const [resent, setResent] = useState(false);
  const submit = useSubmit();
  const search = window.location.search;
  const unconfirmed = submit.problems.confirmation;
  return (
    <Panel title={t('auth.signIn')}>
      <form
        className="flex flex-col gap-3"
        onSubmit={(event) => {
          event.preventDefault();
          setResent(false);
          void submit
            .run(() => accountApi.signIn(login.trim(), password, stay))
            .then(async (ok) => {
              if (ok) {
                await refresh();
                navigate(nextOf(search));
              }
            });
        }}
      >
        <Field label={t('auth.login')}>
          <input className={input} autoComplete="username" value={login} onChange={(e) => setLogin(e.target.value)} />
        </Field>
        <Field label={t('auth.password')}>
          <input className={input} type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} />
        </Field>
        <label className="flex items-center gap-2 text-sm">
          <input type="checkbox" checked={stay} onChange={(e) => setStay(e.target.checked)} />
          {t('auth.stay')}
        </label>
        <Problem text={submit.failure} />
        {unconfirmed && (
          <div className="flex flex-col gap-2 rounded-md bg-warning/10 px-3 py-2 text-sm">
            <span>{unconfirmed}</span>
            {resent ? (
              <span>{t('auth.resent')}</span>
            ) : (
              <Button
                type="button"
                variant="outline"
                className="self-start"
                disabled={!login.includes('@')}
                title={login.includes('@') ? undefined : t('auth.resendTitle')}
                onClick={() => accountApi.resend(login.trim()).then(() => setResent(true))}
              >
                {t('auth.resend')}
              </Button>
            )}
          </div>
        )}
        <div className="flex items-center gap-3">
          <Button type="submit" disabled={submit.busy || !login || !password}>
            {t('auth.signIn')}
          </Button>
          <Link href="/password-forgotten" className="text-muted-foreground text-sm hover:underline">
            {t('auth.forgotten')}
          </Link>
        </div>
        {site?.registrationOpen && (
          <p className="text-muted-foreground text-sm">
            <Rich
              k="auth.noAccount"
              tags={{
                link: (text) => (
                  <Link href={`/register${connectOf(search) ? `?connect=${connectOf(search)}` : ''}`} className="underline">
                    {text}
                  </Link>
                ),
              }}
            />
          </p>
        )}
      </form>
    </Panel>
  );
}

export function RegisterPage() {
  const { site } = useSession();
  const [username, setUsername] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [sentTo, setSentTo] = useState<string | null>(null);
  const submit = useSubmit();
  const connect = connectOf(window.location.search);
  if (site && !site.registrationOpen) {
    return (
      <Panel title={t('auth.register')}>
        <p className="text-sm">{t('auth.closed')}</p>
      </Panel>
    );
  }
  if (sentTo) {
    return (
      <Panel title={t('auth.checkMail')}>
        <Notice>
          {t(connect ? 'auth.sentConnect' : 'auth.sent', { address: sentTo })}
        </Notice>
      </Panel>
    );
  }
  return (
    <Panel title={t('auth.register')}>
      <form
        className="flex flex-col gap-3"
        onSubmit={(event) => {
          event.preventDefault();
          const address = email.trim();
          void submit.run(() => accountApi.register(username.trim(), address, password, connect)).then((ok) => ok && setSentTo(address));
        }}
      >
        <Field label={t('auth.username')} problem={submit.problems.username} hint={t('auth.usernameHint')}>
          <input className={input} autoComplete="username" value={username} onChange={(e) => setUsername(e.target.value.toLowerCase())} />
        </Field>
        <Field label={t('auth.email')} problem={submit.problems.email}>
          <input className={input} type="email" autoComplete="email" value={email} onChange={(e) => setEmail(e.target.value)} />
        </Field>
        <NewPassword value={password} onChange={setPassword} problem={submit.problems.password} />
        <PrivacyLink />
        <Problem text={submit.failure} />
        <div className="flex items-center gap-3">
          <Button type="submit" disabled={submit.busy || !username || !email || !passwordOk(password)}>
            {t('auth.register')}
          </Button>
          <Link href={`/sign-in${connect ? `?connect=${connect}&next=${encodeURIComponent(`/connect?code=${connect}`)}` : ''}`} className="text-muted-foreground text-sm hover:underline">
            {t('auth.haveAccount')}
          </Link>
        </div>
      </form>
    </Panel>
  );
}

/** Posts the token of a confirmation link once, signs in and goes on (to `/connect` when the link carries a code). */
export function ConfirmPage() {
  const { refresh } = useSession();
  const [failure, setFailure] = useState<string | null>(null);
  const sent = useRef(false);
  useEffect(() => {
    if (sent.current) {
      return;
    }
    sent.current = true;
    const { token, connect } = fragmentOf(window.location.hash);
    if (!token) {
      setFailure(t('auth.noToken'));
      return;
    }
    window.history.replaceState(null, '', '/confirm');
    accountApi
      .confirm(token)
      .then(async () => {
        await refresh();
        navigate(connect && /^[A-Z]{4}-[A-Z]{4}$/.test(connect) ? `/connect?code=${connect}` : '/');
      })
      .catch((error: Error) => setFailure(error.message));
  }, [refresh]);
  return (
    <Panel title={t('auth.confirmTitle')}>
      {failure ? (
        <>
          <Problem text={failure} />
          <p className="text-sm">
            <Rich
              k="auth.linkOnce"
              tags={{
                link: (text) => (
                  <Link href="/sign-in" className="underline">
                    {text}
                  </Link>
                ),
              }}
            />
          </p>
        </>
      ) : (
        <p className="text-muted-foreground text-sm">{t('auth.confirming')}</p>
      )}
    </Panel>
  );
}

export function PasswordForgottenPage() {
  const [email, setEmail] = useState('');
  const [sent, setSent] = useState(false);
  const submit = useSubmit();
  return (
    <Panel title={t('auth.forgottenTitle')}>
      {sent ? (
        <Notice>{t('auth.resetSent', { address: email.trim() })}</Notice>
      ) : (
        <form
          className="flex flex-col gap-3"
          onSubmit={(event) => {
            event.preventDefault();
            void submit.run(() => accountApi.requestReset(email.trim())).then((ok) => ok && setSent(true));
          }}
        >
          <Field label={t('auth.email')} problem={submit.problems.email}>
            <input className={input} type="email" autoComplete="email" value={email} onChange={(e) => setEmail(e.target.value)} />
          </Field>
          <Problem text={submit.failure} />
          <Button type="submit" className="self-start" disabled={submit.busy || !email}>
            {t('auth.sendLink')}
          </Button>
        </form>
      )}
    </Panel>
  );
}

/** Sets a new password with the token of a reset link; every other session ends. */
export function ResetPage() {
  const { refresh } = useSession();
  const [token] = useState(() => fragmentOf(window.location.hash).token ?? '');
  const [password, setPassword] = useState('');
  const submit = useSubmit();
  useEffect(() => {
    if (window.location.hash) {
      window.history.replaceState(null, '', '/reset');
    }
  }, []);
  return (
    <Panel title={t('auth.newPasswordTitle')}>
      {!token && <Problem text={t('auth.noToken')} />}
      <form
        className="flex flex-col gap-3"
        onSubmit={(event) => {
          event.preventDefault();
          void submit.run(() => accountApi.reset(token, password)).then(async (ok) => {
            if (ok) {
              await refresh();
              navigate('/account');
            }
          });
        }}
      >
        <NewPassword value={password} onChange={setPassword} problem={submit.problems.password} label={t('auth.newPassword')} />
        <Problem text={submit.problems.token ?? submit.failure} />
        <Button type="submit" className="self-start" disabled={submit.busy || !token || !passwordOk(password)}>
          {t('auth.setPassword')}
        </Button>
      </form>
    </Panel>
  );
}

/**
 * The initial admin's first sign-in (F13): a username, an e-mail address and a new password instead of the one from
 * the log. Until then the site shows nothing else to it.
 */
export function SetupPage() {
  const { account, refresh } = useSession();
  const [username, setUsername] = useState(account?.username ?? 'admin');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [repeated, setRepeated] = useState('');
  const submit = useSubmit();
  const mismatch = repeated !== '' && repeated !== password;
  return (
    <Panel title={t('auth.setupTitle')}>
      <form
        className="flex flex-col gap-3"
        onSubmit={(event) => {
          event.preventDefault();
          void submit.run(() => accountApi.setUp(username.trim(), email.trim(), password)).then(async (ok) => {
            if (ok) {
              await refresh();
              navigate('/site-settings');
            }
          });
        }}
      >
        <p className="text-sm">
          {t('auth.setupText')}
        </p>
        <Field label={t('auth.username')} problem={submit.problems.username} hint={t('auth.setupUsernameHint')}>
          <input className={input} autoComplete="username" value={username} onChange={(e) => setUsername(e.target.value.toLowerCase())} />
        </Field>
        <Field label={t('auth.email')} problem={submit.problems.email} hint={t('auth.setupEmailHint')}>
          <input className={input} type="email" autoComplete="email" value={email} onChange={(e) => setEmail(e.target.value)} />
        </Field>
        <NewPassword value={password} onChange={setPassword} problem={submit.problems.password} label={t('auth.newPassword')} />
        <Field label={t('auth.again')} problem={mismatch ? t('auth.differ') : undefined}>
          <input className={input} type="password" autoComplete="new-password" value={repeated} onChange={(e) => setRepeated(e.target.value)} />
        </Field>
        <Problem text={submit.failure} />
        <div>
          <Button type="submit" disabled={submit.busy || !username || !email || !passwordOk(password) || repeated !== password}>
            {t('auth.setUp')}
          </Button>
        </div>
      </form>
    </Panel>
  );
}
