import { language, LANGUAGES, t } from '@/lib/i18n';
import { useEffect, useState } from 'react';
import { Field, input, Problem, useSubmit } from '@/components/Form';
import { PageHtml } from '@/components/PageHtml';
import { Button } from '@/components/ui/button';
import { Segments } from '@/components/ui/segments';
import { Switch } from '@/components/ui/switch';
import { pagesApi } from '@/lib/api';
import { movedPosition, SHORT_TITLE, validSlug } from '@/lib/pages';
import type { SitePage, SitePageText } from '@/lib/types';

/**
 * The site settings' card "Pages" (F47): the site's own pages (privacy notice, legal notice, about), written in
 * Markdown, published in the header between "Play with your engines" and the theme selector, in this order. One page
 * may be the privacy notice, which registration, client approval and account closing link.
 */
export function SitePagesCard({ onChanged }: { onChanged: () => void }) {
  const [pages, setPages] = useState<SitePage[] | null>(null);
  const [editing, setEditing] = useState<string | null>(null);
  const [newTitle, setNewTitle] = useState('');
  const submit = useSubmit();
  const reload = async () => {
    setPages(await pagesApi.all());
    onChanged();
  };
  useEffect(() => {
    pagesApi
      .all()
      .then(setPages)
      .catch(() => setPages(null));
  }, []);
  if (!pages) {
    return null;
  }
  return (
    <div className="flex flex-col gap-2" data-site-pages>
      <span className="text-sm font-semibold">{t('pagesCard.title')}</span>
      <span className="text-muted-foreground text-xs">{t('pagesCard.text')}</span>
      <Problem text={submit.failure ?? submit.failed?.failure.reason} />
      {pages.length > 0 && (
        <ul className="flex flex-col divide-y divide-border rounded-md border border-border">
          {pages.map((page, index) => (
            <li key={page.id} className="flex flex-col gap-2 px-2 py-1.5" data-site-page={page.slug}>
              <div className="flex flex-wrap items-center gap-2 text-sm">
                <span className="font-medium">{page.texts[page.language]?.title}</span>
                {Object.keys(LANGUAGES).length > 1 && (
                  <span className="text-muted-foreground text-xs" data-page-languages>
                    {Object.keys(page.texts)
                      .map((code) => code.toUpperCase())
                      .join(' ')}
                  </span>
                )}
                <a href={`/p/${page.slug}`} className="text-muted-foreground text-xs hover:underline">
                  /p/{page.slug}
                </a>
                {page.privacy && <span className="rounded bg-muted px-1.5 text-xs">{t('pagesCard.privacy')}</span>}
                <span className={page.published ? 'text-xs text-success' : 'text-muted-foreground text-xs'}>
                  {page.published ? t('pagesCard.published') : t('pagesCard.draft')}
                </span>
                <span className="ml-auto flex gap-1">
                  {([-1, 1] as const).map((step) => {
                    const to = movedPosition(index, step, pages.length);
                    return (
                      <Button
                        key={step}
                        variant="ghost"
                        className="h-6 px-1.5"
                        aria-label={step < 0 ? t('pagesCard.up') : t('pagesCard.down')}
                        disabled={to == null || submit.busy}
                        onClick={() =>
                          void submit.run(async () => {
                            await pagesApi.change(page.id, { position: to ?? index });
                            await reload();
                          })
                        }
                      >
                        {step < 0 ? '↑' : '↓'}
                      </Button>
                    );
                  })}
                  <Button variant="outline" className="h-6 px-2" onClick={() => setEditing(editing === page.id ? null : page.id)}>
                    {editing === page.id ? t('pagesCard.close') : t('pagesCard.edit')}
                  </Button>
                </span>
              </div>
              {editing === page.id && (
                <PageEditor
                  key={page.id}
                  page={page}
                  onSaved={() => void submit.run(reload)}
                  onDeleted={() => {
                    setEditing(null);
                    void submit.run(reload);
                  }}
                />
              )}
            </li>
          ))}
        </ul>
      )}
      <form
        className="flex gap-2"
        onSubmit={(event) => {
          event.preventDefault();
          void submit.run(async () => {
            const created = await pagesApi.create(newTitle, language());
            setNewTitle('');
            await reload();
            setEditing(created.id);
          });
        }}
      >
        <input className={input} placeholder={t('pagesCard.newTitle')} value={newTitle} maxLength={80} onChange={(e) => setNewTitle(e.target.value)} />
        <Button type="submit" variant="outline" className="shrink-0" disabled={submit.busy || newTitle.trim() === "" || pages.length >= 20}>
          {t('pagesCard.new')}
        </Button>
      </form>
    </div>
  );
}

/** A text that is not there: no title and no Markdown. */
function blank(text: SitePageText | undefined): boolean {
  return text == null || (text.title.trim() === '' && text.body.trim() === '');
}

/** The page's languages for the tabs: the main one first, then the others by their names. */
function tabLanguages(main: string): string[] {
  return Object.keys(LANGUAGES).sort((a, b) =>
    a === main ? -1 : b === main ? 1 : LANGUAGES[a].name.localeCompare(LANGUAGES[b].name),
  );
}

/**
 * Path name, then per language (one tab each, F48) title and Markdown with a preview; publishing, the privacy mark and
 * deleting, for one page. A language left empty shows its visitors the main language's text.
 */
function PageEditor({ page, onSaved, onDeleted }: { page: SitePage; onSaved: () => void; onDeleted: () => void }) {
  const [texts, setTexts] = useState<Record<string, SitePageText>>(() =>
    Object.fromEntries(Object.keys(LANGUAGES).map((code) => [code, page.texts[code] ?? { title: '', body: '' }])),
  );
  const [slug, setSlug] = useState(page.slug);
  const [shown, setShown] = useState(page.language in LANGUAGES ? page.language : language());
  const [tab, setTab] = useState<'edit' | 'preview'>('edit');
  const [preview, setPreview] = useState<string | null>(null);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const submit = useSubmit();
  const text = texts[shown];
  const name = LANGUAGES[shown].name;
  // what changed: a text set or changed, null for one emptied
  const changes: Record<string, SitePageText | null> = {};
  for (const [code, edited] of Object.entries(texts)) {
    const saved = page.texts[code];
    if (blank(edited)) {
      if (saved != null && code !== page.language) {
        changes[code] = null;
      }
    } else if (saved == null || saved.title !== edited.title || saved.body !== edited.body) {
      changes[code] = edited;
    }
  }
  const untitled = Object.entries(texts).find(
    ([code, edited]) => edited.title.trim() === '' && (code === page.language || !blank(edited)),
  )?.[0];
  const changed = slug !== page.slug || Object.keys(changes).length > 0;
  const valid = validSlug(slug) && untitled == null;
  useEffect(() => {
    if (tab !== 'preview') {
      return;
    }
    setPreview(null);
    void submit.run(async () => setPreview((await pagesApi.preview(text.body)).html));
  }, [tab, shown]);
  const save = (extra: { published?: boolean; privacy?: boolean; language?: string } = {}) =>
    void submit.run(async () => {
      await pagesApi.change(page.id, { slug, texts: changes, ...extra });
      onSaved();
    });
  const edit = (change: Partial<SitePageText>) => setTexts({ ...texts, [shown]: { ...text, ...change } });
  return (
    <div className="flex flex-col gap-2" data-page-editor>
      <Problem
        text={
          submit.failure ??
          submit.failed?.failure.reason ??
          (untitled != null && untitled !== shown ? t('pagesCard.titleNeeded', { language: LANGUAGES[untitled].name }) : undefined)
        }
      />
      <Field label={t('pagesCard.path')} problem={validSlug(slug) ? undefined : t('pagesCard.badPath')}>
        <input className={input} value={slug} maxLength={40} onChange={(e) => setSlug(e.target.value.toLowerCase())} />
      </Field>
      {Object.keys(LANGUAGES).length > 1 && (
        <div className="flex flex-col gap-1" data-page-languages-tabs>
          <Segments
            label={t('pagesCard.languages')}
            options={tabLanguages(page.language).map((code) => ({
              value: code,
              label: code === page.language ? t('pagesCard.main', { language: LANGUAGES[code].name }) : LANGUAGES[code].name,
            }))}
            value={shown}
            onChange={setShown}
          />
          <span className="text-muted-foreground text-xs">
            {shown !== page.language && blank(text) ? t('pagesCard.emptyLanguage', { language: name }) : t('pagesCard.mainHint')}
          </span>
        </div>
      )}
      <Field
        label={t('pagesCard.titleLabel')}
        hint={text.title.length > SHORT_TITLE ? t('pagesCard.longTitle') : undefined}
        problem={untitled === shown ? t('pagesCard.titleNeeded', { language: name }) : undefined}
      >
        <input className={input} lang={shown} value={text.title} maxLength={80} onChange={(e) => edit({ title: e.target.value })} />
      </Field>
      <Segments
        label={t('pagesCard.tabs')}
        small
        options={[
          { value: 'edit', label: t('pagesCard.edit') },
          { value: 'preview', label: t('pagesCard.preview') },
        ]}
        value={tab}
        onChange={setTab}
      />
      {tab === 'edit' ? (
        <textarea
          className={`${input} h-64 py-1 font-mono text-xs`}
          lang={shown}
          value={text.body}
          maxLength={100_000}
          placeholder={t('pagesCard.markdown')}
          onChange={(e) => edit({ body: e.target.value })}
        />
      ) : (
        <div className="max-h-96 overflow-auto rounded-md border border-border p-2" lang={shown}>
          {preview == null ? <span className="text-muted-foreground text-xs">…</span> : <PageHtml html={preview} />}
        </div>
      )}
      <Switch checked={page.privacy} label={t('pagesCard.isPrivacy')} onCheckedChange={(checked) => save({ privacy: checked })} />
      <div className="flex flex-wrap gap-2">
        <Button disabled={submit.busy || !changed || !valid} onClick={() => save()}>
          {t('common.save')}
        </Button>
        <Button variant="outline" disabled={submit.busy || !valid} onClick={() => save({ published: !page.published })}>
          {page.published ? (changed ? t('pagesCard.saveUnpublish') : t('pagesCard.unpublish')) : changed ? t('pagesCard.savePublish') : t('pagesCard.publish')}
        </Button>
        {shown !== page.language && text.title.trim() !== '' && (
          <Button variant="outline" disabled={submit.busy || !valid} onClick={() => save({ language: shown })}>
            {t('pagesCard.makeMain', { language: name })}
          </Button>
        )}
        {confirmDelete ? (
          <>
            <Button
              variant="outline"
              className="text-danger"
              onClick={() =>
                void submit.run(async () => {
                  await pagesApi.remove(page.id);
                  onDeleted();
                })
              }
            >
              {t('pagesCard.deleteForGood')}
            </Button>
            <Button variant="ghost" onClick={() => setConfirmDelete(false)}>
              {t('pagesCard.keep')}
            </Button>
          </>
        ) : (
          <Button variant="ghost" className="ml-auto" onClick={() => setConfirmDelete(true)}>
            {t('pagesCard.delete')}
          </Button>
        )}
      </div>
    </div>
  );
}
