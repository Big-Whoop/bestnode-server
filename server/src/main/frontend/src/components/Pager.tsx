import { t } from '@/lib/i18n';
import { useCallback, useState } from 'react';
import { Button } from '@/components/ui/button';
import { pageCount, pageInQuery, pageWithin, queryWithPage, rangeText } from '@/lib/paging';

/**
 * The page of the list `name`, kept in the address (`?finished=3`), so that back from a game or tournament returns to
 * the same page; turning a page replaces the address instead of adding a step to the history.
 */
export function usePage(name: string): [number, (page: number) => void] {
  const [page, setPage] = useState(() => pageInQuery(window.location.search, name));
  const turn = useCallback(
    (next: number) => {
      setPage(next);
      window.history.replaceState(window.history.state, '', window.location.pathname + queryWithPage(window.location.search, name, next));
    },
    [name],
  );
  return [page, turn];
}

/** Previous and next below a list with more than one page, and which rows it shows. */
export function Pager({ page, total, pageSize, onPage }: { page: number; total: number; pageSize: number; onPage: (page: number) => void }) {
  const pages = pageCount(total, pageSize);
  if (pages <= 1) {
    return null;
  }
  const shown = pageWithin(page, total, pageSize);
  return (
    <div className="flex flex-wrap items-center justify-end gap-2 border-t border-border px-3 py-2 text-sm" data-pager>
      <span className="text-muted-foreground tabular-nums">{rangeText(shown, total, pageSize)}</span>
      <Button variant="outline" className="h-7 px-2.5" disabled={shown === 0} onClick={() => onPage(0)} aria-label={t('pager.first')}>
        «
      </Button>
      <Button variant="outline" className="h-7 px-2.5" disabled={shown === 0} onClick={() => onPage(shown - 1)} data-previous>
        {t('pager.previous')}
      </Button>
      <span className="tabular-nums">
        {t('pager.page', { page: shown + 1, pages })}
      </span>
      <Button variant="outline" className="h-7 px-2.5" disabled={shown + 1 >= pages} onClick={() => onPage(shown + 1)} data-next>
        {t('pager.next')}
      </Button>
      <Button variant="outline" className="h-7 px-2.5" disabled={shown + 1 >= pages} onClick={() => onPage(pages - 1)} aria-label={t('pager.last')}>
        »
      </Button>
    </div>
  );
}
