import { t as text } from './i18n';
import type { Closure, UserState } from './types';

/** How a user's state reads on the users page (F42). */
export function stateLabel(state: UserState): string {
  return text(`user.state.${state}`);
}

/** The named palette colour of a state's badge (ADR 0024): no new colours. */
export function stateClass(state: UserState): string {
  switch (state) {
    case 'active':
      return 'border-success/50 text-success';
    case 'unconfirmed':
      return 'border-warning/50 text-warning';
    case 'setting-up':
      return 'border-info/50 text-info';
    case 'blocked':
      return 'border-danger/50 text-danger';
    case 'closed':
      return 'border-border text-muted-foreground';
  }
}


/**
 * What closing an account will do, one line each, in the order the confirmation lists them; only what applies. The
 * account itself always goes, so the list is never empty.
 */
/** What closing an account does, one line each; `theirs` words it for an admin deleting another user's account. */
export function closureLines(closure: Closure, theirs = false): string[] {
  const own = theirs ? ('closure.theirs' as const) : ('closure' as const);
  const t = closure.tournaments;
  const lines: string[] = [];
  if (t.entriesRunning > 0) {
    const entries = text('closure.entriesRunning', { count: t.entriesRunning });
    lines.push(t.gamesRunning > 0 ? text('closure.entriesRunningGames', { entries, count: t.gamesRunning }) : entries);
  }
  if (t.entriesBeforeStart > 0) {
    lines.push(text('closure.entriesBeforeStart', { count: t.entriesBeforeStart }));
  }
  if (t.ownedUnstarted > 0) {
    lines.push(text(`${own}.ownedUnstarted`, { count: t.ownedUnstarted }));
  }
  if (t.ownedRunning > 0) {
    lines.push(text(`${own}.ownedRunning`, { count: t.ownedRunning }));
  }
  if (t.series > 0) {
    lines.push(text(`${own}.series`, { count: t.series }));
  }
  if (closure.clients > 0) {
    lines.push(text('closure.clients', { count: closure.clients }));
  }
  if (closure.books.deleted > 0) {
    lines.push(text('closure.booksDeleted', { count: closure.books.deleted }));
  }
  if (closure.books.kept > 0) {
    lines.push(text('closure.booksKept', { count: closure.books.kept }));
  }
  lines.push(text('closure.account'));
  return lines;
}

/** Whether the confirmation's typed username matches, ignoring case and spaces around it. */
export function typedName(typed: string, username: string): boolean {
  return typed.trim().toLowerCase() === username.toLowerCase();
}
