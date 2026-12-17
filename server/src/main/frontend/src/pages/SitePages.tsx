import { Rich } from '@/components/Rich';
import { t, type MessageKey } from '@/lib/i18n';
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
          <Problem text={t('page.failed')} />
        </CardContent>
      </Card>
    );
  }
  if (missing) {
    return (
      <Card className="mx-auto max-w-2xl">
        <CardContent className="py-4 text-sm">
          <Rich k="page.missing" tags={{ link: (text) => <Link href="/">{text}</Link> }} />
        </CardContent>
      </Card>
    );
  }
  if (!page) {
    return null;
  }
  return (
    <Card className="mx-auto max-w-3xl" data-site-page-view={page.slug} lang={page.language}>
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
      return <p className="text-sm">{t('contact.off')}</p>;
    }
    if (!state.allowed) {
      return (
        <p className="text-sm">
          <Rich k="contact.signIn" tags={{ link: (text) => <Link href={`/sign-in?next=${encodeURIComponent('/contact')}`}>{text}</Link> }} />
        </p>
      );
    }
    if (sent) {
      return <Notice>{t('contact.sent')}</Notice>;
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
        <Field label={t('contact.name')} problem={problems.name}>
          <input className={input} value={name} maxLength={80} autoComplete="name" onChange={(e) => setName(e.target.value)} />
        </Field>
        <Field label={t('contact.email')} problem={problems.email} hint={t('contact.emailHint')}>
          <input className={input} type="email" value={email} autoComplete="email" onChange={(e) => setEmail(e.target.value)} />
        </Field>
        <Field label={t('contact.subject')} problem={problems.subject}>
          <input className={input} value={subject} maxLength={120} onChange={(e) => setSubject(e.target.value)} />
        </Field>
        <Field label={t('contact.message')} problem={problems.message}>
          <textarea className={`${input} h-40 py-1`} value={message} maxLength={5000} onChange={(e) => setMessage(e.target.value)} />
        </Field>
        {/* a trap for bots: people never see or fill it */}
        <label className="hidden" aria-hidden="true">
          {t('contact.trap')}
          <input tabIndex={-1} autoComplete="off" value={website} onChange={(e) => setWebsite(e.target.value)} />
        </label>
        <div>
          <Button type="submit" disabled={submit.busy || !email || !subject.trim() || message.trim().length < 10}>
            {t('contact.send')}
          </Button>
        </div>
      </form>
    );
  };
  return (
    <Card className="mx-auto max-w-md" data-contact>
      <CardHeader>
        <h1 className="font-semibold">{t('contact.title')}</h1>
      </CardHeader>
      <CardContent className="flex flex-col gap-3 py-3">{body()}</CardContent>
    </Card>
  );
}

/** "How we handle your data" next to where people give it, when the site has a published privacy notice (F47). */
export function PrivacyLink({ text = 'privacy.you' }: { text?: MessageKey }) {
  const { pages } = useSession();
  if (!pages?.privacy) {
    return null;
  }
  const title = pages.pages.find((page) => page.slug === pages.privacy)?.title ?? t('privacy.fallback');
  return (
    <p className="text-muted-foreground text-xs" data-privacy-link>
      <Rich
        k={text}
        params={{ title }}
        tags={{
          link: (shown) => (
            <Link href={`/p/${pages.privacy}`} className="underline">
              {shown}
            </Link>
          ),
        }}
      />
    </p>
  );
}
