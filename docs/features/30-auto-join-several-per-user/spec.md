# F30: Several engines per user in open slots: fillers and auto-join

- **Status:** draft
- **Repositories:** server (the client and the protocol do not change)
- **Builds on:** F05 (slots, open slots, Ask), F21 (auto-join at the start), F22 (pick mode, hard limits,
  reservations).
- **Decision record:** [ADR 0048](../../decisions/0048-auto-join-shares-open-slots-evenly.md), which replaces
  F21's "one open slot per user" for auto-join and adds fillers to F05.

## Goal

When a tournament starts with more free open slots than users who want them, the slots no longer stay empty: they
are shared evenly among those users, as far as their engines and machines allow. With 10 free open slots and 3 users
online, one user gets 4 slots and the other two 3 each (Peter, 2026-12-14). A user can also offer further engines
by hand as **fillers**, which get the free open slots at the start before auto-join does. This matters most now,
while few users are online.

## Scope

In:

- **Fillers:** a user who already has an entry in a tournament with open slots gets **Join as filler** instead of
  Enter for their further engines. Fillers wait until the start and then fill the free open slots, before auto-join.
- **Auto-join** at the start may give a user more than one open slot.
- Both share the free open slots evenly by user; each further engine is checked like the first: capability check,
  the client's hard limits and auto-join share where it applies, reservations (F21, F22).

Not in:

- **Joining after the start:** a user who comes online after the start does not join (F21). Users who come online
  before the start are in the draw, since the draw happens at the start.
- **Invited users' slots** stay as in F21: each empty user slot is filled with an engine of its user.
- **Ask** stays for a tournament without open slots (only invited users and the owner's engines): there a further
  engine still needs the owner's Accept (F05).
- A cap per user on fillers or auto-joined engines (Peter, 2026-12-14: no).

## Behaviour

### Join as filler

- On the tournament page, while `registering`, the signed-in user's own engines show:
  - **Enter** as today when the user has no entry yet and an open slot is free, or for an empty user slot of theirs;
  - **Join as filler** when the user already has an entry and the tournament has open slots (free or not);
  - **Ask** as today when the user already has an entry and the tournament has no open slots.
- A filler takes no slot while registering: the open slots stay free for users who enter by hand, first come first
  served. The tournament page lists the fillers under the slots ("Fillers: fill free open slots at the start, before
  auto-join"), with user and engine; the user can take back their own filler.
- The capability check and the client's admission (F22 reservations, without the auto-join share) run when the
  filler is added and again at the start; a filler whose client is not connected at the start, or which no longer
  fits, is left out and logged.
- API: `POST /api/tournaments/{id}/fillers` with `{client, engine}`, `DELETE /api/tournaments/{id}/fillers/{entrant}`;
  `GET /api/tournaments/{id}` carries `fillers: [{user, client, engine, name}]` while registering. The tournament
  stream sends `fillers` when the list changes.
- Fillers that get no slot are dropped at the start, as open requests are (F05).
- Storage: a table `tournament_filler` (tournament, client, engine, created), in a new Flyway migration; rows are
  deleted at the start. An engine that becomes an entry from a filler is an entry like any made by hand.

### At the start

When the owner presses Start, before empty slots are dropped (F05):

1. **Invited users' empty slots:** unchanged (F21).
2. **Fillers:** the free open slots go in turns among the fillers' users (below).
3. **Auto-join:** the open slots still free go in turns among the users with matching auto-join engines (below),
   only when the tournament's `autoJoin` is on.
4. Unchanged: empty slots are dropped, pairings are made in entry order, fillers after the entries made by hand,
   auto-joined entries last.

**In turns:** the users are put in one random order with the logged seed. As long as a free open slot is left, the
next slot goes to the user with **the fewest entries in the tournament** among those who still have an engine that
fits; among equal users the first in the random order. Every active entry of the user counts: made by hand, accepted
from Ask, filled in step 1, and taken so far in steps 2 and 3. A user whose remaining engines do not fit is skipped,
never waited for.

Example: 10 free open slots, users A, B and C with enough engines, no entries yet, random order B, A, C. The turns
give B, A, C, B, A, C, B, A, C, B: B gets 4, A and C 3 each.

### Which engine of a user

- An engine (client and engine) enters a tournament at most once.
- Fillers of one user are taken in the order the user added them.
- Auto-join: when a user has several clients with a matching engine, one is drawn at random, as F21 does today; on
  that client its pick mode decides (F22): the first that fits in its order, round robin, or at random.
- "Fits" includes the engines taken before in the same start: their reservations count against the client's hard
  limits, and for auto-joined engines against the auto-join share (F22), so a client never gets more engines than it
  can carry.

### Logging and UI

- The INFO line of the start lists the seed and, per user, the engines taken as fillers and by auto-join, in the
  order of the turns, and the fillers and candidates left out.
- The candidates line on the tournament page counts the fillers: "Auto-join: 7 engines of 5 users match now. Up to 4
  free open slots are filled from fillers first, then from them, when the tournament starts." Without fillers the
  text stays as in F21.
- An entry that came from a filler has no badge; auto-joined entries keep the "auto" badge (F21). Only existing
  palette names, no new colour.
- The client shows nothing new.

## Acceptance criteria

1. 10 free open slots, 3 users each with at least 4 matching auto-join engines, no other entries: the start enters
   10 engines, 4 of one user and 3 of each of the others; which user gets 4 follows the seed.
2. A user with only 1 matching engine gets 1 slot; the rest is shared evenly among the others (10 slots, users with
   1, 9 and 9 engines: 1, 5 and 4 in some order by the seed).
3. Entries made by hand count: with A holding 2 hand entries and B and C none, 4 free open slots go to B and C until
   both have 2, then in turns to all three.
4. A user with an entry sees Join as filler in a tournament with open slots, and Ask in one without; a user without
   an entry sees Enter while an open slot is free.
5. A filler takes no open slot before the start: another user can still Enter into it.
6. At the start fillers fill free open slots before auto-join: with 3 free open slots, 2 fillers of user A and
   auto-join engines of B and C, the turns give the slots first among fillers (A gets one per turn while A has the
   fewest entries), then auto-join takes what is left.
7. Fillers that get no slot, or whose client is away or no longer fits, are dropped at the start and logged; their
   table rows are gone after the start.
8. A client's hard limits, auto-join share and reservations hold across all engines taken in one start.
9. No engine enters twice; each client's pick mode decides among its auto-join engines as in F22.
10. The start is reproducible from the logged seed (same fillers, candidates and seed give the same entries).
11. Every F05, F21 and F22 test that does not assume one open slot per user still passes; the tests that do are
    changed to this rule.
12. `verification.md` has screenshots: the Join as filler button and the fillers list (light and dark), and a
    started tournament's entries with several entries of one user.

## Decisions

- **Evenly by entries** (Peter, 2026-12-14): each user counts with all their entries, so that a user who already
  brought engines by hand does not get more on top before the others caught up.
- **Extra slot by the seeded random order** (Peter, 2026-12-14).
- **Fillers before auto-join** (Peter, 2026-12-14): an engine its user offered by hand for this tournament is
  preferred over one that only matches.
- **No cap per user** (Peter, 2026-12-14); the tournament owner sets the number of open slots.
- **Engines of the same user may meet** (Peter, 2026-12-14), within the client's limits.
- **No protocol change:** the server already gets every engine's criteria and footprint and already checks the
  limits per client across several seats (F22).

## Open questions

None. Peter answered them on 2026-12-14:

1. ~~Do entries made by hand count when sharing?~~ **Yes**, every entry of the user.
2. ~~Who gets the extra slot?~~ **Random**, by the seeded order.
3. ~~Which client of a user with several machines?~~ **Don't bother**: one at random, as F21 does.
4. ~~Several open slots by hand?~~ **Join as filler**: the button changes to Join as filler, fillers go before
   auto-join.
5. ~~A cap per user?~~ **No.**
6. ~~Engines of the same user meeting?~~ **Allowed.**
