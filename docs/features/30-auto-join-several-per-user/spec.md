# F30: Auto-join fills open slots with several engines per user

- **Status:** draft
- **Repositories:** server (the client and the protocol do not change)
- **Builds on:** F05 (slots, open slots, Ask), F21 (auto-join at the start), F22 (pick mode, hard limits,
  reservations).
- **Decision record:** [ADR 0048](../../decisions/0048-auto-join-shares-open-slots-evenly.md), which replaces
  F21's "one open slot per user" for auto-join.

## Goal

When a tournament starts with more free open slots than users whose engines want to join, the slots no longer stay
empty: auto-join shares them evenly among those users, as far as their engines and machines allow. With 10 free open
slots and 3 users online, one user gets 4 slots and the other two 3 each (Peter, 2026-12-14). This matters most
now, while few users are online.

## Scope

In:

- At the start, auto-join may give a user more than one open slot; the free open slots are shared evenly.
- Each further engine of a user is checked like the first: criteria, capability check, the client's hard limits and
  auto-join share, reservations (F21, F22).

Not in:

- **Entering by hand** stays as in F05: a user takes at most one open slot with Enter, further engines go through
  Ask and the owner's Accept. Only the draw at the start changes.
- **Joining after the start:** a user who comes online after the start does not join (F21). Users who come online
  before the start are in the draw, since the draw happens at the start.
- **Invited users' slots** stay as in F21: each empty user slot is filled with an engine of its user.
- A limit per user or per tournament on auto-joined engines (see open questions).

## Behaviour

### At the start

Step 2 of F21's "At the start" changes; steps 1 and 3 stay.

1. **Invited users' empty slots:** unchanged.
2. **Free open slots, in turns.** The users with a matching engine are put in one random order with the logged
   seed. Then, as long as a free open slot is left, the next slot goes to the user who has **the fewest entries in
   the tournament** among the users who still have a matching engine that fits; among equal users the first in
   the random order. That user's engine is picked as in F21 and F22 (below). A user whose remaining engines do
   not fit is skipped, never waited for.
3. Unchanged: empty slots are dropped, pairings are made, auto-joined entries last.

"Entries in the tournament" counts every active entry of the user: those made by hand, those accepted from Ask,
those filled in step 1, and those drawn so far in step 2. A user who entered two engines by hand therefore gets
open slots only once the others have two as well.

Example: 10 free open slots, users A, B and C with enough engines, no entries yet, random order B, A, C. The turns
give B, A, C, B, A, C, B, A, C, B: B gets 4, A and C 3 each.

### Which engine of a user

- An engine (client and engine) enters a tournament at most once, as today.
- When a user has several clients with a fitting engine, the slot goes to the client with **the fewest entries in
  the tournament**, among equal ones at random (seeded). So a user's machines share the slots, as their users do.
- On that client its pick mode decides as in F22: the first that fits in its order, round robin, or at random.
- "Fits" includes the engines drawn before in the same start: their reservations count against the client's hard
  limits and auto-join share (F22), so a client never gets more engines than it can carry.

### Logging and UI

- The INFO line of the draw lists, per user, the engines taken in the order of the turns, next to the seed.
- The candidates line on the tournament page keeps its text ("Up to 10 free open slots are filled from them when
  the tournament starts."); it was already correct for several engines per user. No new colour, no new element.
- The client shows nothing new: each auto-joined engine gets its `assign` with `autoJoined` as today.

### Storage and protocol

No change. Auto-joined entries are stored with `auto` true (F21).

## Acceptance criteria

1. 10 free open slots, 3 users each with at least 4 fitting engines, no other entries: the start enters 10 engines,
   4 of one user and 3 of each of the others; which user gets 4 follows the seed.
2. A user with only 1 fitting engine gets 1 slot; the rest is shared evenly among the others (10 slots, users with
   1, 9 and 9 engines: 1, 5 and 4 in some order by the seed).
3. Entries made by hand count: with A holding 2 hand entries and B and C none, 4 free open slots go to B and C
   until both have 2, then evenly to all three.
4. A client's hard limits, auto-join share and reservations hold across all engines drawn in one start: a client
   that can carry two auto-joined games gets at most two engines, and the slot goes on to the next user.
5. A user with two clients gets slots on both before either gets a second (when both have fitting engines).
6. No engine enters twice; the pick mode of each client (first, round robin, random) decides among its engines as
   in F22.
7. The draw is reproducible from the logged seed (same candidates and seed give the same entries).
8. Entering by hand is unchanged: a user with an open slot still gets Ask, not Enter, for a second engine.
9. Every F21 and F22 test that does not assume one open slot per user still passes; the tests that do are changed
   to this rule.
10. `verification.md` has a screenshot of a started tournament's entries with several "auto" entries of one user.

## Decisions

- **Evenly by entries, not by engines:** each user counts with all their entries, so that a user who already
  brought engines by hand does not get more on top before the others caught up.
- **Only auto-join changes**, not Enter: the draw at the start can share slots fairly because it sees everyone at
  once; first come first served by hand could not.
- **No protocol change:** the server already gets every engine's criteria and footprint and already checks the
  limits per client across several seats (F22).

## Open questions

1. **Do entries made by hand count when sharing?** Recommendation: yes, every entry of the user in the tournament
   counts (as above). Alternative: only the open slots drawn at the start count, so everyone gets the same number of
   auto-joined engines regardless of what they entered by hand.
2. **Who gets the extra slot when it does not divide evenly (the 4 in 4/3/3)?** Recommendation: the seeded random
   order. Alternatives: the user with the most matching engines, or the user who connected first.
3. **Which client of a user with several machines?** Recommendation: the one with the fewest entries in the
   tournament, ties at random, so that the machines share the load. Alternative: one client at random for each
   slot, as F21 picks today.
4. **Should entering by hand also allow several open slots per user?** Recommendation: no, keep F05 (Enter once,
   then Ask), because by hand it is first come first served and one user could take every slot.
5. **A cap per user?** Recommendation: none for now; the share is the cap, and the tournament owner sets how many
   open slots there are. An optional tournament setting "at most N auto-joined engines per user" can follow if a
   tournament ever fills with one user's engines.
6. **Engines of the same user meeting each other** (and the same client playing both sides): allowed as today for
   Ask entries, within the client's limits. Recommendation: allowed, no special handling.
