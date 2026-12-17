import { useEffect, useState } from 'react';
import { Field, input, Notice, Panel, Problem, useSubmit } from '@/components/Form';
import { Link } from '@/components/Link';
import { Button } from '@/components/ui/button';
import { accountApi } from '@/lib/api';
import { navigate } from '@/lib/router';
import { useSession } from '@/lib/session';
import type { PendingAuthorization } from '@/lib/types';
import { PrivacyLink } from '@/pages/SitePages';

/** A user code as the client shows it, `ABCD-EFGH`, from what was typed or linked. */
export function userCodeOf(text: string | null | undefined): string | null {
  const letters = (text ?? '').toUpperCase().replace(/[^A-Z]/g, '');
  return letters.length === 8 ? `${letters.slice(0, 4)}-${letters.slice(4)}` : null;
}

function EnterCode() {
  const [typed, setTyped] = useState('');
  const code = userCodeOf(typed);
  return (
    <form
      className="flex flex-col gap-3"
      onSubmit={(event) => {
        event.preventDefault();
        if (code) {
          navigate(`/connect?code=${code}`);
        }
      }}
    >
      <Field label="The code your client shows">
        <input className={`${input} font-mono uppercase`} placeholder="ABCD-EFGH" value={typed} onChange={(e) => setTyped(e.target.value)} />
      </Field>
      <Button type="submit" className="self-start" disabled={!code}>
        Go on
      </Button>
    </form>
  );
}

function Approve({ code }: { code: string }) {
  const [pending, setPending] = useState<PendingAuthorization | null>(null);
  const [name, setName] = useState('');
  const [loadFailure, setLoadFailure] = useState<string | null>(null);
  const [outcome, setOutcome] = useState<'approved' | 'denied' | null>(null);
  const submit = useSubmit();
  useEffect(() => {
    accountApi
      .authorization(code)
      .then((found) => {
        setPending(found);
        setName(found.name);
      })
      .catch((error: Error) => setLoadFailure(error.message));
  }, [code]);
  if (outcome === 'approved') {
    return (
      <Notice>
        {name} is approved. The client receives its token within a few seconds and connects; you find it on your{' '}
        <Link href="/account" className="underline">account page</Link>.
      </Notice>
    );
  }
  if (outcome === 'denied') {
    return <Notice>The client was denied. It gets no token.</Notice>;
  }
  if (loadFailure) {
    return (
      <>
        <Problem text={loadFailure} />
        <p className="text-sm">A code is valid for 15 minutes. Click Connect in the client again for a new one.</p>
      </>
    );
  }
  if (!pending) {
    return <p className="text-muted-foreground text-sm">Loading…</p>;
  }
  return (
    <form
      className="flex flex-col gap-3"
      onSubmit={(event) => {
        event.preventDefault();
        void submit.run(() => accountApi.approve(code, name.trim())).then((ok) => ok && setOutcome('approved'));
      }}
    >
      <p className="text-sm">A client asks to play for your account.</p>
      <div className="text-center">
        <span className="font-mono text-3xl font-bold tracking-widest" data-testid="user-code">
          {pending.userCode}
        </span>
      </div>
      <p className="rounded-md bg-warning/10 px-3 py-2 text-sm">
        Only approve if you started this yourself and the code matches the one your client shows.
      </p>
      <Field label="Client name" problem={submit.problems.name} hint={`The client proposed ${pending.proposedName}; it plays as yourname/name.`}>
        <input className={input} value={name} onChange={(e) => setName(e.target.value)} />
      </Field>
      {pending.software && <p className="text-muted-foreground text-sm">Software: {pending.software}</p>}
      <PrivacyLink after=" for what this site keeps about your clients and engines." />
      <Problem text={submit.failure} />
      <div className="flex gap-2">
        <Button type="submit" disabled={submit.busy || !name.trim()}>
          Approve
        </Button>
        <Button
          type="button"
          variant="outline"
          disabled={submit.busy}
          onClick={() => void submit.run(() => accountApi.deny(code)).then((ok) => ok && setOutcome('denied'))}
        >
          Deny
        </Button>
      </div>
    </form>
  );
}

/** Approves a client that asked for a token with a device authorization (RFC 8628): `/connect?code=ABCD-EFGH`. */
export function ConnectPage() {
  const { account, site, loaded } = useSession();
  const code = userCodeOf(new URLSearchParams(window.location.search).get('code'));
  if (!loaded) {
    return null;
  }
  if (site?.yolo) {
    return (
      <Panel title="Connect a client">
        <p className="text-sm">This site runs in yolo mode: a client connects with only its name, without a token.</p>
      </Panel>
    );
  }
  if (!account) {
    const here = `/connect${code ? `?code=${code}` : ''}`;
    return (
      <Panel title="Connect a client">
        <p className="text-sm">Sign in to let a client play for your account.</p>
        <div className="flex gap-2">
          <Button onClick={() => navigate(`/sign-in?next=${encodeURIComponent(here)}${code ? `&connect=${code}` : ''}`)}>Sign in</Button>
          {site?.registrationOpen && (
            <Button variant="outline" onClick={() => navigate(`/register${code ? `?connect=${code}` : ''}`)}>
              Register
            </Button>
          )}
        </div>
      </Panel>
    );
  }
  return <Panel title="Connect a client">{code ? <Approve code={code} /> : <EnterCode />}</Panel>;
}
