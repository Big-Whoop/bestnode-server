/** Helpers for the site's own pages (F47). */

/** Above this many characters a title makes the header long; the form warns. */
export const SHORT_TITLE = 20;

/** The path name the server gives a page from its title: "Privacy notice" becomes "privacy-notice". */
export function slugOf(title: string): string {
  const slug = title
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 40)
    .replace(/-+$/g, '');
  return slug === '' ? 'page' : slug;
}

/** Whether a path name is one the server takes. */
export function validSlug(slug: string): boolean {
  return /^[a-z0-9-]{1,40}$/.test(slug) && slug !== 'contact';
}

/** The pages with one moved up (-1) or down (+1): the position to send for it, or null at either end. */
export function movedPosition(index: number, step: -1 | 1, count: number): number | null {
  const to = index + step;
  return to < 0 || to >= count ? null : to;
}
