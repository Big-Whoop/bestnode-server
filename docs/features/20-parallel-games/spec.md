# F20: Parallel games per engine

- **Status:** draft
- **Repositories:** server, client, protocol (the spec lives here, in server)
- **Builds on:** F09 (engines per client, limits `loaded` and `busy`, ADR 0019), F10 (client web UI), F11 (round
  modes), F12 (away engines), F05 (slots). Split out of F17 (gauntlet and cycles, open question 2) on Peter's ask,
  2026-12-13.

## Goal

An engine can play several games at the same time. Its owner says in the client how many games the engine may play
at once, the tournament owner says how many games per entry the tournament allows, and the server schedules up to
the smaller of the two, within the client's limits of F09. A gauntlet with one challenger, or a round robin with
few entries and many games, then finishes several times faster on a machine with many cores. Whoever looks at a
game sees how busy each side's machine was while it was played, because parallel games cost an engine some speed.

## Why it is worth it, and what it costs

Today an entry plays one game at a time (F09: "An entry still plays at most one game at a time"). In BestNode an
entry is an engine on one machine, so a second game at the same time runs on the same CPU. Peter measured what that
costs on 2026-12-13 (Ryzen 9 9950X, 16 cores / 32 threads, Stockfish 19 with `Threads` 1, idle machine, one run of
3 positions × 10 s per step, script `nps_scaling.py`):

| Copies at once | nps per copy vs. 1 copy | slowest copy | total nps vs. 1 copy | Elo cost (rough) |
|---:|---:|---:|---:|---:|
| 2 | 98 % | 97 % | 1.95 × | ~2 |
| 4 | 96 % | 95 % | 3.9 × | ~3–4 |
| 8 | 94 % | 93 % | 7.5 × | ~5–6 |
| 16 (one per core) | 85 % | 81 % | 13.5 × | ~12–17 |
| 24 | 64 % | 54 % | 15.3 × | ~33–46 |
| 32 (one per thread) | 51 % | 48 % | 16.4 × | ~48–67 |

The Elo column is the rule of thumb of 50 to 70 Elo per halving of nps at short time controls, an estimate, not a
measurement. Up to about half the physical cores the cost is small; at one search thread per core it is noticeable;
beyond the physical cores (hyperthreading) it is large and the copies also differ from each other. The measurement
under load (other games running) is still pending; its result goes into the client's README, not into this spec.

So parallel games are a choice with a price, and the spec makes it explicit on three sides: the engine's owner
allows it, the tournament owner allows it, and the game records it.

## Scope

In:

- Client: a per-engine setting `parallel` (games at once); refusing an assignment beyond it; one engine process per
  game as since F02; a budget line in the web UI (search threads and hash against the machine), with warnings.
- Protocol: `parallel` and the configured `Threads` and `Hash` per engine in `engines`.
- Server `tournament`: a tournament setting `maxParallel` (games per entry at once); scheduling up to
  min(engine's `parallel`, tournament's `maxParallel`) games per entry, across all tournaments within the engine's
  `parallel`, and always within F09's client limits.
- Server `game`: for each side, the peak number of busy engines on its client while the game ran (the machine
  load), stored with the game, shown on the game page and written to the PGN.
- API, stream and web UI: the settings, the running game count per entry, the machine load.

Not in:

- Limits a tournament imposes on threads or hash (a hardware frame per tournament): the later hardware-limits
  feature (F09 "Not in"). Here the server only shows what the client reports.
- Checking that the client tells the truth about its settings or its machine (as in F09).
- Shared hash or one engine process serving several games: every game keeps its own process (see Decisions).
- Warm engines kept loaded between games: still unloaded at the end of every game (F09, Peter 2026-12-12).
- Running games of a round-by-round tournament ahead of the released round (open question 3).

## Behaviour

### Client configuration

```yaml
bestnode:
  engines:
    - name: stockfish-17
      enabled: true
      command: /usr/games/stockfish
      parallel: 6           # new: games of this engine at once; default 1, at least 1, at most 64
      options:
        Hash: 256
        Threads: 1
  limits:                   # F09, unchanged; every game process counts
    loaded: 8
    busy: 8
```

- `parallel` is per engine, because one engine may be cheap (Stockfish, 1 thread) and another expensive (Lc0 on the
  only GPU). Default 1, which is the behaviour of today.
- Each game of the engine is its own process with the configured options, so 6 parallel games with `Threads` 1 and
  `Hash` 256 use up to 6 search threads and 6 × 256 MB of hash (twice the threads with pondering).
- F09's limits stay the machine's frame: every game process counts as one loaded engine and, while it searches or
  ponders, one busy engine. An engine can never play more games at once than `busy` allows, whatever its `parallel`.
- A value out of range stops the client at startup naming the property; a save in the web UI with one is refused
  with 400 (F10).

### Client web UI

- **Engines page:** the engine form gets a field "Games at once" (1–64) next to the options, and the engines table a
  column with it.
- **Budget line** under the engines table and in the form, computed by the client:
  "At most 8 engines search at once (busy). Search threads: up to 8 × 1 = 8 of 16 cores / 32 threads. Hash: up to
  8 × 256 MB = 2 GB of 64 GB." Search threads at most = the smaller of `busy` × the largest `Threads` among the
  enabled engines and the sum over the enabled engines of `parallel` × `Threads`; hash the same with `Hash`. A hint
  says that pondering doubles the threads, since pondering is the tournament's choice.
- **Warnings** (yellow note, the save still works, open question 5):
  - search threads above the physical cores: "Above 16 cores the engines share cores (hyperthreading); each game
    then searches clearly slower (measured: about half the speed at 32 on 32 threads).";
  - hash above 75 % of the memory: "Up to 48 GB of hash on a machine with 64 GB.";
  - `parallel` above `busy`: "stockfish-17 may play 6 games at once, but the client lets only 1 engine search at
    once (Limits)." with a link to the limits;
  - the engine has an option `Threads` or `Hash` missing from the configuration: the budget uses the engine's
    default and says so.
- Physical cores, logical CPUs and memory are read once at startup: logical CPUs and memory from the JVM
  (`availableProcessors`, `OperatingSystemMXBean`); physical cores from `/proc/cpuinfo` on Linux (blocking file I/O
  on the virtual-thread scheduler); elsewhere the line says "cores unknown" and uses logical CPUs.
- **Status page:** each running game already shows its engine (F10); an engine with several games shows them as
  "stockfish-17 · 3 of 6 games".

### Protocol 0.10

`EngineDescription` in `engines` gains three optional fields, which an older server ignores:

| Field | Meaning |
|---|---|
| `parallel` | the engine's `parallel`; missing means 1 |
| `threads` | the `Threads` value the client sets for this engine (configured or the engine's default); missing when the engine has no `Threads` option |
| `hashMb` | the same for `Hash`, in MB |

0.10 is the next free minor version on `main` today; if another feature takes it first, this one takes the next.
The server closes a client with 4004 (invalid engines) when `parallel` is below 1 or above
`bestnode.link.max-parallel-per-engine` (default 64). `threads` and `hashMb` are information only: shown, never
enforced.

No other message changes: every game already has its own `gameId` and seats (ADR 0015), and the client already
starts one process per seat. Several `assign` messages for the same engine are now normal.

### Client: playing several games of one engine

The client's guard (F09, `Machine`) additionally counts the seats per engine: an `assign` whose engine already holds
`parallel` seats is answered with `end` ("over the engine's parallel games: 6"), which the server treats as the
engine failing, like an assignment over the limits. The server never sends one; the guard protects the machine from
a server that does not keep to the settings. A change of `parallel` in the web UI applies at once, as the limits do:
running games go on, new ones are checked against the new value.

The two seats of one game between two of the client's own engines count once per engine, as before. One engine
never plays itself (an entry is never paired with itself).

### Tournament setting

| Setting | Values | Default |
|---|---|---|
| `maxParallel` | 1 to `bestnode.tournament.max-parallel` (default 32) | 1 |

- The form shows it as "Games per engine at once" with the hint "Engines play up to this many games at the same time
  if their owner allows it. Parallel games cost an engine speed: see each game's machine load."
- 1 means today's behaviour: every entry plays one game at a time, whatever its engine allows (open question 2).
- It can be changed while `registering` and, unlike most settings, while `running`: lowering it starts no new games
  beyond the new value and stops none; raising it takes effect at the next scheduling step.
- Old settings without the field read as 1.

### Scheduling

An entry may now hold several running games. F09's rule "the game's cost fits both clients' remaining `loaded` and
`busy`" stays, and "both entries are free" becomes:

- **per tournament:** the entry's running games in this tournament < min(its engine's `parallel`, the tournament's
  `maxParallel`);
- **per engine:** the engine's running games across all tournaments < its `parallel`. An engine entered in two
  tournaments shares its `parallel` between them, tournaments in the order they started, as F09's limits are shared.

Everything else stays as in F11 and F12: replacement games first, then pending games, tournaments in the order they
started, games in playing order; an away engine's games count against its engine and tournament (they run, its
clock runs) but not against its client's limits (F12). What changes per round mode:

- **Available opponents:** an entry plays games of several rounds at once, as long as its opponents are free too.
  The greedy schedule fills an engine's slots with the earliest pending games in playing order, so it runs ahead
  of the others no more than its slots allow. This is where parallel games pay off: a gauntlet with one challenger
  and `maxParallel` 6 plays up to 6 field engines at once.
- **Round by round (F11):** only the released round's games start, as today. A round has one encounter per entry,
  so parallel games help only with 2 games per encounter (F17): both games of an encounter, same position, colours
  swapped, start together when both engines allow 2. A gauntlet with one challenger stays one game per round
  (open question 3).
- **F12, an away engine:** "nothing else left for the present engine" now means: no other open game with a present
  opponent that it could start within its slots. The away engine's games still start one at a time without it
  (its clock runs), so that a reconnecting engine does not find several clocks running at once.

The form of a round-by-round tournament with `maxParallel` > 1 shows the hint "In round by round, an engine plays
in parallel only the games of one encounter; with available opponents it plays games of several rounds."

### Machine load

For each side of a game the server keeps the **machine load**: the highest number of busy engines (F09's busy cost,
summed over all running games of that side's client, this game included) at any time while the game ran. A side
alone on its machine has load 1. It is updated whenever a game of the client starts or ends (that is when the sum
changes), stored when the game ends, and kept for interrupted and replacement games as the maximum of both parts.

- **Game page:** next to an engine's name in its player bar, a small badge "×4" in the palette's muted text colour (no new colour) when its load was above 1, with
  the tooltip "Up to 4 engines searched at once on this engine's machine while this game ran (this one included)."
  While the game runs the badge shows the current load. No badge at 1, so today's games look as before.
- **PGN:** tags `[WhiteLoad "4"]` and `[BlackLoad "1"]`, written for every game (open question 6).
- **Tournament page:** in the entries list, an entry with running games shows "3 games running" instead of
  "playing"; the crosstable and standings are unchanged.
- **Game list and API:** `whiteLoad` and `blackLoad` in `GET /api/games/{id}`, the game list and the game stream
  (`game` and `clock` events carry the current values while it runs).

The load counts busy engines, not games: two games of one engine against two other clients count 2 on its machine;
the other clients' machines are counted for their own sides. It also counts other engines of the same client, since
they share the machine just the same. It does not see other programs on the machine.

### Engines and clients in the UI

- `GET /api/clients` and the clients list: per engine its `parallel`, `threads` and `hashMb`
  ("Stockfish 17 · 1 thread · 256 MB · up to 6 games at once").
- The tournament entering list (F09) shows the same next to each engine, and, when the tournament's `maxParallel`
  is above 1 and the engine's `parallel` is 1, the note "plays one game at a time".

### Persistence

A Flyway migration (the next free version) adds to the game table `white_load` and `black_load` (smallint, null for
games from before) and nothing else: `maxParallel` lives in the tournament settings JSON, the engines' settings come
from the connected client.

### Where the code lives

Server: `link` (`parallel` in the check of `engines`), `game` (the machine load per side, PGN tags), `tournament`
(`maxParallel`, the per-engine and per-tournament counts in `schedule` instead of the `playing` set, F12's "nothing
else"), `live` and the frontend (settings, badge, entries, clients). Client: `engine` (`parallel` in
`EngineProperties`), `play` (`Machine` counts per engine; `parallel`, `threads`, `hashMb` in `Descriptions`), `ui`
(field, budget line, warnings), a reader of the machine's cores and memory at the edge.

## Acceptance criteria

1. Protocol: `engines` with and without `parallel`, `threads`, `hashMb` round-trips through JSON; 0.9 messages
   still parse and mean `parallel` 1.
2. Link: a client with `parallel` 0 or above `max-parallel-per-engine` is closed with 4004; a client without the
   field is treated as `parallel` 1.
3. Scheduling (state machine tests):
   - a gauntlet with one challenger (`parallel` 6) and six field engines on six clients, available opponents,
     `maxParallel` 6: six games run at once, never seven, and the tournament finishes;
   - the same with `maxParallel` 1, or with the challenger's `parallel` 1: one game at a time;
   - the challenger's client with `busy` 4: never more than four games, whatever `parallel` says;
   - an engine with `parallel` 4 in two tournaments with `maxParallel` 4 each: at most 4 games over both, the
     earlier tournament first;
   - round by round with 2 games per encounter and both engines at `parallel` 2: both games of an encounter run at
     once; with 1 game per encounter: one game per entry per round;
   - lowering `maxParallel` while running starts no further games beyond it and ends none;
   - an away engine (F12) with `parallel` 3: its games start without it one at a time.
4. Machine load (unit tests): one game alone gives load 1/1; a client with three running games of which one ends
   gives the remaining games load 3; a game of two own engines without pondering counts 1, with pondering 2; an
   interrupted game and its replacement keep the maximum; the values reach the PGN tags and the API.
5. Settings: `maxParallel` defaults to 1, is validated (1..max, 400 with the field otherwise), old settings read as
   1, and it can be changed while running.
6. Client: `parallel` out of range stops the client naming the property and is refused by the web UI with 400; an
   `assign` beyond the engine's `parallel` is answered with `end` (fake engine); six assignments of one engine with
   `parallel` 6 start six processes; `engines` carries `parallel`, `threads` and `hashMb` (configured value, else
   the engine's default).
7. Client UI (Vitest): the budget line for given engines, limits and machine; each warning appears exactly when its
   condition holds; "cores unknown" without `/proc/cpuinfo`.
8. Server UI (Vitest): the "×n" badge only above 1; the tournament form field and its round-by-round hint; the
   entries' "n games running"; engine details in the entering list.
9. `./gradlew build` is green in CI in both repositories, ArchUnit rules unchanged or added to, no test disabled.
10. By hand, with Stockfish on one machine: one client with Stockfish (`parallel` 6, `Threads` 1, `busy` 8) as the
    challenger of a gauntlet against six engines on two other clients, available opponents, `maxParallel` 6; the
    log shows up to six games at once, the game pages show the "×n" badges, the PGN the load tags; the same
    tournament with `maxParallel` 1 plays one game at a time. Described in `verification.md` with screenshots, the
    PGN and the log lines of the game starts, and the wall-clock times of both runs.

## Decisions

- **Two settings, the smaller wins** (ADR 0032): the engine's owner knows the machine and the engine and says how
  many games it can bear (`parallel`); the tournament owner decides whether games of the tournament may be played
  in parallel at all (`maxParallel`). Neither can push the other's engines into parallel games.
- **Default 1 on both sides,** so nothing changes for existing clients, tournaments and results until both owners
  opt in.
- **One process per game,** as since F02. Separate processes keep games independent (own hash, own clock, a crash
  ends only its game) and need no protocol for multiplexing; UCI has no notion of several games in one process.
  The price is memory: `parallel` × `Hash`.
- **F09's limits stay the machine's frame.** `parallel` says how many games one engine may play, `busy` how many
  engines may search on the machine; a game process counts in both. So the defaults of F09 (2/1) still mean one
  game at a time, and parallel play needs the owner to raise `busy` deliberately.
- **Record, don't equalise.** The server does not try to make both sides equally loaded: machines in BestNode differ
  anyway (cores, clock, GPU), and an engine owner who allows parallel games accepts the cost for their own engine.
  What the server does is make the cost visible per game (machine load), so that spectators and later analysis can
  see and filter it.
- **Threads and hash are reported, not enforced.** The server shows them; limiting them per tournament is the later
  hardware-limits feature, which can build on these fields.
- **Warnings, not refusals, in the client** for threads above the cores and hash near the memory: the owner may
  have reasons (a dedicated machine, short tests), and Peter's measurement shows a gradual cost, not a cliff.
- The feature is F20 with ADR 0032: F16 to F19 and ADRs 0028 to 0031 are taken by open or merged specs.

## Open questions

1. **Where the cap lives.** Recommended: both, the engine's `parallel` in the client and the tournament's
   `maxParallel`, the smaller wins. Alternative: only the client's `parallel` (simpler, but a tournament owner who
   wants one-game-at-a-time conditions could not get them).
2. **Default of `maxParallel`.** Recommended: 1, so parallel play is opt-in per tournament. Alternative: unlimited
   by default, so that engines whose owners allow it always play in parallel (faster tournaments without thinking
   about it, but results then depend on settings the tournament owner never saw).
3. **Round by round.** Recommended: as written, parallel games only within the released round (in practice: the two
   games of an encounter). Alternative: let an entry play ahead into the next rounds up to its slots, which breaks
   F11's promise that a round starts only when the one before is done. Whoever wants speed uses available opponents.
4. **Report `Threads` and `Hash` to the server and show them publicly.** Recommended: yes, it explains a lot about
   a result and costs nothing. Alternative: keep engine settings private to their owner.
5. **Warnings or limits in the client.** Recommended: warnings only (above the physical cores, above 75 % of the
   memory, `parallel` above `busy`). Alternative: refuse a save whose search threads exceed the logical CPUs.
6. **Machine load: what and where.** Recommended: the peak of busy engines on the side's client during the game,
   badge "×n" on the game page when above 1, PGN tags `WhiteLoad` / `BlackLoad` on every game. Alternatives: the
   number of games of the same engine only (narrower, misses other engines of the client); or the value at the
   game's start (simpler, but misses games that started later).
