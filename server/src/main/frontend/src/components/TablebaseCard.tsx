import { t } from '@/lib/i18n';
import { useEffect, useState } from 'react';
import { Problem, useSubmit } from '@/components/Form';
import { Button } from '@/components/ui/button';
import { tablebasesApi, tournamentsApi } from '@/lib/api';
import { progress, progressLine, removalQuestion, shortage, size, stateLine, targetLabel, toDownload } from '@/lib/tablebases';
import type { TablebaseDownload } from '@/lib/types';
import { when } from '@/lib/update';

/** How often the card asks again while a download runs. */
const REFRESH_MS = 2000;

/**
 * The site settings' card "Tablebases" (F32): which Syzygy tables the server has, and for an admin to have it download
 * 3 to 5 or 3 to 6 pieces itself, with the free space, the progress, pause and resume, a check of the files and their
 * removal. A complete level is used at once, without a restart.
 */
export function TablebaseCard({ onChanged }: { onChanged?: () => void }) {
  const [view, setView] = useState<TablebaseDownload | null>(null);
  const [choice, setChoice] = useState<number | null>(null);
  const submit = useSubmit();
  useEffect(() => {
    tablebasesApi
      .get()
      .then(setView)
      .catch(() => setView(null));
  }, []);
  const working = view?.state === 'downloading';
  const available = view?.available;
  useEffect(() => {
    if (!working) {
      return;
    }
    const timer = window.setInterval(() => {
      tablebasesApi
        .get()
        .then(setView)
        .catch(() => undefined);
    }, REFRESH_MS);
    return () => window.clearInterval(timer);
  }, [working]);
  useEffect(() => {
    // the tournament form reads the site's pieces: tell the session when a level came or went
    if (available !== undefined) {
      onChanged?.();
    }
  }, [available]);
  if (!view) {
    return null;
  }
  const chosen = choice ?? view.target;
  const short = chosen > 0 ? shortage(view, chosen) : null;
  const rest = chosen > 0 ? toDownload(view, chosen) : 0;
  const removes = chosen < view.target && view.levels.some((level) => level.level > chosen && level.downloaded > 0);
  const bar = progress(view);
  const unfinished = view.state === 'downloading' || view.state === 'paused' || view.state === 'failed';
  const apply = () => {
    void submit.run(async () => {
      if (removes) {
        const tournaments = await tournamentsApi.list().catch(() => []);
        if (!window.confirm(removalQuestion(view, chosen, tournaments))) {
          return;
        }
      }
      setView(await tablebasesApi.target(chosen));
      setChoice(null);
    });
  };
  return (
    <div className="flex flex-col gap-2" data-tablebases>
      <span className="text-sm font-semibold">{t('tablebases.title')}</span>
      <span className="text-sm" data-tablebases-state>
        {stateLine(view)}
      </span>
      {view.off ? (
        <span className="text-muted-foreground text-xs" data-tablebases-off>
          {t('tablebases.off', { reason: view.off })}
        </span>
      ) : (
        <>
          <div className="flex flex-col gap-1" role="radiogroup" aria-label={t('tablebases.toHave')}>
            {[0, 5, 6].map((target) => {
              const needs = target > 0 ? toDownload(view, target) : 0;
              return (
                <label key={target} className="flex items-center gap-2 text-sm">
                  <input
                    type="radio"
                    name="tablebase-target"
                    checked={chosen === target}
                    disabled={submit.busy}
                    onChange={() => setChoice(target)}
                  />
                  <span>{targetLabel(view, target)}</span>
                  {target > 0 && (
                    <span className="text-muted-foreground text-xs">
                      {needs > 0 ? t('tablebases.toDownload', { size: size(needs) }) : t('tablebases.allThere')}
                    </span>
                  )}
                </label>
              );
            })}
          </div>
          <span className="text-muted-foreground text-xs">
            {view.freeBytes != null ? t('tablebases.free', { size: size(view.freeBytes), folder: view.folder ?? '' }) : t('tablebases.folder', { folder: view.folder ?? '' })}{' '}
            {t('tablebases.wdlOnly')}
          </span>
          {short && (
            <span className="text-sm text-warning" data-tablebases-short>
              {short}
            </span>
          )}
          {unfinished && view.target > 0 && (
            <div className="flex flex-col gap-1" data-tablebases-progress>
              <div
                className="h-2 w-full overflow-hidden rounded-sm bg-track"
                role="progressbar"
                aria-valuemin={0}
                aria-valuemax={bar.total}
                aria-valuenow={bar.done}
              >
                <div className="h-full bg-info-strong" style={{ width: `${bar.total > 0 ? (100 * bar.done) / bar.total : 0}%` }} />
              </div>
              <span className="text-sm">
                {view.state === 'paused' ? `${t('tablebases.pausedPrefix')} ` : ''}
                {progressLine(view)}
              </span>
              {view.state === 'downloading' && view.current && (
                <span className="text-muted-foreground text-xs">
                  {t(view.current.checking ? 'tablebases.checking' : 'tablebases.downloading', { name: view.current.name })}
                </span>
              )}
            </div>
          )}
          {view.state === 'failed' && view.error && (
            <span className="text-sm text-danger" data-tablebases-error>
              {view.error}
            </span>
          )}
          {view.state === 'done' && view.target > 0 && (
            <span className="text-sm" data-tablebases-done>
              {view.available >= view.target
                ? t('tablebases.active', { count: view.available })
                : t('tablebases.downloadedOnly', { target: view.target, count: view.available })}
              {view.changedAt ? ` ${t('tablebases.since', { when: when(view.changedAt) })}` : ''}.
            </span>
          )}
          <Problem text={submit.failure} />
          <div className="flex flex-wrap gap-2">
            {chosen !== view.target && (
              <Button disabled={submit.busy || (!removes && short != null)} onClick={apply}>
                {chosen > view.target ? (rest > 0 ? t('tablebases.download') : t('tablebases.use')) : removes ? t('tablebases.remove') : t('tablebases.set')}
              </Button>
            )}
            {view.state === 'downloading' && (
              <Button variant="outline" disabled={submit.busy} onClick={() => void submit.run(async () => setView(await tablebasesApi.pause()))}>
                {t('common.pause')}
              </Button>
            )}
            {(view.state === 'paused' || view.state === 'failed') && (
              <Button variant="outline" disabled={submit.busy} onClick={() => void submit.run(async () => setView(await tablebasesApi.resume()))}>
                {t('common.resume')}
              </Button>
            )}
            {view.state === 'done' && view.target > 0 && (
              <Button variant="outline" disabled={submit.busy} onClick={() => void submit.run(async () => setView(await tablebasesApi.check()))}>
                {t('tablebases.checkFiles')}
              </Button>
            )}
          </div>
        </>
      )}
    </div>
  );
}
