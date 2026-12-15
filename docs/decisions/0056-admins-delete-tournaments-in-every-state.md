# 0056: Owners delete tournaments before the start, admins in every state

- **Status:** accepted
- **Date:** 2026-12-15
- **Decided by:** Peter (2026-12-15: "Users must be able to delete tournaments they own and haven't started. Admins
  must be able to delete tournaments in every state.")
- **Changes:** F04, "delete only while `registering`"

## Context

F04 allows a delete only while a tournament is registering, so a finished or cancelled tournament, a test run or
a tournament that went wrong while running stays on the site for good. A tournament that F34 cancelled before its
start could not be deleted by its owner either.

## Decision

- The owner (and an admin) deletes a tournament that has not started: registering, queued (F33) or cancelled
  before its start (F34). Once it has started, only an admin deletes it, running, finished or cancelled.
- A delete removes the tournament with its entries, requests, fillers, pairings and stored games (with their moves)
  in one transaction. Nothing is kept, no soft delete.
- The running games of a deleted tournament are stopped at once like those of a cancelled one; their end is
  stored nowhere, and their clients are free for other games.
- The rankings (F18) leave the deleted games out from their next computation (within a minute); the daily snapshots
  of earlier days stay as they were. A series (F34) keeps the due time as opened, so a deleted occurrence is not
  opened again, and lists it without a tournament. The owner's queue (F33) moves on as after a cancel.
- The web UI asks for confirmation and says how many games go with it.

## Consequences

- An admin can take away results that rankings and users have seen; there is no undo. Deleting is for mistakes and
  tests, cancelling remains the way to end a tournament early and keep what was played.
- Game links and PGNs of a deleted tournament answer 404.
