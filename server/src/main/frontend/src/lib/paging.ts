import { t } from './i18n';
/** Lists of tournaments and games in pages. */

/** How many rows a page of the tournaments and games lists has. */
export const PAGE_SIZE = 20;

/** One page of a list as the server answers it. */
export interface Paged {
  total: number;
  page: number;
  pageSize: number;
}

/** How many pages `total` rows take, at least one. */
export function pageCount(total: number, pageSize: number): number {
  return Math.max(1, Math.ceil(total / pageSize));
}

/** The page shown: `page` while it exists, else the last one, since a list can shrink while it is shown. */
export function pageWithin(page: number, total: number, pageSize: number): number {
  return Math.min(Math.max(0, page), pageCount(total, pageSize) - 1);
}

/** The rows of one page of a list the browser holds whole. */
export function pageOf<T>(rows: T[], page: number, pageSize: number): T[] {
  const shown = pageWithin(page, rows.length, pageSize);
  return rows.slice(shown * pageSize, (shown + 1) * pageSize);
}

/** "21–40 of 134": the rows a page shows. */
export function rangeText(page: number, total: number, pageSize: number): string {
  if (total === 0) {
    return '0';
  }
  const shown = pageWithin(page, total, pageSize);
  const first = shown * pageSize + 1;
  const last = Math.min(total, (shown + 1) * pageSize);
  return t('paging.range', { first, last, total });
}

/** The page of the list `name` in a query string, 0 first; the address says page 1 first. */
export function pageInQuery(search: string, name: string): number {
  const value = Number(new URLSearchParams(search).get(name));
  return Number.isInteger(value) && value > 1 ? value - 1 : 0;
}

/** The query string with the page of the list `name`, left out for the first page. */
export function queryWithPage(search: string, name: string, page: number): string {
  const params = new URLSearchParams(search);
  if (page > 0) {
    params.set(name, String(page + 1));
  } else {
    params.delete(name);
  }
  const query = params.toString();
  return query ? `?${query}` : '';
}
