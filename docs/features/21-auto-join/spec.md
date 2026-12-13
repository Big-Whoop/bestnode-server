# F21: Auto-join

- **Status:** draft
- **Repositories:** server, client, protocol (the spec lives here, in server)
- **Builds on:** F05 (slots, open slots, invited users, one open slot per user), F09 (engines per client, limits),
  F10 (client web UI), F12 (away engines), F14 (variants). Interacts with F17 (gauntlet: auto-joined engines form
  the field) and F20 (parallel games per engine), both specified in parallel.
- **Decision record:** [ADR 0033](../../decisions/0033-auto-join-from-client-criteria.md) (proposed), which
  replaces F04's "Clients are entered from the UI, not from the client's configuration".

## Goal

BestNode is for fun: setups of engine and machine compete against each other, "like cock fights without animal
cruelty" (Peter, 2026-12-13). Nobody wants to sit at the site and click Enter whenever a tournament opens.
Afterwards an engine's owner says once, in the client, which tournaments the engine likes (time control, variant,
MultiPV, pondering, format, size, whose tournaments), and the engine **joins matching tournaments by itself when they
start**, as long as the client is connected. A tournament owner who opens slots for anyone gets them filled without
waiting for people; a gauntlet (F17) gets its field: "my setup against everyone who comes".

## Scope

In:

- Client: per engine an optional `autoJoin` section with the criteria; editing it in the web UI.
- Protocol: the criteria per engine in `engines`.
- Server `tournament`: a tournament setting `autoJoin`; at the start, free open slots and empty invited-user slots
  are filled with matching connected engines; the candidates are shown while the tournament is registering;
  auto-joined entries are marked.
- API, stream and web UI for all of that.

Not in:

- **A scheduled start** ("starts Friday 20:00"): a tournament still starts when its owner presses Start. A
  scheduled or recurring start is its own feature (open question 6).
- **A ranking of users and setups** (Peter, 2026-12-13): its own feature, which will count auto-joined games like
  every other game.
- Joining a tournament that is already running: pairings are made at the start (F04) and stay.
- Criteria for opening books, adjudication and tablebases: they do not cost the machine anything; an engine that
  joins plays whatever the tournament uses.
- Server-side criteria entered on the website: the criteria live with the engine, in the client, where its owner
  already configures it (Peter's idea). A switch on the website to pause all auto-joins of a user is left for later.
- Several auto-joined engines of one user in one tournament: the F05 rule "one open slot per user" holds; more
  engines still go through Ask (F05).

## Behaviour

### Client configuration

```yaml
bestnode:
  engines:
    - name: stockfish-17
      command: /usr/games/stockfish
      options:
        Hash: 256
        Threads: 1
      autoJoin:               # new; missing or enabled: false means the engine never joins by itself
        enabled: true
        variants: [standard, chess960]   # default: every variant the engine can play
        minSecondsPerSide: 30            # estimated time per side, base + 40 × increment; default: no minimum
        maxSecondsPerSide: 600           # default: no maximum
        maxMultiPv: 4                    # default: whatever the engine supports
        ponder: any                      # any | on | off; default any
        formats: [round-robin, gauntlet] # default: all formats
        maxGames: 200                    # games of this engine in one tournament; default: no limit
        maxTournaments: 1                # running auto-joined tournaments at once, per server; default 1
        owners: []                       # only tournaments of these users; default: anyone's
```

- Auto-join is **opt-in per engine**: an engine without the section, or with `enabled: false`, behaves as today.
- **Time control** is one range on the estimated time per side, `base + 40 × increment` (the same "average game"
  as F12's tolerance budget): 1+0 is 60 s, 3+2 is 260 s, 60+0.6 is 84 s. One number is what the machine cares
  about; two ranges for base and increment would exclude 3+2 when one wants "blitz" (open question 4).
- `maxMultiPv` and `ponder` narrow what the capability check of F04/ADR 0012 allows anyway: an engine whose
  `MultiPV` max is 1 never joins a MultiPV 3 tournament, whatever its criteria say.
- `variants` can only name variants the engine can play (F14: Chess960 needs `UCI_Chess960`); listing `chess960`
  for an engine without the option is refused at startup and in the web UI.
- `maxGames` counts the games this engine would play in the tournament, with every slot filled (see "Matching").
- `maxTournaments` counts the running tournaments the engine joined **by auto-join** on that server;
  entries made by hand do not count. A client connected to two servers (F10) sends the same criteria to each, and
  each server counts its own.
- `owners` holds usernames (F05). Empty means anyone's tournaments.
- How many games the engine plays at once is not a criterion here: F09's limits and F20's `parallel` decide that, in
  every tournament alike.
- A value out of range stops the client at startup naming the property; a save in the web UI with one is refused
  with 400 (F10). Ranges: seconds 1 to 86 400 with min ≤ max, `maxMultiPv` 1 to 8, `maxGames` 1 to 100 000,
  `maxTournaments` 1 to 16, `owners` at most 32 names.

### Client web UI

- **Engines page, engine form:** a section "Auto-join" with a switch "Join matching tournaments by itself" and, when
  on, the criteria as fields: variants (check boxes, Chess960 disabled with a hint when the engine lacks
  `UCI_Chess960`), "Time per side" from/to in minutes and seconds with examples under it ("1+0 = 1:00, 3+2 = 4:20,
  10+0.1 = 10:04"), "MultiPV up to", "Pondering" (any / only with / only without), formats, "At most … games per
  tournament", "At most … tournaments at once", "Only tournaments of" (usernames, comma separated).
- **Engines table:** a column "Auto-join" with "on" or "off".
- **Status page:** unchanged. Games of an auto-joined tournament show their tournament name as every game does
  (`assign.tournament`).
- A change applies at once: the client sends `engines` again (as F10 does for any engine change), the server
  replaces the criteria. Tournaments the engine already joined are not left, whatever the new criteria.

### Protocol

`EngineDescription` in `engines` gains one optional field, which an older server ignores:

| Field | Meaning |
|---|---|
| `autoJoin` | the engine's criteria, or missing when auto-join is off: `{variants, minSecondsPerSide, maxSecondsPerSide, maxMultiPv, ponder, formats, maxGames, maxTournaments, owners}`; a missing field inside means "any" (or 1 for `maxTournaments`) |

It is the next free minor version on `main` when this is built: 0.11 if F20 took 0.10 first, otherwise 0.10. The
server closes a client with 4004 (invalid engines) when a value is out of the ranges above or names an unknown
variant or format. No other message changes: an auto-joined engine is assigned its games like any entry.

### Tournament setting

| Setting | Values | Default |
|---|---|---|
| `autoJoin` | true, false | true for a new tournament; false for settings stored before F21 |

- The form shows it under the slots as "Fill free slots with auto-join engines at the start", with the hint "Engines
  whose owners let them join matching tournaments by themselves take the open slots still free, and invited users'
  empty slots, when you start." It is greyed out with "no open or invited slots" when there are none to fill.
- It can be changed while `registering`, like every setting.

### Matching

An engine **matches** a tournament when all of these hold:

1. It is announced by a connected client (F09, F10 `enabled`), and its `autoJoin` is on.
2. Its user (the client's owner, F05) may fill a slot of the tournament: a confirmed user, and the tournament's
   owner is in `owners` or `owners` is empty. In yolo mode every client counts as its own user.
3. The tournament's variant is in `variants`; its `base + 40 × increment` is within the time range; its MultiPV is
   at most `maxMultiPv`; its Ponder setting fits `ponder`; its format is in `formats`.
4. The capability check of F04, F14 and F20 passes (MultiPV, Ponder, `UCI_Chess960`, protocol version).
5. The engine's games in the tournament with every slot filled are at most `maxGames`: in a round robin
   (s − 1) × games per encounter × cycles for s slots in total, in a gauntlet's field the number of challenger slots
   × games per encounter × cycles (F17; before F17, double round robin counts 2 per encounter).
6. The engine is in fewer than `maxTournaments` running tournaments it joined by auto-join.
7. F09's pair rule: the tournament has no other entry of the same client whose limits could never let the two meet.

### At the start

When the owner presses Start and `autoJoin` is on, before empty slots are dropped (F05):

1. **Invited users' empty slots:** for each user slot still empty whose user has matching engines, one of them is
   drawn at random and fills the slot (open question 3).
2. **Free open slots:** the users who have a matching engine and **no entry yet** in the tournament (one open slot
   per user, F05) are drawn in random order; each takes the next free open slot with one of their matching engines,
   drawn at random, until the open slots or the users run out (open question 2).
3. Then the start continues as today: empty slots are dropped, the start needs at least two entries (in a gauntlet
   a challenger and a field engine, F17), pairings are made in entry order, auto-joined entries last.

The draw uses a seed that is logged at INFO with every engine taken and every candidate left out, so that a
disputed draw can be checked. Auto-joined entries are entries like any other: the user may withdraw them (F04),
they play under F12's rules when away, and they are marked `auto` in the database, the API and the UI.

If the start fails (fewer than two entries, a schedule over the games limit of F17), nothing was entered: the
auto-join entries are made in the same transaction as the start.

### While registering: the candidates

The tournament page shows, while `registering` and with `autoJoin` on, a line under the slots: "Auto-join: 7 engines
of 5 users match now. Up to 4 free open slots and 1 invited slot are filled from them when the tournament starts."
A "Show" link opens the list: user, engine (`id name`), client. The list is only a preview: who is connected and who
matches can change until the start.

- `GET /api/tournaments/{id}` carries `autoJoinCandidates: [{user, client, engine, idName}]` while registering.
- The tournament stream sends `candidates` with the same list whenever it changes: a client connects or
  disconnects, sends new `engines`, or the settings or slots change. It is computed in memory from the connected
  clients; nothing about candidates is stored.

### Server web UI

- **Entries list:** an auto-joined entry shows a small "auto" badge in the palette's muted text colour (no new
  colour), with the tooltip "Joined by itself at the start: its owner lets it join matching tournaments."
- **Tournament list:** a registering tournament with `autoJoin` on and free slots shows "auto-join" in its settings
  line.
- **Settings line** of the tournament page: "Auto-join on" or "Auto-join off".

### Storage

- `tournament_entry.auto` (boolean, default false), in a new Flyway migration.
- `autoJoin` in the settings JSON; old settings read as false.
- The criteria are not stored: they come with every connection and are kept with the client's other `engines` data
  in memory.

## Acceptance criteria

1. A client with an engine without `autoJoin`, or with `enabled: false`, never has an entry it did not get by hand.
2. Criteria out of range stop the client at startup naming the property, and are refused with 400 in the client web
   UI; `chess960` for an engine without `UCI_Chess960` likewise. A server receiving such criteria closes with 4004.
3. Matching, each rule tested on its own: variant, time range at the boundaries (base + 40 × increment equal to min
   and max matches, one millisecond beyond does not), `maxMultiPv`, `ponder` any/on/off, format, `maxGames` with all
   slots counted, `maxTournaments` counting only running tournaments the engine auto-joined, `owners`,
   capability check, F09's pair rule, unconfirmed users and disconnected clients excluded.
4. At the start with `autoJoin` on: free open slots are filled by distinct users with no entry yet; invited users'
   empty slots by their own matching engines; with more candidates than slots the draw is random and reproducible
   from the logged seed; the remaining empty slots are then dropped as in F05.
5. At the start with `autoJoin` off, or with no candidates, the start behaves exactly as before F21.
6. A start that fails leaves no auto-joined entry behind.
7. Auto-joined entries are stored with `auto` true, shown with the badge, can be withdrawn by their user and play
   their games like any entry (one end-to-end test: two clients with auto-join, one tournament with two open slots,
   started, both games played).
8. Changing an engine's criteria in the client web UI reaches the server at once; the candidates list on the
   tournament page updates over the stream; an engine already entered stays entered.
9. Old tournament settings read with `autoJoin` false; a client speaking an older protocol has no criteria and
   never auto-joins.
10. A gauntlet (once F17 is built) with one challenger and open slots gets its field from auto-join, and the
    auto-joined engines are never challengers.
11. `verification.md` has screenshots: the client's auto-join section (light and dark), the candidates line and list
    on the tournament page, the entries with "auto" badges after the start.

## Decisions

- **Criteria in the client** (Peter, 2026-12-13): the engine's owner configures what the engine plays where the
  engine is configured; the server only matches. ADR 0033.
- **Joining happens at the start**, not when a tournament opens: an open slot then stays free for people who enter
  by hand until the start, and an engine does not sit in a tournament that may never start (open question 1).
- **Opt-in on both sides**: the engine's owner turns it on per engine, the tournament owner per tournament.
- **The F05 rules stay**: one open slot per user, invited slots only for their user, the capability check for every
  entry, at most `max-entrants` entries.
- **No new message**: the criteria ride in `engines`, and an auto-joined engine learns of its tournament from its
  games' `assign`, as every engine does.

## Open questions

Answered by Peter before the spec is approved; empty when approved.

1. **When do engines join?** (a) at the start, filling what is still free (recommended: hand entries keep priority,
   no engine waits in a tournament that never starts, the owner sees the candidates beforehand); (b) at once while
   registering, as soon as a matching tournament exists or a matching engine connects (the field is visible
   earlier, but bots take the open slots before people can).
2. **Who gets the slots when more engines match than slots are free?** (a) users drawn at random, then one of their
   engines at random (recommended: fair between users, which is what a ranking of users needs); (b) first
   connected; (c) the users who played least recently first.
3. **Fill invited users' empty slots too?** Recommended yes: the owner invited that user, so their auto-join engine
   is welcome; otherwise the slot is dropped at the start.
4. **Time control criterion:** (a) one range on base + 40 × increment (recommended, simple); (b) separate ranges for
   base and increment.
5. **Defaults:** `autoJoin` on for new tournaments (recommended, since open slots are meant to be filled), and off per
   engine until its owner turns it on (recommended).
6. **Scheduled start:** Peter's words were "when a matching tournament starts". With a manual start the owner still
   has to be there. Recommended: a separate small feature for a start time (and later recurring tournaments, such as
   "every evening at 20:00, 3+2, open slots for anyone"), so that auto-join can be built and tried first.
7. **`owners` filter in the client** (only tournaments of my friends): keep it (recommended, small) or drop it.
