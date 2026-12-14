# F22: Play tab and hard limits

- **Status:** built
- **Repositories:** client, server, protocol (the spec lives here, in server)
- **Builds on:** F09 (limits), F10 (client web UI), F20 (parallel games), F21 (auto-join).
- **Decision record:** [ADR 0035](../../decisions/0035-hard-limits-and-measured-footprints.md), which replaces the
  limits of ADR 0019 (`loaded`/`busy`) and the parallel games caps of ADR 0032 (`parallel`, `maxParallel` with `auto`).

## Goal

How many games a machine plays is set today in five places: the engine (`parallel`), the tournament form
(`maxParallel`, default `auto`), the running tournament, auto-join (`maxTournaments`) and the General tab (`loaded`,
`busy`). "Es ist unmöglich zu verstehen, wie das alles zusammenwirkt" (Peter, 2026-12-14). And `busy` counts engines,
not what they cost: one Stockfish with 1 thread and one with 8 threads count the same.

Afterwards the owner of a machine sets **three hard limits** at the top of one client tab, **Play**:

| Limit | Example | Meaning |
|---|---|---|
| Threads | 16 | search threads of all engine processes of the client together |
| Memory | 64 GB | memory of all engine processes together |
| Auto-join share | 25 % | of both limits, what games of auto-joined tournaments may use together |

Below them, per engine, only whether it may join tournaments by itself and which kind (F21's criteria), all engines at
once in a matrix. **The client measures** what one game of each engine costs (its footprint: threads and memory) by
loading each engine once when the tab is saved, and from footprints and limits works out what it may start. While the
client is connected, its configuration is **locked**; the Status tab shows the current load against the limits.

## Scope

In:

- Client: the three limits; footprint measurement; the Play tab with the limits and the engines matrix; the lock while
  connected; the load on the Status tab; the guard against assignments beyond the limits.
- Protocol 0.13: limits and footprints instead of `loaded`/`busy`/`parallel`.
- Server: scheduling by footprints within each client's limits and auto-join share; the tournament's games per
  engine at once as an optional limit, set before the start.

Removed: `loaded`, `busy` (F09), the engine's `parallel` (F20), auto-join's `maxTournaments` (F21), the tournament's
`auto` and its change while running (F20), the reconnect banner (F10). `announced` stays as a setting in the settings
file.

Not in:

- GPU memory or GPU load (Lc0 on a GPU): an engine on a GPU is measured by its CPU threads and main memory only. A GPU
  limit is a later feature.
- A preview of which registering tournaments an engine would join now.

## How the client decides what it may start

> A game starts only if its cost fits the client's remaining threads and memory. Games of tournaments an engine
> joined by itself also have to fit the remaining auto-join share. A tournament can lower the games per engine at
> once further, never raise them.

- **Footprint** of an engine = what one process of it uses: threads and memory, measured (below).
- **Cost of a game on a client** = its seats on that client: memory is the sum of their footprints; threads are the
  sum when the game ponders, and the larger of the two when it does not (the seats then take turns). A game against an
  engine on another machine has one seat here and costs that engine's footprint.
- **In use** = the sum of the costs of the running games. **Auto-join share** = share × threads and share × memory,
  rounded down to whole threads and 0.1 GB; a seat of an auto-joined entry counts against both its part of the share
  and the whole limits.
- The server schedules by this rule (it receives limits and footprints in `engines`); the client checks it again on
  every `assign` and answers one that does not fit with `end` ("over the client's limits"), as F09's guard does today.
- What is idle costs nothing: an engine process is started for a game and quits after it (F09, F10).

### Reservations: no starvation, no waiting forever

Counting only running games would starve expensive engines (cheap games fill every gap) and could leave a round of
a round-by-round tournament waiting for one game indefinitely; blocking each entry's full parallel games would leave
the machine idle. So the rule is mixed (Peter's question, 2026-12-14):

- **Each entry in a running tournament reserves the footprint of one game** on its client, whether a game of it runs
  or not (a running game of the entry uses its reservation). Reservations of auto-joined entries count against the
  auto-join share too. A reservation is bookkeeping only: idle engines are still not loaded.
- **Further games** of an entry (parallel games) come only from what is free after all reservations.
- **Admission:** an entry is accepted (by hand, by Ask, by auto-join at the start) and a tournament starts only if the
  client's reservations with it still fit its limits (and its share for auto-join). This replaces F21's
  `maxTournaments`: the machine itself says how many tournaments it can carry. An engine one game of which does not
  fit at all can never be entered.
- No deadlock: the server starts a game only when it fits on every client with a seat in it at once; it never holds
  one side while waiting for the other. With reservations and admission every entry can always start its next game,
  so every wait is bounded by the length of games already running.
- The price: an entry waiting for its next round holds its reservation unused.
- A reservation ends when the entry's last game ends or it is withdrawn. A client that is away keeps its entries'
  reservations (F12: their games run on its clock).

Example: limits 16 threads, 64 GB, 25 %. Stockfish (1 thread, 290 MB) fits 16 games at once, 4 of them auto-joined;
Obsidian (4 threads, 4.1 GB) fits 4, 1 auto-joined. With 2 Obsidian games running (8 threads, 8.2 GB), 8 Stockfish
games still fit.

## Behaviour

### Limits

```yaml
bestnode:
  limits:
    threads: 16            # empty: the physical cores (logical CPUs where unknown); 1 to the logical CPUs
    memory-gb: 64          # empty: 75 % of the memory, rounded down; 1 to the machine's memory
    auto-join-percent: 25  # empty: 50; 0 to 100 (0: auto-join never starts a game)
```

- Ranges are checked at startup (the client stops naming the property) and on save (400).
- A settings file with F09's `loaded`/`busy` is read once and ignored, with a WARN naming them; `parallel` per engine
  likewise. The web UI shows the new limits with their automatic values.

### Footprint measurement

The client measures an engine **when it is added or enabled and when its command or options change**, if its
footprint is missing, failed or stale; several one after another. Saving the Play tab measures nothing (amended
2026-12-14, Peter: first, engines whose configuration did not change need not be measured each time; then, measuring
when an engine is added or its options change is enough). An engine written into the settings file by hand stays
"not measured" until **Measure all again**; the client starts no engine by itself at start. **Measure all again** on the Play tab measures every
enabled engine anew, for changes the client cannot see (a network file the engine loads):

1. Start it with its configured options (as for a game), `uci`, `isready`, `ucinewgame`, `position startpos`.
2. `go movetime 3000` with MultiPV 1 and pondering off; wait for `bestmove`; `quit`.
3. **Threads** = the larger of the configured (or default) `Threads`, 1 without the option, and the CPU time the
   process used during the search divided by the wall time, rounded up (`ProcessHandle.Info.totalCpuDuration`).
4. **Memory** = the process's peak resident memory (`VmHWM` in `/proc/<pid>/status` on Linux), plus 10 %, rounded up
   to 10 MB. Where the peak cannot be read (not Linux), the configured `Hash` plus 64 MB, shown as "estimated".

- Blocking reads (`/proc`) run on the virtual-thread scheduler at the edge, as F20's hardware reading; the measurement
  is a `Flux` over the engines with `concatMap`, so they never run at once.
- The footprint is stored in the settings file with the engine (`footprint: {threads, memory-mb, measured-at,
  binary: <size and modification time of the command>}`), so a restart does not measure again.
- A footprint is **stale** when the engine's command, arguments, options or binary (size, modification time) changed
  since. A stale or missing footprint shows "not measured", and the engine is **not announced** to a server until it
  is measured. Saving an engine on the Engines page measures that engine if its footprint is stale or missing.
- A measurement that fails (no `bestmove` within 10 s, the engine exits) keeps the save but marks the engine "measuring
  failed: …" in red; it is not announced.
- One game whose cost alone exceeds a limit: the engine's "At once" shows 0 in red with the tooltip "One game of this
  engine does not fit the limits"; it is announced, and the server never schedules it (it never fits).

### The Play tab

The navigation becomes Status · Engines · **Play** · Servers · General, at `#/play`. Two cards and one Save.

**Card "Limits"**, header right "This machine: 16 cores / 32 threads, 64 GB":

- One sentence: "Hard limits for all engine processes of this client together. The client starts a game only if the
  engine's measured footprint still fits; games of tournaments an engine joined by itself use at most the auto-join
  share."
- Threads, Memory (GB), Auto-join share (%) with hints and "auto: …" placeholders. A value above the machine shows in
  red under the field ("More than this machine has (64 GB).") and disables Save.
- A summary that follows what is typed: "All games: up to **16 threads** and **64 GB**. Of that, auto-joined games: up
  to **4 threads** and **16 GB**."
- F20's heat notice, always shown.

**Card "Engines"**, header right "3 of 5 engines join tournaments by themselves", a short intro, the pick mode, then
the matrix.

**Pick mode**, one select above the matrix: "When several engines match one slot:"

| Choice | What the server does | Hint under the select |
|---|---|---|
| First matching, in this order (default) | takes the topmost matching engine | "Each slot goes to the topmost matching engine." |
| Round robin, in this order | takes the next matching engine below the one of this client that auto-joined last, wrapping to the top | "Each slot goes to the next matching engine after the one that joined last." |
| Random | draws one of the matching engines (F21's rule today) | "Each slot goes to a matching engine drawn at random." |

**Order:** the rows are sortable: a drag handle and ▲▼ buttons in the first column, with the position number. The order
is the order of the engines in the settings file and is used everywhere engines are listed (Engines page, Status). It
is saved with the page like every other change; a moved row is framed like a changed cell.

The matrix:

| Column | Cell | Empty means |
|---|---|---|
| Order | ⠿ handle, position, ▲▼ | |
| Engine | name, `id name` below; disabled engines greyed, "disabled: never joins" | |
| Footprint per game | "1 thread · 290 MB", tooltip with the time of the measurement; "not measured", "measuring…" (running blue) or "measuring failed" (red) | |
| At once: all · auto | how many games of this engine alone fit the limits and the auto-join share, as typed above, e.g. "16 · 4"; "–" for auto when auto-join is off | |
| Auto-join | switch | |
| Variant: Std, 960 | check boxes; 960 disabled without `UCI_Chess960` | any |
| Time per side: from, up to | `m:ss` | no limit |
| MultiPV up to | number | what the engine supports |
| Pondering | Any / With / Without | Any |
| Format: RR, Gauntlet | check boxes | any |
| Games per tournament | number | no limit |
| Only tournaments of | user names | anyone's |

- Footprint and At once are computed, not edited; they sit left of a vertical line, the auto-join columns right of it.
- The row **All engines** (first, muted background) sets an editable column for every engine: check boxes ticked /
  empty / indeterminate, text fields with the common value or "mixed", applied when the field is left. It saves
  nothing by itself.
- Changed fields and cells are framed in the accent (`ring-primary`, an existing named colour; no tint or other new shade, Peter 2026-12-14); wrong values are framed red and listed under the matrix
  ("integral-8 · Time per side up to: At least the shortest time."), and Save is disabled.
- **Save** (enabled with unsaved changes) writes limits and criteria and confirms with "✓ Saved at 21:47:45" in the
  success colour; it measures nothing (amended 2026-12-14, Peter; before, the button was "Save and measure changed
  engines"). Without engines the matrix says "No engine yet" and links to the Engines tab.
  **Measure all again** (enabled without unsaved changes) measures every enabled engine anew, one after another; the status text says "Measuring the engines one after another: obsidian-16 (4 of 4)…", the row being measured shows
  "measuring…". The tab stays readable; Save and Discard are disabled until the measurement ends.
  **Discard changes** returns everything to the saved values. Leaving with unsaved changes asks first.

![The tab, offline, light](screenshots/01-play-light.png)
![The tab, offline, dark](screenshots/02-play-dark.png)
![Editing: memory, berserk switched on, obsidian moved up, round robin, a wrong value](screenshots/03-editing-light.png)
![Editing, dark](screenshots/04b-editing-dark.png)
![Measuring after Save](screenshots/04-measuring-dark.png)

### Locked while connected

From the moment the client starts connecting until it is offline again (every phase but `OFFLINE` and `REFUSED`),
the configuration is locked:

- The Play and Engines tabs show their values with every field and button disabled, under a banner with the running
  blue outline: "**Locked while connected.** dev uses these limits and engines. Disconnect on the Servers tab to change
  them; the current load is on the Status tab."
- The client UI API refuses every change of engines, limits and criteria with 409 "Disconnect first: the
  configuration is locked while connected." Servers (add, change, remove) and connect/disconnect stay available.
- So the server always has exactly what the client measured and announced; nothing is re-sent while connected, and
  F10's reconnect banner and F21's re-sending of `engines` go away.

![Locked while connected](screenshots/05-locked-light.png)

### Status tab

The card "Engines in use" becomes **Load**, with a link "Limits" to Play:

- Threads "8 of 16", Memory "5.8 GB of 46.0 GB", each as a bar in the running blue, and below each, indented and
  smaller, "of which auto-joined" against the share ("4 of 4", "4.1 GB of 11.5 GB").
- "From the engines' measured footprints. A game starts only if its footprint still fits; auto-joined games also
  within the auto-join share."
- The games table gets a column **Footprint** per game and an "auto" badge (muted text, no new colour) after the
  tournament of an auto-joined entry.

![Status with load, light](screenshots/06-status-light.png)
![Status with load, dark](screenshots/07-status-dark.png)

### Engines page and General tab

- Engine dialog: "Games at once" and the auto-join section go; one line shows "Footprint: 1 thread · 290 MB · up to 16
  games at once · Auto-join: …" with the link "Set on the Play tab".
- General tab: the limits card goes; "This client" stays (settings file, web UI address, announced engines).

### Screen size

The client runs on a real computer, so the tab is laid out for desktop browsers (Peter, 2026-12-14): the Play tab is
wider than the other tabs (up to 96 rem) so the matrix fits at 1600 px without scrolling. Below that the matrix
scrolls sideways inside its card with the engine column fixed; there is no separate phone layout.

### Client UI API

| Method and path | Body | Answer |
|---|---|---|
| `PUT /api/play` | `{"limits": {"threads", "memoryGb", "autoJoinPercent"}, "autoJoinPick": "first"\|"round-robin"\|"random", "order": ["<engine>", …], "autoJoin": {"<engine>": <criteria>, …}}` | 200 with the settings; nothing is measured (amended 2026-12-14). A measurement's progress and result come as `settings` events (each engine's `footprint` with `state`: `measured`, `measuring`, `stale`, `failed`) |
| `POST /api/play/measure` | `{}` | 202; every enabled engine is measured again, also those with a current footprint; 409 while connected or while a measurement runs |

- All or nothing: every value is checked first (ranges above, F21's ranges, `UCI_Chess960`); one problem refuses
  everything with 400 naming the property. 409 while connected or while a measurement runs.
- `order` must name every configured engine exactly once.
- Removed: `PUT /api/limits`, `PUT /api/engines/{name}/auto-join`, `parallel` in the engine body.

### Protocol 0.13

- `Limits` becomes `{threads, memoryMb, autoJoinPercent}`; `loaded`, `busy` and `cores` are no longer sent.
- `EngineDescription` gains `footprint: {threads, memoryMb}` (required from 0.13); `parallel` goes; `threads` and
  `hashMb` stay as information. `AutoJoin` loses `maxTournaments`.
- `Assign` gains `autoJoined` (`true` for the seat of an entry that joined by itself, missing otherwise), so that the
  client's guard and Status tab count the game against the auto-join share (added while building).
- `Limits` gains `autoJoinPick`: `FIRST` (default when missing), `ROUND_ROBIN` or `RANDOM`. The order of the engines
  is the order of the list in `engines`, which the client sends in its configured order.
- The server closes a client with 4004 when a limit or footprint is out of range (threads 1 to 1024, memory 1 MB to
  16 TB, share 0 to 100).
- 0.13 is the next free minor on `main` today; if another feature takes it first, this one takes the next.
- A client older than 0.13 is refused with 4002 (incompatible version) "update the client: this server needs protocol 0.13" (open question
  6), so the server has one scheduling rule only.

### Server

- **Scheduling** (replaces F09's loaded/busy rule and F20's per-engine `parallel` rule): a game starts when, for each
  client with a seat in it, in use + the game's cost (as defined above) fits the client's threads and memory, and, for
  a seat of an auto-joined entry, auto-joined in use + its cost fits the share. Everything else stays (F11, F12, F17,
  F20: order, round modes, away engines).
- **Tournament limit:** `maxParallel` becomes optional, "Limit games per engine at once": "No limit (the engines'
  owners decide)" (default) or 1 to `bestnode.tournament.max-parallel`; set while `registering` only; the running
  tournament's select and `PUT /api/tournaments/{id}/max-parallel` go. Stored `auto` (0) reads as no limit; stored
  numbers stay. The form's hint: "Engines play as many games at once as their owners' limits allow. Set a limit to
  lower that, e.g. 1 for one game at a time."
- **Entries list:** each entry's cap "up to 4 games at once" = the smaller of the tournament limit and how many of its
  engine's games fit its client's limits (share for auto-joined entries).
- **Auto-join:** `maxTournaments` goes; an engine matches only if at least one game of it fits its client's auto-join
  share when the tournament starts (otherwise it is left out, logged with the draw).
- **Picking among one user's engines** (replaces F21's draw among a user's matching engines; F21's draw among
  *users* and one entry per user stay): if the user has several connected clients with a matching engine, one client
  is drawn at random and its seed logged; among that client's matching engines its `autoJoinPick` decides. For round
  robin the server keeps, per user and client name, the engine that auto-joined last, in memory; after a server
  restart it starts from the top (open question 10). The draw log names the mode and the pick.
- **Skip what does not fit** (Peter, 2026-12-14): in every mode, an engine whose game would break its client's limits
  or auto-join share right now (with the reservations above) is skipped, and the next engine in the mode's order that
  still fits is taken: the next one down for first matching and round robin, another draw for random. Nobody waits
  for the engine whose turn it would be. For round robin the engine taken in its turn becomes the last pick, and a
  skipped engine is owed a turn: it comes first next time (as built: the earlier wording let a skipped engine block
  the rotation for good). If no engine of the client fits, the client is left out and the draw continues
  with the user's other clients, then other users.
- **Machine load** (F20, "×n" on the game page): the peak number of games its client ran at once during the game.

## Acceptance criteria

1. Limits: defaults from the machine; ranges checked at startup and on save; values above the machine refused; old
   `loaded`/`busy`/`parallel` ignored with a WARN.
2. Measurement: a test engine with known threads and memory is measured within 10 %; engines are measured one after
   another, never at once; a failed measurement marks the engine and keeps it from being announced; a stale footprint
   (options, command, binary changed) is "not measured" and not announced.
3. The cost rule: unit tests for one seat, two seats with and without pondering, and the auto-join share, at the
   boundaries (exactly fitting starts, one MB or one thread more does not).
4. Scheduling on the server follows the cost rule with two clients and mixed footprints; an auto-joined entry never
   exceeds its client's share; a manual entry may use what the share leaves. Reservations: an expensive entry
   starts its next game although cheap games wait (test with one 4-thread and many 1-thread entries); entering or
   starting beyond the reservations is refused with a message naming the client and the limit.
5. The client's guard answers an assignment beyond its limits with `end`.
6. The Play tab shows limits, summary, heat notice and the matrix with footprint and "at once" following the typed
   limits; the All row works for every editable column; Save measures with visible progress.
7. While connected, the Play and Engines tabs are locked with the banner and the API answers 409; servers and
   connect/disconnect stay usable.
8. The Status tab shows threads and memory in use against the limits and the auto-join share, and each game's footprint
   and auto badge, updated as games start and end.
9. Tournament: "No limit" by default, 1 to the maximum, set before the start only; stored `auto` reads as no limit,
   numbers stay; entries show their cap.
10. Protocol 0.13: limits and footprints in `engines`; out-of-range values close with 4004; an older client is refused
    with 4002 and the message.
11. Order and pick mode (skip rule included: an engine that does not fit is skipped, the next fitting one is taken, never waited for): rows move by drag and by ▲▼, the order is saved to the settings file and sent in `engines`;
    with three matching engines the server picks the topmost (first), the next ones in turn across three tournaments
    and back to the top (round robin), and any by seed (random); tests for each, including a user with two clients.
12. Only named palette colours in both web UIs (`palette.test.ts`), no new colour.
13. `verification.md` has screenshots: the tab offline (light, dark), editing, measuring, locked, the Status tab with
    load, the tournament form's limit.

## Decisions

- **Hard limits in threads and memory**, not in engines (Peter, 2026-12-14): what the machine carries is threads and
  memory; an engine with 8 threads costs eight times one with 1.
- **Measured, not declared:** the client measures each engine's footprint; owners do not have to know what their
  engine allocates.
- **One share for auto-join** (Peter, 2026-12-14) instead of tournaments at once per engine: the owner keeps the rest
  of the machine for tournaments they enter by hand.
- **Locked while connected** (Peter, 2026-12-14): the server always works with what was measured and announced.
- **The tournament only lowers** (Peter, 2026-12-14).
- **Engines sortable, pick mode first / round robin / random** (Peter, 2026-12-14); no phone layout (Peter,
  2026-12-14: the client always runs on a real computer).
- ADR 0035.

## Open questions

All answered (Peter, 2026-12-14 03:53): every recommendation taken. The questions stay below for the record.

Each with a recommendation; the prototype in the screenshots follows the recommendations.

1. **Auto-join share:** is 25 % a share of both limits for all auto-joined games together (recommended), or a share
   per engine?
2. **Defaults:** threads = physical cores, memory = 75 % of the memory, share = 50 % (recommended)? Or threads = half
   the cores, as F20's busy default, for a quieter machine out of the box?
3. **What is measured:** a 3 s search from the start position, threads from CPU time, memory from the peak resident
   memory plus 10 % (recommended). Hash is often allocated lazily; a longer search (10 s) gets closer to the real peak
   but makes saving slower (5 engines ≈ 50 s).
4. **Measure on every save:** all enabled engines on every save of the Play tab, as you wrote (recommended), or only
   engines whose footprint is stale (faster)?
5. **Pondering:** count a pondering game's seats as running at the same time (recommended, they do), or ignore
   pondering and keep the cost simple?
6. **Older clients:** refuse clients older than 0.13 (recommended: one scheduling rule, all clients are yours today),
   or keep F09's rule for them?
7. **Lock scope:** lock Engines and Play while connected, keep Servers editable (recommended), or lock everything?
8. **Tab name:** "Play" (recommended), "Limits" or "Load"?
9. **Reservations:** one game's footprint per entry in a running tournament, admission against the limits, parallel
   games from the rest (recommended); or no reservations (best use of the machine, but expensive engines can starve and
   rounds can wait long); or a full reservation of all parallel games per entry (no waiting, mostly idle machine)?
10. **Round robin memory:** keep the last pick in the server's memory and start from the top after a restart
    (recommended: simple, a restart is rare and only shifts whose turn it is), or store it per client in the database?
11. **Default pick mode:** "First matching, in this order" (recommended: predictable, you decide by sorting), or
    "Random" as F21 behaves today?
