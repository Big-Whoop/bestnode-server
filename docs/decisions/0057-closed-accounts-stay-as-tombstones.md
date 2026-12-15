# 0057: Closed accounts stay as tombstones; their usernames are never reused

- **Status:** proposed (F42)
- **Date:** 2026-12-15
- **Decided by:** Peter, with the approval of the F42 spec
- **Changes:** F05, "deleting one's account" (left for later)

## Context

Peter (2026-12-15): users must be able to close their own account, and admins must be able to list, delete, block
and edit users. Games, PGNs, standings, entries and rankings name a player as text, `username/client/engine`
(F05, F23), and the rankings key setups by that text (F18). Deleting the `app_user` row would free the username,
and a newcomer with the same name would inherit the history in the rankings and on every past game.

## Decision

- Closing (by the user) and deleting (by an admin) keep the `app_user` row as a tombstone: `closed_at`, the username,
  the id. The e-mail address and the password hash are set to null; sessions, mail tokens, clients and their tokens,
  device authorizations and private unused books are deleted.
- The username stays on past games and is never given to anyone else. A name an admin renames away from is kept in
  `retired_username` for the same reason.
- An account without history (no game, no started entry or tournament, no shared or used book) is removed
  entirely, and its name is free again.
- Blocking is the reversible `disabled` switch of F05, with who, when and a note.

## Consequences

- The username of a closed account remains public on its past games; the person's e-mail address and every secret
  are gone. Replacing the name on past games is not done (F42 open question 1).
- Foreign keys with `on delete cascade` to `app_user` (books, series) do not fire for closed accounts; F42 handles
  books and series itself.
