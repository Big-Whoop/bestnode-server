# 0048: Auto-join shares the free open slots evenly among users

- **Status:** proposed (F30 spec)
- **Date:** 2026-12-14
- **Decided by:** Peter (merging the F30 spec)
- **Replaces:** in ADR 0033, "one open slot per user" for the draw at the start

## Context

F05 allows one open slot per user, and F21 kept that rule for auto-join. With few users online, a tournament with
many open slots then starts with most of them empty: 10 open slots and 3 users online give 3 entries. Peter
(2026-12-14): the slots should be shared, 4/3/3, as far as the users' machines allow.

## Decision

- At the start, the free open slots go in turns to the user with the fewest entries in the tournament who still has
  a matching engine that fits; ties in a random order drawn with the logged seed.
- Within a user, the client with the fewest entries in the tournament; within a client, its pick mode (F22).
- Every engine is checked as before: criteria, capabilities, hard limits, auto-join share and reservations,
  counting the engines drawn earlier in the same start.
- Entering by hand keeps F05's rule: one open slot per user, further engines through Ask.

## Consequences

- Tournaments fill even while few users are online; a user may have several auto-joined engines in one tournament,
  and they may meet each other.
- One user alone with many engines can fill all open slots of a tournament that nobody else matches. The tournament
  owner limits that through the number of open slots; a cap per user can follow.
- No protocol change: the server already knows every engine's criteria and footprint.
