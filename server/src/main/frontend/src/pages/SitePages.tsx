import { useEffect, useRef, useState } from 'react';
import { Field, input, Notice, Problem, useSubmit } from '@/components/Form';
import { Link } from '@/components/Link';
import { PageHtml } from '@/components/PageHtml';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { pagesApi, RequestFailed } from '@/lib/api';
import { useSession } from '@/lib/session';
import type { ContactState, SitePageView } from '@/lib/types';

/** One of the site's own pages at `/p/<slug>` (F47). */
export function SitePage({ slug }: { slug: string }) {
  const [page, setPage] = useState<SitePageView | null>(null);
  const [missing, setMissing] = useState(false);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    setMissing(false);
    setFailed(false);
    pagesApi
      .page(slug)
      .then(setPage)
      .catch((error: Error) => {
        const notFound = error instanceof RequestFailed && error.failure.status === 404;
        setMissing(notFound);
        setFailed(!notFound);
      });
  }, [slug]);
  if (failed) {
    return (
      <Card className="mx-auto max-w-2xl">
        <CardContent className="py-4 text-sm">
          <Problem text="The page could not be loaded. Try again later." />
        </CardContent>
      </Card>
    );
  }
  if (missing) {
    return (
      <Card className="mx-auto max-w-2xl">
        <CardContent className="py-4 text-sm">
          There is no such page. <Link href="/">To the start page</Link>
        </CardContent>
      </Card>
    );
  }
  if (!page) {
    return null;
  }
  return (
    <Card className="mx-auto max-w-3xl" data-site-page-view={page.slug}>
      <CardHeader>
        <h1 className="font-semibold">{page.title}</h1>
      </CardHeader>
      <CardContent className="py-3">
        <PageHtml html={page.html} />
      </CardContent>
    </Card>
  );
}

/** The contact form at `/contact` (F47): the message goes by mail to the site's operator. */
export function ContactPage() {
  const { account } = useSession();
  const [state, setState] = useState<ContactState | null>(null);
  const [name, setName] = useState('');
  const [email, setEmail] = useState(account?.email ?? '');
  const [subject, setSubject] = useState('');
  const [message, setMessage] = useState('');
  const [website, setWebsite] = useState('');
  const [sent, setSent] = useState(false);
  const openedAt = useRef(Date.now());
  const submit = useSubmit();
  useEffect(() => {
    pagesApi
      .contact()
      .then(setState)
      .catch(() => setState({ open: false, allowed: false }));
  }, []);
  useEffect(() => {
    if (account) {
      setName((previous) => previous || account.username);
      setEmail((previous) => previous || (account.email ?? ''));
    }
  }, [account]);
  if (!state) {
    return null;
  }
  const body = () => {
    if (!state.open) {
      return <p className="text-sm">The contact form is off on this site.</p>;
    }
    if (!state.allowed) {
      return (
        <p className="text-sm">
          <Link href={`/sign-in?next=${encodeURIComponent('/contact')}`}>Sign in</Link> to write to the operator.
        </p>
      );
    }
    if (sent) {
      return <Notice>Your message was sent. The operator answers by mail.</Notice>;
    }
    const problems = submit.problems;
    return (
      <form
        className="flex flex-col gap-3"
        onSubmit={(event) => {
          event.preventDefault();
          void submit.run(async () => {
            await pagesApi.send({ name, email, subject, message, website, openedAt: openedAt.current });
            setSent(true);
          });
        }}
      >
        <Problem text={submit.failure} />
        <Field label="Your name" problem={problems.name}>
          <input className={input} value={name} maxLength={80} autoComplete="name" onChange={(e) => setName(e.target.value)} />
        </Field>
        <Field label="Your e-mail address" problem={problems.email} hint="The operator answers here.">
          <input className={input} type="email" value={email} autoComplete="email" onChange={(e) => setEmail(e.target.value)} />
        </Field>
        <Field label="Subject" problem={problems.subject}>
          <input className={input} value={subject} maxLength={120} onChange={(e) => setSubject(e.target.value)} />
        </Field>
        <Field label="Message" problem={problems.message}>
          <textarea className={`${input} h-40 py-1`} value={message} maxLength={5000} onChange={(e) => setMessage(e.target.value)} />
        </Field>
        {/* a trap for bots: people never see or fill it */}
        <label className="hidden" aria-hidden="true">
          Website
          <input tabIndex={-1} autoComplete="off" value={website} onChange={(e) => setWebsite(e.target.value)} />
        </label>
        <div>
          <Button type="submit" disabled={submit.busy || !email || !subject.trim() || message.trim().length < 10}>
            Send
          </Button>
        </div>
      </form>
    );
  };
  return (
    <Card className="mx-auto max-w-md" data-contact>
      <CardHeader>
        <h1 className="font-semibold">Contact</h1>
      </CardHeader>
      <CardContent className="flex flex-col gap-3 py-3">{body()}</CardContent>
    </Card>
  );
}

/** "How we handle your data" next to where people give it, when the site has a published privacy notice (F47). */
export function PrivacyLink({ before = 'See ', after = ' for what this site keeps about you.' }: { before?: string; after?: string }) {
  const { pages } = useSession();
  if (!pages?.privacy) {
    return null;
  }
  const title = pages.pages.find((page) => page.slug === pages.privacy)?.title ?? 'the privacy notice';
  return (
    <p className="text-muted-foreground text-xs" data-privacy-link>
      {before}
      <Link href={`/p/${pages.privacy}`} className="underline">
        {title}
      </Link>
      {after}
    </p>
  );
}
