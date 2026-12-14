# 0048: Free open slots are shared evenly among users, fillers before auto-join

- **Status:** accepted (F30 spec merged 2026-12-14)
- **Date:** 2026-12-14
- **Decided by:** Peter (merging the F30 spec)
- **Replaces:** in ADR 0033, "one open slot per user" for the draw at the start; adds fillers to F05's Enter and Ask

## Context

F05 allows one open slot per user, and F21 kept that rule for auto-join. With few users online, a tournament with
many open slots then starts with most of them empty: 10 open slots and 3 users online give 3 entries. Peter
(2026-12-14): the slots should be shared, 4/3/3, as far as the users' machines allow, and a user who already has an
entry can offer further engines as fillers, which go before auto-join.

## Decision

- A user with an entry in a tournament with open slots can add further engines as **fillers**. A filler takes no
  slot while registering.
- At the start, after invited users' slots, the free open slots go in turns first among the fillers' users, then
  among the users with matching auto-join engines: each turn to the user with the fewest entries in the tournament
  who still has an engine that fits; ties in a random order drawn with the logged seed.
- Every engine is checked as before: capabilities, hard limits, reservations, and for auto-join the criteria and the
  auto-join share, counting the engines taken earlier in the same start.
- Fillers left over are dropped at the start. Ask stays for tournaments without open slots.

## Consequences

- Tournaments fill even while few users are online; a user may have several entries from open slots in one
  tournament, and they may meet each other.
- One user alone with many engines can fill all open slots of a tournament nobody else wants. The tournament owner
  limits that through the number of open slots; there is no cap per user.
- No protocol change: the server already knows every engine's criteria and footprint.
