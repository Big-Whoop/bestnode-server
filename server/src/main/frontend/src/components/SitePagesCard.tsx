import { t } from '@/lib/i18n';
import { useEffect, useState } from 'react';
import { Field, input, Problem, useSubmit } from '@/components/Form';
import { PageHtml } from '@/components/PageHtml';
import { Button } from '@/components/ui/button';
import { Segments } from '@/components/ui/segments';
import { Switch } from '@/components/ui/switch';
import { pagesApi } from '@/lib/api';
import { movedPosition, SHORT_TITLE, validSlug } from '@/lib/pages';
import type { SitePage } from '@/lib/types';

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
                <span className="font-medium">{page.title}</span>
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
            const created = await pagesApi.create(newTitle);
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

/** Title, path name, Markdown with a preview, publishing, the privacy mark and deleting, for one page. */
function PageEditor({ page, onSaved, onDeleted }: { page: SitePage; onSaved: () => void; onDeleted: () => void }) {
  const [title, setTitle] = useState(page.title);
  const [slug, setSlug] = useState(page.slug);
  const [body, setBody] = useState(page.body);
  const [tab, setTab] = useState<'edit' | 'preview'>('edit');
  const [preview, setPreview] = useState<string | null>(null);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const submit = useSubmit();
  const changed = title !== page.title || slug !== page.slug || body !== page.body;
  useEffect(() => {
    if (tab !== 'preview') {
      return;
    }
    setPreview(null);
    void submit.run(async () => setPreview((await pagesApi.preview(body)).html));
  }, [tab]);
  const save = (extra: { published?: boolean; privacy?: boolean } = {}) =>
    void submit.run(async () => {
      await pagesApi.change(page.id, { title, slug, body, ...extra });
      onSaved();
    });
  return (
    <div className="flex flex-col gap-2" data-page-editor>
      <Problem text={submit.failure ?? submit.failed?.failure.reason} />
      <Field label={t('pagesCard.titleLabel')} hint={title.length > SHORT_TITLE ? t('pagesCard.longTitle') : undefined}>
        <input className={input} value={title} maxLength={80} onChange={(e) => setTitle(e.target.value)} />
      </Field>
      <Field label={t('pagesCard.path')} problem={validSlug(slug) ? undefined : t('pagesCard.badPath')}>
        <input className={input} value={slug} maxLength={40} onChange={(e) => setSlug(e.target.value.toLowerCase())} />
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
          value={body}
          maxLength={100_000}
          placeholder={t('pagesCard.markdown')}
          onChange={(e) => setBody(e.target.value)}
        />
      ) : (
        <div className="max-h-96 overflow-auto rounded-md border border-border p-2">
          {preview == null ? <span className="text-muted-foreground text-xs">…</span> : <PageHtml html={preview} />}
        </div>
      )}
      <Switch checked={page.privacy} label={t('pagesCard.isPrivacy')} onCheckedChange={(checked) => save({ privacy: checked })} />
      <div className="flex flex-wrap gap-2">
        <Button disabled={submit.busy || !changed || !validSlug(slug) || title.trim() === ''} onClick={() => save()}>
          {t('common.save')}
        </Button>
        <Button variant="outline" disabled={submit.busy || !validSlug(slug)} onClick={() => save({ published: !page.published })}>
          {page.published ? (changed ? t('pagesCard.saveUnpublish') : t('pagesCard.unpublish')) : changed ? t('pagesCard.savePublish') : t('pagesCard.publish')}
        </Button>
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
