# F42: Closing accounts and user administration

- **Status:** draft
- **Repositories:** server (the client and the protocol do not change)
- **Builds on:** F05 (accounts, sessions, clients and tokens, `app_user.disabled`, admins), F13 (admin flag, initial
  admin), F04/F12 (entries, withdrawals), F18 (rankings), F19 (opening books), F33 (queue), F34 (series), ADR 0056
  (deleting tournaments).
- **Decision record:** [ADR 0057](../../decisions/0057-closed-accounts-stay-as-tombstones.md): a closed account keeps
  its row and its username, everything else about the person goes.

## Goal

Today nobody can leave BestNode: F05 left "deleting one's account" for later, and an admin disables a user only
with an `update` in the database. Afterwards a **user closes their own account** from the account page, and an
**admin manages users** on a new *Users* page: lists and searches them, opens one, edits them, blocks and unblocks
them, and deletes them (Peter, 2026-12-15).

## Scope

In:

- **Close account** on the account page, confirmed with the password.
- A *Users* page for admins: list with search, filters, sorting and paging; a page per user with their clients,
  tournaments, series and current entries.
- Admin actions: **edit** (username, e-mail address, admin flag, confirm by hand, send a password reset link, sign
  out everywhere), **block** and **unblock**, **delete**.
- What closing, blocking and deleting do to the user's sessions, clients and tokens, entries, running games, owned
  tournaments, queue, series, opening books and rankings (below, in one table).
- A mail to the user when they close their account, and when an admin blocks or deletes it.

Not in:

- Users changing their own username or e-mail address (still for later, as in F05).
- An export of one's data (GDPR "data portability"); erasure is what this feature does.
- Rewriting the names in past games (see "Names in history" and open question 1).
- An audit log beyond the log lines and the `blocked_*` and `closed_*` columns.
- Yolo mode: there are no accounts to close or manage; the endpoints answer `404` and the UI hides them.

## Behaviour

### Words

- **Active**: confirmed, set up, not blocked, not closed.
- **Blocked**: `app_user.disabled` (F05), set by an admin; reversible.
- **Closed**: closed by the user or deleted by an admin; not reversible. The row stays as a tombstone (ADR 0057).
- **Unconfirmed** and **Setting up** (F13's `must_set_up`) as before.

### Names in history

Games, PGNs, standings, entries and rankings store a player as text, `username/client/engine` (F05, F23); a
renamed client already leaves its past games under the old name. This feature keeps that: a closed account's
username **stays on its past games and is never given to anyone else** (the tombstone row keeps it in the unique
index), so that history cannot be taken over by a newcomer with the same name. A username an admin renames away
from is kept as **retired** for the same reason (`retired_username`), and registration and renames refuse it.

### What happens to a user's things

| | Close (user) and Delete (admin) | Block (admin) | Unblock |
|---|---|---|---|
| Sign-in | impossible; sessions deleted | impossible; sessions deleted | possible again |
| E-mail, password, tokens | erased: e-mail and password hash set to null, mail tokens deleted | kept | — |
| Clients | deleted (rows and tokens; their machine text with them); connected ones closed with `4001` | kept, tokens refused; connected ones closed with `4001` | tokens work again |
| Pending device authorizations | deleted | denied | — |
| Entries in registering or queued tournaments | removed, slots and requests with them; invited slots of theirs become open slots | removed, as for close | not restored |
| Entries in running tournaments | withdrawn with reason "account closed": pending games forfeited, running games lost by abandonment (as a withdrawal today, open question 2) | withdrawn with reason "blocked" | not restored |
| Fillers (F30) and slot requests | removed | removed | — |
| Owned tournaments that have not started (registering, queued, cancelled before the start) | deleted as by ADR 0056 | stay; leave the queue (F33); cannot be started while blocked; admins may change or delete them | may be started again |
| Owned running tournaments | play on to the end **without an owner** (`owner_id` null: admins only, as tournaments from before F05) | play on; the owner cannot change them while blocked | — |
| Owned finished or cancelled tournaments | stay, without an owner | stay | — |
| Series (F34) | ended, owner removed; occurrences opened but not started are deleted | paused | stay paused; the owner resumes them |
| Opening books (F19) | deleted, unless shared or used by another user's tournament: then kept without owner (admins manage them) | kept | — |
| Rankings (F18) | games still count for the opponents' ratings; the user and their setups are **no longer listed** (open question 3) | listed as before | — |
| Past games and PGNs | unchanged, under the old username | unchanged | — |
| Mail | "your account is closed" (close) or "an admin deleted your account" (delete), sent before the address is erased | "an admin blocked your account", with the admin's note if one was given | "your account is open again" |

**An account without history is removed entirely**: when the account has no game, no entry in a started
tournament, no owned started tournament and no shared or used book, the row is deleted and its username is free
again (like the unconfirmed accounts that F05 deletes after 7 days).

### Guards

- The **last admin** can neither close their account, nor be blocked, deleted or lose the admin flag: answer `409`
  "BestNode needs at least one other admin first". Admins are the flag (F13) plus `bestnode.account.admins`; an
  admin from the configuration is counted, but their flag cannot be removed in the UI ("admin from the
  configuration").
- An admin blocks, deletes or demotes **only other users**. For themselves: Close account on the account page.
- The initial admin while setting up (F13) cannot be closed.
- Every action is one request handled in `TournamentDirector`'s serialized flow for the tournament side and one
  database transaction for the account side, so that a game starting at the same moment either sees the user
  active or not at all.

### Close account (user)

- On the account page, a section **Close account** at the bottom, with the Delete styling of tournaments
  (`text-danger`, existing tokens only). It lists what will happen with the user's own numbers from
  `GET /api/account/closure` (entries in running tournaments, running games now, owned tournaments that will be
  deleted, owned running tournaments that go on without owner, series, books deleted and kept), and asks for the
  password and the username typed again.
- `POST /api/account/closure` with `{password}`: `204`, the session cookie is cleared, the UI shows "Your account
  is closed" on the landing page. Wrong password `401` (counted by F05's throttle); last admin `409`.
- Closing is immediate and cannot be undone (open question 4).

### Blocked users signing in

F05 answers `401` with one message for a blocked user, a wrong password and an unknown login. Afterwards a
**correct password** of a blocked account gets `403` "This account is blocked. Ask the site's admins." (as F05 does
for "not confirmed"); everything else keeps the one `401` (open question 5). A blocked user's client gets `4001`
as today.

### Users page (admins)

- A menu entry **Users** next to *Site settings*, route `/admin/users`.
- `GET /api/admin/users?query=&state=&admin=&sort=&page=`: 50 per page; `query` matches username or e-mail
  address (prefix, ignoring case); `state` is `active`, `unconfirmed`, `setting-up`, `blocked`, `closed` or empty
  for all but closed; sort by `username`, `registered` or `lastActive`, each both ways.
- Each row: username, e-mail address, state badge, admin badge ("configuration" or "flag"), registered, last
  active, clients (connected/total), entries in unfinished tournaments, owned tournaments.
- **Last active** is a new column `app_user.last_active_at`, written with a session's last use (at most once an
  hour, as F05 does) and when one of the user's clients says `hello`.
- `GET /api/admin/users/{id}`: the row's data plus the clients (name, machine, last seen, connected, engines last
  reported), owned tournaments with state, series, current entries with their tournaments, books; for a blocked
  user who blocked them, when and the note.
- Admins see e-mail addresses only here; the page is admin-only (`403` for others, hidden in the UI).

### Edit (admin)

`PUT /api/admin/users/{id}` with any of:

- `username`: same rules as registration (F05). Refused with `409` while the user has an entry in a tournament
  that is not finished or a game running, like a client rename. The old name goes to `retired_username`; the user's
  connected clients are closed as renamed and come back as `newname/client` with the same token. Past games keep
  the old name; rankings start the renamed setups fresh (open question 6).
- `email`: syntax and uniqueness as at registration; the account stays confirmed (the admin vouches for it) and a
  notice goes to the old address (open question 7).
- `admin`: true or false, within the guards.
- `confirmed: true`: confirms an unconfirmed account without the mail.

Plus `POST /api/admin/users/{id}/password-reset` (sends F05's reset mail; an admin never sees or sets a password)
and `DELETE /api/admin/users/{id}/sessions` (signs the user out everywhere).

### Block, unblock, delete (admin)

- `POST /api/admin/users/{id}/block` with `{note}` (optional, up to 500 characters, mailed to the user and shown to
  admins): effects as in the table, `blocked_at`, `blocked_by`, `block_note` written. `POST .../unblock`.
- `DELETE /api/admin/users/{id}`: effects of Close, mail "an admin deleted your account", `closed_by` = the admin.
  The UI asks for confirmation with the same numbers as Close (`GET /api/admin/users/{id}/closure`) and the
  username typed again.
- A closed account is listed only with the `closed` filter, read-only: username, registered, closed, by whom.

### Data

Migration `V25__account_closing.sql` (the next free number when built), expand only (ADR 0047):

| Change | Why |
|---|---|
| `app_user.closed_at timestamptz`, `closed_by uuid` | tombstone; `closed_by` null when the user closed it |
| `app_user.blocked_at timestamptz`, `blocked_by uuid`, `block_note text` | who blocked and why; `disabled` stays the switch |
| `app_user.last_active_at timestamptz` | the list's last active |
| table `retired_username (name text primary key, user_id uuid, retired_at timestamptz)` with a lower-case unique index | renamed-away names stay taken |

The foreign keys with `on delete cascade` (books, series) are not changed: a tombstone row is not deleted, and the
full removal of an account without history has nothing left that cascades.

### Logs

One `INFO` line per action: who, whom, what, and the counts of the table (entries withdrawn, tournaments deleted,
games lost by abandonment). No e-mail addresses in the log.

## Acceptance criteria

1. A user with a client, an entry in a registering and in a running tournament, an owned registering tournament,
   an owned running tournament, a series and a private book closes their account with the right password: their
   session ends, the client is closed with `4001` and its token no longer signs in, the registering entry is gone,
   the running entry is withdrawn with "account closed" and its running game lost by abandonment, the owned
   registering tournament is deleted, the owned running tournament plays to its end without owner, the series is
   ended, the book is deleted, the e-mail address and password hash are null, and the "account closed" mail went
   out first.
2. With a wrong password the account stays and the attempt counts in the throttle.
3. The closed username can be neither registered nor given by rename; its past games and PGN still show it.
4. An account without history (no games, no started entries or tournaments, no shared or used books) is removed
   entirely when closed, and its username can be registered again.
5. A shared book of a closing user stays usable by other users' tournaments, without owner.
6. The rankings no longer list a closed user or their setups at the next computation; their opponents' ratings
   still count the games.
7. The last admin cannot close their account, be blocked, deleted or lose the flag (`409`); an admin cannot block,
   delete or demote themselves; a configuration admin's flag cannot be removed.
8. A non-admin gets `403` on every `/api/admin/users` endpoint and sees no *Users* menu entry; in yolo mode they
   answer `404`.
9. The list finds users by username and e-mail prefix, filters by state and admin, sorts by username, registered
   and last active, pages by 50, and hides closed accounts unless filtered for them.
10. Blocking ends the user's sessions, closes their clients with `4001`, withdraws their running entries with
    "blocked", removes their entries before the start, takes their tournaments out of the queue and pauses their
    series; a correct password then gets `403` "blocked", a wrong one the usual `401`. Unblocking lets them sign
    in, their client tokens work again, and their entries do not come back.
11. A rename while the user has an unfinished entry is refused; otherwise the user signs in with the new name,
    their connected client comes back as `newname/client`, past games keep the old name, and the old name is
    refused at registration.
12. An admin changes the e-mail address (the old address gets a notice), confirms an unconfirmed account, sends a
    reset link and signs a user out everywhere.
13. An admin deletes a user: the effects of criterion 1, the "deleted by an admin" mail, `closed_by` set; the
    account appears under the `closed` filter, read-only.
14. A game that starts while a user is being closed or blocked either does not start or is ended as in the table;
    no game is left waiting for a client that is gone.
15. The UI uses only existing palette tokens (`palette.test.ts` unchanged).

## Decisions

- **Tombstones, not deletion** (ADR 0057): the row of a closed account stays with its username so that past games,
  standings and rankings keep a consistent name that nobody else can take; everything else about the person goes.
  An account without history is removed entirely.
- **Blocking is a reversible switch** on `disabled`; it changes what runs now (sessions, clients, entries) but
  keeps the account's data and does not restore what it ended.
- **Owned running tournaments play on** after a close rather than being cancelled, so that the other users' games
  are not lost; admins take them over.
- **Admins never handle passwords**: they send reset links.
- **No new colours**: the danger zone and badges use existing tokens.

## Open questions

1. **Names in past games after a close**: keep the username on past games and reserve it forever (proposed, as
   above), or replace it everywhere with a placeholder such as `closed-3f2a` (stronger erasure, but it rewrites
   games, PGNs, standings and ranking snapshots)?
2. **Running games of a closed or blocked user**: lost by abandonment at once (proposed, as a withdrawal today), or
   let the running games finish first and withdraw the entry afterwards?
3. **Rankings**: stop listing a closed user and their setups (proposed), or keep them listed as history? And a
   blocked user: still listed (proposed) or hidden while blocked?
4. **Undo**: closing is immediate and final (proposed), or a grace period (for example 14 days in which signing in
   reopens the account)?
5. **Blocked sign-in**: tell a blocked user with the correct password that the account is blocked (proposed), or
   keep F05's one `401` for everything?
6. **Admin rename**: past games keep the old name and rankings start fresh (proposed), or should a rename rewrite
   history?
7. **E-mail change by an admin**: valid at once with a notice to the old address (proposed), or only after the new
   address is confirmed by link?
