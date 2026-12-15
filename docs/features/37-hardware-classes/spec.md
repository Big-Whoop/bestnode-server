# F37: Hardware classes

- **Status:** approved
- **Repositories:** server (the spec lives here), protocol (next free minor, 0.17 if F35 takes 0.16: the caps in
  `assign`, the values set in `ready`, an auto-join criterion), client (sets `Threads` and `Hash` within the caps,
  the criterion on the Play tab).
- **Builds on:** F04 (capability checks), F05 (site settings), F18 (rankings per variant), F20 (`Threads` and `Hash`
  reported per engine, one process per game, machine load), F21/F22 (auto-join criteria, hard limits, measured
  footprints, ADR 0035), F23 (display names).

## Goal

In BestNode the setup competes, engine and machine together, and the open class stays the heart of it: whoever brings
the fastest machine wins (Peter, 2026-12-13). But "whose engine plays best on four threads?" is a contest of its own,
the one TCEC and CCRL run with fixed hardware. Afterwards an admin defines **hardware classes** such as "1 thread" or
"4 threads, 1 GB hash", a tournament owner picks one, and every engine in that tournament plays with at most that
many search threads and that much hash: a "4-thread league". The client lowers `Threads` and `Hash` for those games
by itself, so the same engine can play the open class tonight and the 4-thread league tomorrow without being
configured twice. Each class has its own ranking.

## Scope

In:

- **Hardware classes** on *Site settings* (admins): a key, a name, the most search threads and the most hash per
  engine; three are created on an empty database.
- A tournament setting `hardwareClass`: one class, or none for the open class (today's behaviour).
- Protocol: `assign` carries the caps; `ready` reports the `Threads` and `Hash` the client actually set.
- Client: sets `Threads` and `Hash` to the smaller of its configured value (or the engine's default) and the cap for
  each game process; refuses a game it cannot play within the caps.
- Capability check on entry and at the start, cost of a capped game in F22's limits, the values per game on the game
  page and in the PGN.
- Auto-join criterion: the fewest threads an engine is willing to play with.
- Rankings (F18 part 2) per variant **and** class.

Not in:

- **The tournament form.** It will be designed again as a whole once the specs of the open tournament settings stand
  (Peter, 2026-12-14). Here only the setting, API and behaviour.
- **Machine classes** ("laptops only", "at most 8 cores in the machine"): the client knows its processor count, but a
  machine class says nothing about how much of it an engine uses. The per-engine caps are what levels the field. See
  open question 4.
- **Speed normalisation** (nodes per second scaled to a reference machine): a class caps resources, not the speed of
  a core; a fast core still wins. F35's fixed nodes is the tool for equal speed.
- **GPUs**: Lc0 and similar engines are capped in CPU threads and hash like every engine; their backend and GPU are
  not part of a class (open question 5).
- Checking that the client tells the truth (as in F09 and F20): the server trusts what `ready` reports and shows it.
- Classes chosen per entry, or different caps for the two sides: a class is the tournament's.

## Behaviour

### Classes

A **hardware class** has:

| Field | Values |
|---|---|
| `key` | 1 to 32 characters `a-z0-9-`, unique, never changed (it is stored with tournaments and ratings) |
| `name` | 1 to 40 characters, shown everywhere |
| `maxThreads` | 1 to 1024: the most `Threads` per engine process |
| `maxHashMb` | 1 to 16 TB in MB, or none: the most `Hash` per engine process |

On an empty database the server creates `1-thread` "1 thread" (1, 256 MB), `4-threads` "4 threads" (4, 1 024 MB)
and `8-threads` "8 threads" (8, 4 096 MB). The **open class** is no class: the key `open` is reserved for it in the
API and in the rankings.

Admins list, add, rename and change classes on *Site settings* under *Hardware classes*. A class used by a tournament
that has not finished cannot be changed in its caps or removed (409 "used by Friday league"); a finished
tournament keeps the caps it played with (copied into its settings at the start), so a later change does not rewrite
history. The name can always be changed.

`GET /api/hardware-classes` (everyone), `PUT /api/hardware-classes/{key}` and `DELETE …` (admins).

### Tournament setting

`hardwareClass`: a class key, or absent for the open class (default). At the start the class's caps are copied into
the settings as `hardware: {class, name, maxThreads, maxHashMb}`, which is what every game of the tournament uses.
The settings line reads "4 threads · 1 GB hash"; the tournament list shows the class name as a small label (muted
text, an existing palette name).

### What an engine needs

An engine can play in a class when, from its `engines` description (F20, F22):

- **threads:** it has a `Threads` spin option whose `min` ≤ `maxThreads`, or it has none and its measured footprint
  uses at most `maxThreads` threads (a single-threaded engine);
- **hash:** it has a `Hash` spin option whose `min` ≤ `maxHashMb`, or it has none (its memory is then not capped by
  the class, only by its client's limits), or the class has no hash cap;
- its client speaks the protocol minor of this feature.

The check runs where F04's capability checks run: when an entry is made, for auto-join candidates at the start, and
again at the start for every entry. Refusals name the reason: "Komodo cannot be limited to 4 threads (no Threads
option)", "this client is too old for hardware classes; update it".

### Games

`assign` gains `maxThreads` and `maxHashMb` (absent in the open class). For that game process the client sets

- `Threads` = min(configured `Threads`, or the engine's default, `maxThreads`),
- `Hash` = min(configured `Hash`, or the engine's default, `maxHashMb`),

and leaves every other option as configured. An engine configured with fewer threads than the cap keeps its fewer
threads: the cap is a maximum, not a prescription (open question 1). With pondering the engine's threads search on
the opponent's time too, as today; F22 counts them twice.

If the client cannot keep a cap (no `Threads` option and a footprint above it, which the server already refuses), it
answers the assign with F09's refusal and the game is not started.

`ready` gains `threads` and `hashMb`: what the client set (absent for an option the engine does not have). The server
stores them per side with the game (two smallint/int columns per side, null for older games), shows them in the
player bar's tooltip next to F20's load ("4 threads · 1 024 MB hash · ×2"), and writes PGN tags `[WhiteThreads "4"]`,
`[WhiteHash "1024"]` and the same for Black in every game where they are known.

### Cost in the client's limits

F22's cost of a game uses the engine's measured footprint. In a class the server estimates the capped footprint:

- threads: min(footprint threads, `maxThreads`) when the engine has a `Threads` option, else the footprint;
- memory: footprint memory − max(0, configured hash − `maxHashMb`), at least 1 MB.

So a 16-thread setup that would take a whole machine in the open class fits four times into a 16-thread client in the
4-thread league. The client applies the same formula in its own check (F22) so that both agree.

### Auto-join

`AutoJoin` gains `minThreads` (1 to 1024, or absent): the engine joins a tournament only if its class lets it use at
least that many threads; the open class always passes. Absent means "any class", so an engine already set up for
auto-join joins capped tournaments too (open question 2). The client's Play tab (F22) shows it per engine as "Hardware
classes: any / at least N threads / open class only" (the last stored as 1024).

### Rankings

F18 part 2 ranks setups per variant. With this feature the list is per variant **and** class: "Standard · open",
"Standard · 4 threads", and so on. A rated game counts in the list of its tournament's class; the open list stays the
default on *Rankings*, the classes are tabs next to it. A setup is the same setup in every class (same engine on the
same machine); its page shows one rating line per class.

Tournaments of a class that was removed later keep their games in the class's list until the 180-day window drops
them; the list keeps the last name.

### API summary

- `TournamentSettings.hardwareClass` (request), `TournamentView.settings.hardware` (the copied caps).
- `TournamentSummary.hardwareClass` `{key, name}` for the list.
- `GameView.white/black.threads`, `.hashMb`.
- `GET /api/rankings?variant=…&class=…` (`class` defaults to `open`).
- Protocol: `Assign.maxThreads`, `Assign.maxHashMb`, `Ready.threads`, `Ready.hashMb`, `AutoJoin.minThreads`. Older
  clients are not assigned capped games and are refused as entries in capped tournaments; their engines still play
  in the open class.

## Acceptance criteria

1. Classes: an empty database has the three defaults; admins add, rename and change classes, others get 403; a class
   used by an unfinished tournament cannot change its caps or be removed (409); the key `open` is refused.
2. Settings: `hardwareClass` with an unknown key is refused with 400 naming the field; the start copies the caps into
   the settings, and changing the class afterwards leaves the tournament's caps as they were.
3. Capability: an engine with `Threads` min 1 enters a 4-thread class; one without `Threads` and a footprint of 8
   threads is refused with the reason; an engine without `Hash` enters a class with a hash cap; a client of an older
   minor is refused with "update it".
4. Client (unit tests with a fake engine): with `maxThreads` 4 and configured `Threads` 16 the `setoption` line sets 4;
   with configured 2 it sets 2; `Hash` likewise; the `ready` reports what was set; the open class sets the configured
   values as before.
5. Limits: a capped game costs min(footprint, cap) threads and the reduced memory, on the server and in the client
   (same table of cases in both tests).
6. Games: `threads` and `hashMb` from `ready` are stored, shown in the tooltip, written as PGN tags; games without
   them write no tags.
7. Auto-join: `minThreads` 8 does not join a 4-thread tournament and joins an open one; absent joins both.
8. Rankings: a rated game of a 4-thread tournament counts in "4 threads", not in "open"; the rankings API filters by
   class.
9. Screenshots (light, dark) of the classes card, the settings line, the tooltip and the rankings tabs in
   `verification.md`.
10. By hand: Stockfish configured with 16 threads plays a game in the 4-thread class and its `setoption` log line
    shows 4; described in `verification.md`.
11. `./gradlew build` is green in both repositories, ArchUnit rules unchanged or added to, no test disabled.

## Decisions

- **Classes are named and defined by admins, not free caps per tournament** (ADR 0055): a ranking per class needs the
  same caps under the same name, and "the 4-thread league" is a thing people talk about only if it means one thing.
- **The client lowers the options per game** instead of the owner configuring a second engine: one process per game
  already exists (F20), so the cap is one more option set at the start of that process, like `MultiPV` and `Ponder`.
- **Caps are maxima.** Whoever plays with fewer threads than allowed may do so; an equal-thread league would refuse
  weaker setups that the vision wants to see.
- **Trust and transparency instead of control**: the client reports what it set, the game shows it; F09 and F20 made
  the same choice for the machine load.

## Open questions

Peter answered them on 2026-12-15: every recommendation below is taken, and the build follows it.

1. **Maximum or exact.** Recommendation: the caps are maxima (fewer threads allowed). Alternative: a class option
   "exactly", which sets `Threads` to the cap even for an engine configured lower, and refuses machines that cannot
   give it.
2. **Auto-join default.** Recommendation: an engine without `minThreads` joins capped tournaments too, so leagues
   fill. Alternative: open class only unless its owner says otherwise.
3. **Default classes.** Recommendation: 1 thread / 256 MB, 4 threads / 1 GB, 8 threads / 4 GB. Should a "2 threads, 512
   MB" class be shipped as well?
4. **Machine classes.** Recommendation: not now; per-engine caps level what an engine uses, and the machine is the
   point of the open class.
5. **GPU engines.** Recommendation: capped in CPU threads and hash only, with a note on the class that GPUs are not
   limited; a later "CPU only" flag per class could refuse engines that report a GPU backend.
6. **Rankings per class.** Recommendation: one list per variant and class, open as the default tab. Alternative: one
   list for all, which mixes 1-thread and 64-thread results of the same setup.
