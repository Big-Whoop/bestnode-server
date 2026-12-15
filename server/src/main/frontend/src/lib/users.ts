import type { Closure, UserState } from './types';

/** How a user's state reads on the users page (F42). */
export function stateLabel(state: UserState): string {
  switch (state) {
    case 'active':
      return 'Active';
    case 'unconfirmed':
      return 'Unconfirmed';
    case 'setting-up':
      return 'Setting up';
    case 'blocked':
      return 'Blocked';
    case 'closed':
      return 'Closed';
  }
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

function count(n: number, one: string, many: string = `${one}s`): string {
  return `${n} ${n === 1 ? one : many}`;
}

/**
 * What closing an account will do, one line each, in the order the confirmation lists them; only what applies. The
 * account itself always goes, so the list is never empty.
 */
export function closureLines(closure: Closure): string[] {
  const t = closure.tournaments;
  const lines: string[] = [];
  if (t.entriesRunning > 0) {
    lines.push(
      `${count(t.entriesRunning, 'entry', 'entries')} in running tournaments are withdrawn` +
        (t.gamesRunning > 0 ? `; ${count(t.gamesRunning, 'game')} playing now ${t.gamesRunning === 1 ? 'is' : 'are'} lost` : ''),
    );
  }
  if (t.entriesBeforeStart > 0) {
    lines.push(`${count(t.entriesBeforeStart, 'entry, invitation or request', 'entries, invitations and requests')} in tournaments that have not started go`);
  }
  if (t.ownedUnstarted > 0) {
    lines.push(`${count(t.ownedUnstarted, 'tournament')} of yours that ${t.ownedUnstarted === 1 ? 'has' : 'have'} not started ${t.ownedUnstarted === 1 ? 'is' : 'are'} deleted`);
  }
  if (t.ownedRunning > 0) {
    lines.push(`${count(t.ownedRunning, 'running tournament')} of yours ${t.ownedRunning === 1 ? 'plays' : 'play'} on without an owner`);
  }
  if (t.series > 0) {
    lines.push(`${count(t.series, 'series', 'series')} of yours ${t.series === 1 ? 'ends' : 'end'}`);
  }
  if (closure.clients > 0) {
    lines.push(`${count(closure.clients, 'client')} ${closure.clients === 1 ? 'is' : 'are'} deleted and disconnected`);
  }
  if (closure.books.deleted > 0) {
    lines.push(`${count(closure.books.deleted, 'opening book')} ${closure.books.deleted === 1 ? 'is' : 'are'} deleted`);
  }
  if (closure.books.kept > 0) {
    lines.push(`${count(closure.books.kept, 'opening book')} ${closure.books.kept === 1 ? 'stays' : 'stay'} for the admins, as others use ${closure.books.kept === 1 ? 'it' : 'them'}`);
  }
  lines.push('the e-mail address, the password and every session are deleted; past games keep the username, which nobody else can take');
  return lines;
}

/** Whether the confirmation's typed username matches, ignoring case and spaces around it. */
export function typedName(typed: string, username: string): boolean {
  return typed.trim().toLowerCase() === username.toLowerCase();
}
