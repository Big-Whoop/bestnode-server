# F43: Online overview

- **Status:** built
- **Repositories:** server (the client and the protocol do not change)
- **Builds on:** F02/F09 (clients and their engines in the lobby), F05 (accounts, sessions), F12 (away engines),
  F20 (parallel games), F22 (hard limits, footprints, reservations), F23 (display names), F24 (held games), F26 (one
  throttled stream for a page, ADR 0040), F42 (*Users* page).
- **Decision record:** [ADR 0058](../../decisions/0058-online-overview-from-memory.md): the overview is built in
  memory from what the server already knows; nothing about presence is stored.

## Goal

Today nobody can see who is connected to the site: a client's state shows only in its own web UI, an engine's only
when it plays a game one happens to watch, and whether a tournament waits for an engine that is gone shows only on
that tournament's page. Afterwards an **Online** page shows, live, **which users, clients and engines are connected
and in which state**: every engine as **idle**, **reserved**, **starting**, **playing** or **on move**, with the game
or tournament it is busy with, and the engines that running tournaments wait for although their client is gone
(Peter, 2026-12-16).

## Scope

In:

- A page *Online* (`/online`): one tree **user → clients → engines**, with the clients that are away under their user.
- One state per engine, derived from the lobby, the running games and the tournaments' reservations, with what it
  refers to (game, tournament).
- Per client: connected since, software and protocol version, hard limits and what its games and reservations use
  of them.
- Signed-in users who have the site open (web presence), counted in memory.
- A snapshot endpoint and one live stream for the page.
- A link to the page in the header for those who may see it, and on the admin's *Users* page a column "online".

Not in:

- Why tournaments wait too long for disconnected engines and what they should do instead: handled in its own thread
  and feature; this page only shows that they wait.
- Any action on the page (disconnect a client, withdraw an engine, kick a user). Admins act where they do today:
  tournament page, *Users* page.
- A history of connections (who was online when) or statistics; presence is only "now".
- The client's own web UI: its *Status* tab already shows its side.
- IP addresses, host names or anything about the machine beyond what the client reports in its limits.

## Behaviour

### Words

- **Connected client**: a client with an open WebSocket that signed in (`hello`) and is in the lobby.
- **Engine**: an engine a connected client reported in `engines`, shown by its display name (F23) with
  `user/client`.
- **Online user**: a signed-in user who has a client connected, or who had the site open in the last 5 minutes (a
  request, or an open live stream) (see "Web presence").

### Engine states

Each engine of a connected client is in exactly one state; with parallel games (F20) the busiest of its games decides,
and the row says how many games it has in each state ("on move in 1, playing in 2").

| State | When | Shown with | Colour (existing token) |
|---|---|---|---|
| **On move** | In one of its games it is its turn: its clock runs. | Game (link), opponent, its clock | running: `info-strong` |
| **Playing** | It plays a game, the opponent is to move (pondering, if the game ponders). | Game (link), opponent | running: `info` |
| **Starting** | A game was assigned to it and the server waits for the client's `ready` (between `GameStarted` and `PlayStarted`). | Game (link) | running: `info` |
| **Held** | Its game is held by an admin pause after the current moves (F24): clocks stand. | Game (link), "held since" | `warning` |
| **Reserved** | It has an entry in a running tournament and no game now: the server keeps one game's footprint on its client for it (F22, `Usage`). | Tournament (link), what its next game waits for (see below) | pending: `pending` |
| **Idle** | None of the above: connected, free for new tournaments and auto-join. | — | `muted-foreground` |

What a reserved engine waits for comes from the tournament's waiting games (`WaitingGame`, the same text as on the
tournament page): "next round" (round by round, F11), "room on `user/client`"
(the client's limits are used up, F22), "pause" (F24, drain), or "no game left" when its games are all played and
the tournament still runs.

Entries of tournaments that are registering or queued do not reserve anything (F22 reserves only in running
tournaments); such an engine is **idle**, and the row lists the tournaments it is entered in, muted.

### The page

`/online`, linked as *Online* in the header next to *Rankings*, with the number of connected clients as a badge.
The page is **one tree**, because that is the structure (Peter, 2026-12-16): **user → clients → engines**.

```
▾ peter                         2 clients · 5 engines · on the site
  ▾ peter/ryzen                 for 2 h 14 min · bestnode-client 0.9.4 · threads ▮▮▮▯▯ memory ▮▮▯▯▯
      Stockfish 17              [on move]   Blitz Cup · vs Integral v8 (bob/box) · 1:01
      Berserk 13                [reserved]  Blitz Cup · waits for the next round
      Ethereal 14               [idle]
  ▸ peter/laptop                for 12 min · 2 engines idle
▾ carol                         1 client · away in 1 tournament
  ▾ carol/laptop                [away since 09:12]
      Berserk 13                [away]      Blitz Cup · clock runs in 1 game
▸ dave                          on the site
3 guests watching
```

- **User node**: the username (admins: link to the user on the *Users* page, F42), the number of connected clients
  and engines, "on the site" when the user has the site open (see "Web presence"), and a summary of their engines'
  states when folded ("1 on move, 1 reserved, 3 idle"). Users with a connected client come first, sorted by name;
  then users who only have the site open, without children. Guests are one line under the tree: "N guests
  watching" (open live streams of people not signed in).
- **Client node**: `user/client`, connected since (relative, "for 2 h 14 min", exact time in the tooltip), and for
  **admins only** the software and protocol version from its `hello` (`bestnode-client 0.9.4, protocol 0.16`) and a
  bar each for threads and memory: used by running games, reserved, free, out of its hard limits, the auto-join share as a mark (F22).
  Colours: running `info-strong`, reserved `pending`, free `pending-track`. A client that has not reported its
  engines yet shows "starting its engines".
- **Engine leaf**, in the order the client reported them: display name, the state as a badge, what it refers to (game
  with opponent and clock, or tournament and what it waits for), and for admins only its footprint and the games it
  plays at once out of how many it may (F20).
- **Away clients**: a client that is not connected but has an entry in a running tournament (F12) stays in the
  tree under its user, muted, with "away since"; only its engines with such an entry are listed, each as **away**
  (`warning`) with its tournament (link) and its games that run without it, its clock running (ADR 0059). A user
  whose clients are all away is listed with them. This makes visible which engines tournaments play without; what
  the tournament does about it is ADR 0059's and not changed here.

Unfolding: users and clients are unfolded by default up to 20 engines on the page, folded beyond; *Unfold all* and
*Fold all* above the tree; what the viewer folds is kept in the browser (`localStorage`). Above the tree: a text
filter (user, client, engine), which keeps the matching nodes and their parents, and state chips (*On move*,
*Playing*, *Reserved*, *Idle*, *Away*), which keep the engines in that state and their parents. The chips all look
the same, filled when chosen; the page opens with all but *Idle* chosen, *Playing* also keeps engines whose game is
starting or held, and users without a client count as idle (Peter, 2026-12-17). On a phone the
indent is smaller and an engine leaf wraps to two lines (name and badge, then what it refers to).

### Who sees what

- **Guests** (if the site allows guest spectating, F05) see the same tree, with the **users numbered** instead of
  named: *User 1* to *User n*, and their clients as *User 1 / Client 1*, *Client 2*, … (Peter, 2026-12-16).
  Engines keep their display names; an opponent is shown the same way ("vs Integral v8 (User 2 / Client 1)"), and
  client details are left out (as for every non-admin). A guest sees no "on the site" and no users without a client. The numbers are
  given in the order the users' first clients connected and stay while a user has a client connected, so a user
  does not change number with every update; they are not tied to a person beyond that.
  Links to games and tournaments stay: those pages show names to guests as before.
- **Signed-in users** see the names and "on the site".
- **Admins** also see the client details (software, protocol, limits, bars, footprints, parallel games), the guests
  line and an "online" column on the *Users* page.
- A game or tournament the viewer may not see is shown as "private tournament", without link and opponent.

In yolo mode there are no accounts: the tree has the one user `yolo` with its clients, without web presence.

### Web presence

A `WebFilter` notes, in memory, the last request of each signed-in account (`Instant` per account id) and counts
the open live streams (SSE) per account and of guests. A user is "on the site" while a live stream of theirs is open
or their last request is less than 5 minutes old (`bestnode.online.web-presence`, default `5m`). Nothing is written
to the database; after a restart the list fills again as browsers come back. Entries older than the window are
dropped at the next change.

### HTTP

- `GET /api/online`: the snapshot as JSON, in the shape of the stream's `snapshot` event.
- `GET /api/live/online` (`text/event-stream`): `snapshot` at once, then `online` with the whole state again after a
  change, at most once per second (`bestnode.online.interval`, default `1s`); clocks are not sent each second, the
  page counts down from the last `online` as the game page does. A slow spectator gets only the newest state
  (`onBackpressureLatest`), as the live boards (ADR 0040).

```json
{
  "at": "2026-12-16T09:30:00Z",
  "guests": 3,
  "users": [ { "username": "peter", "onSite": true, "clients": [ {
    "name": "peter/ryzen", "connectedAt": "2026-12-16T07:16:00Z",
    "software": "bestnode-client 0.9.4", "protocol": "0.16",
    "limits": { "threads": 32, "memoryMb": 32768, "autoJoinPercent": 50 },
    "used": { "threads": 8, "memoryMb": 4096 }, "reserved": { "threads": 4, "memoryMb": 2048 },
    "engines": [ {
      "name": "stockfish-17", "displayName": "Stockfish 17", "state": "on-move",
      "footprint": { "threads": 4, "memoryMb": 2048 }, "parallel": { "running": 1, "max": 2 },
      "games": [ { "id": "…", "state": "on-move", "opponent": "Integral v8 (bob/box)", "clockMs": 61234,
                   "tournament": { "id": "…", "name": "Blitz Cup" } } ],
      "reservations": [ ],
      "entered": [ ]
    } ]
  }, {
    "name": "peter/laptop", "awaySince": "2026-12-16T09:12:00Z",
    "engines": [ { "name": "berserk", "displayName": "Berserk 13", "state": "away",
                   "tournament": { "id": "…", "name": "Blitz Cup" }, "games": [ { "id": "…", "clockMs": 41200 } ] } ]
  } ] } ]
}
```

For non-admins `software`, `protocol`, `limits`, `used`, `reserved`, `footprint`, `parallel` and `guests` are left
out; for guests also `onSite`, and `username` is `User 1` … `User n`, client names `Client 1` …, opponents likewise; `tournament` is `null` with
`"private": true` for what the viewer may not see.

### Where it is built

A component `Online` in `live` holds the state of the page and publishes it:

- clients, their engines, limits, `hello` software and protocol and connected-since from the lobby
  (`PlayerDirectory.lobby()`; the lobby gains `connectedAt`, `software` and `protocol` per client);
- games and whose turn from `GameEvents` (`GameStarted`, `PlayStarted`, `MoveMade`, `GameHeld`, `GameResumed`,
  `GameEnded`, `GameInterrupted`, `SeatAway`, `SeatBack`);
- reservations, entered tournaments, away entries and what waiting games wait for, from the tournaments: the director publishes
  after each scheduling pass what it reserved per client and entry and what each waiting game waits for (a new
  `Flux` beside the tournament events, built from the `Usage` and `WaitingGame` it already computes);
- web presence from the filter above.

It is subscribed in the `start` of its `Lifecycle`, keeps its state in the subscription, and builds each viewer's
view from the latest state filtered by what the viewer may see. No table, no migration.

## Acceptance criteria

1. A client that connects appears on `/online` within 2 seconds with its `user/client` and connected-since, for
   admins also its software and protocol version; when it disconnects it disappears within 2 seconds.
   (Since 2026-12-17 the page opens without *Idle*: a client whose engines are all idle shows once *Idle* is chosen,
   and the empty tree says how many engines the chips hide.)
2. An engine of a connected client with no entry in a running tournament and no game is **idle**.
3. An engine with an entry in a running tournament and no game is **reserved**, names the tournament and what its
   next game waits for, and its footprint counts in the client's "reserved" bar.
4. An engine whose game was assigned and whose client has not sent `ready` is **starting**.
5. During a game the engine whose clock runs is **on move** and its opponent **playing**; they swap with every move
   (seen within 2 seconds).
6. An engine with two parallel games, on move in one and waiting in the other, is **on move** and the row says
   "on move in 1, playing in 1".
7. A game held by an admin pause after the current moves shows both engines as **held**.
8. An entry of a running tournament whose client disconnected stays in the tree, muted, as **away** with its tournament, away
   since and its games running without it, and disappears from there when the client is back.
9. For admins, the threads and memory bars of a client show used, reserved and free out of its hard limits, and they agree with
   what the director's `Usage` computed in its last pass.
10. A guest (guest spectating on) sees the same tree with users numbered *User 1* … *User n*, clients numbered per
    user and opponents named the same way, no username anywhere on the page or in the stream; a user keeps their
    number while a client of theirs stays connected. A signed-in user sees the names and "on the site"; an admin
    also the guests count.
11. An engine playing in a tournament the viewer may not see shows its state with "private tournament" and no link
    or opponent.
12. A signed-in user with the page open is "on the site"; 5 minutes after their last request with no stream open,
    they are not.
13. The stream sends at most one `online` event per second however many moves are made, and a slow reader does not
    hold the server back (test with a reader that requests one event at a time).
14. Nothing about presence is written to the database (no migration in the pull request).
15. Header link and badge, filters and sorting work on desktop and on a phone; only existing palette tokens are used
    (`palette.test.ts` unchanged).
16. All architecture rules hold; no test is disabled.
17. The tree folds and unfolds per user and client, *Fold all* and *Unfold all* work, and the filter and state chips
    keep the matching engines with their parents.
18. A signed-in user who is not an admin sees no software, protocol version, limits, bars or footprints, neither on
    the page nor in the stream.

## Decisions

- **Built in memory from what the server knows** (ADR 0058): the lobby, the game events, the director's reservations
  and a web presence filter. Nothing is stored, so a restart starts with an empty page that fills as clients come
  back, which is the truth at that moment.
- **Five states, one per engine**, the busiest of its games deciding; "reserved" means what F22 means by it (an
  entry of a running tournament holding room on its client), not "entered somewhere".
- **One stream, throttled to once a second, whole state each time**: the page is small (tens of clients), so diffs
  are not worth their complexity; the live boards' backpressure rule applies.
- **No actions on the page**: it answers "who is there and what are they doing"; acting stays where permissions are
  already checked.
- **Read-only, public where the names are already public**: names of clients and engines appear on every game, so
  showing them online adds only "now"; guests see users numbered (Peter, 2026-12-16).
- **Client details for admins only** (Peter, 2026-12-16): software and protocol version, hard limits, the threads
  and memory bars, footprints and parallel games say something about a person's machines; others see the tree,
  the states and what each engine plays.
- **"Reserved" only in running tournaments** (Peter, 2026-12-16): it is the F22 reservation; entries in registering
  or queued tournaments leave an engine idle.

## Open questions

None. Answered by Peter on 2026-12-16: one tree user → clients → engines, guests see users numbered (clients
and opponents numbered too); "reserved" only in running tournaments; signed-in web users count as online; *Online*
in the header for everyone; software, protocol version, limits, bars and footprints only for admins.
