# F43: Online overview

- **Status:** draft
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

- A page *Online* (`/online`) with three parts: **Users**, **Clients and engines**, **Away**.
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
Three cards, each with a count in its title:

**Users.** One row per online user: username (admins: link to the user on the *Users* page, F42), the number of
connected clients and engines, and "on the site" when the user has the site open. Users who only have the site
open and no client are listed below the others. Guests are one line: "N guests watching" (open live streams of
people not signed in).

**Clients and engines.** One block per connected client, sorted by user, then client:

- Header line: `user/client`, connected since (relative, "for 2 h 14 min", exact time in the tooltip), software and
  protocol version from its `hello` (`bestnode-client 0.9.4, protocol 0.16`).
- A bar each for threads and memory: used by running games, reserved, free, out of its hard limits; the auto-join
  share as a mark (F22). Colours: running `info-strong`, reserved `pending`, free `pending-track`.
- One row per engine in the order the client reported them: display name, the state as a badge, what it refers to
  (game with opponent and clock, or tournament and what it waits for), its footprint, and the games it plays at
  once out of how many it may (F20).
- A client that has not reported its engines yet shows "starting its engines".

Filters above the list: a text filter (user, client, engine), and state chips (*On move*, *Playing*, *Reserved*,
*Idle*) that show only clients with an engine in that state. Sort: by user (default), by busiest, by connected
since.

**Away.** Engines that a running tournament counts on although their client is not connected (F12): engine,
`user/client`, tournament (link), away since, and its games that run without it now, with its clock running (F12, ADR 0059).
Empty: "No running tournament misses an engine." This makes visible which engines tournaments play without; what
the tournament does about it is ADR 0059's and not changed here.

On a phone the cards stack; the engine rows wrap to two lines (name and badge, then what it refers to).

### Who sees what

- **Everyone who may spectate** (a guest if the site allows guest spectating, F05) sees *Clients and engines* and
  *Away*: client and engine names are already public on every game and standings, and the page names only games
  and tournaments the viewer may see. An engine busy in a game or tournament the viewer may not see shows its state
  with "private tournament" instead of the link.
- **Signed-in users** additionally see *Users* with the usernames of online users.
- **Admins** additionally see web presence ("on the site") and the guests line, and the "online" column on the
  *Users* page.

(This split is proposal 1 of the open questions.)

In yolo mode there are no accounts: *Users* lists the clients' user part (`yolo`) only, without web presence.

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
  "users": [ { "username": "peter", "clients": 2, "engines": 5, "onSite": true } ],
  "guests": 3,
  "clients": [ {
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
  } ],
  "away": [ { "engine": "Berserk 13", "client": "carol/laptop", "since": "2026-12-16T09:12:00Z",
              "tournament": { "id": "…", "name": "Blitz Cup" }, "games": [ { "id": "…", "clockMs": 41200 } ] } ]
}
```

`users`, `guests` and `onSite` are left out for those who may not see them; `tournament` is `null` with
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

1. A client that connects appears on `/online` within 2 seconds with its `user/client`, connected-since, software
   and protocol version; when it disconnects it disappears within 2 seconds.
2. An engine of a connected client with no entry in a running tournament and no game is **idle**.
3. An engine with an entry in a running tournament and no game is **reserved**, names the tournament and what its
   next game waits for, and its footprint counts in the client's "reserved" bar.
4. An engine whose game was assigned and whose client has not sent `ready` is **starting**.
5. During a game the engine whose clock runs is **on move** and its opponent **playing**; they swap with every move
   (seen within 2 seconds).
6. An engine with two parallel games, on move in one and waiting in the other, is **on move** and the row says
   "on move in 1, playing in 1".
7. A game held by an admin pause after the current moves shows both engines as **held**.
8. An entry of a running tournament whose client disconnected is listed under **Away** with its tournament, away
   since and its games running without it, and disappears from there when the client is back.
9. The threads and memory bars of a client show used, reserved and free out of its hard limits, and they agree with
   what the director's `Usage` computed in its last pass.
10. A guest (guest spectating on) sees clients, engines and *Away*, not *Users*; a signed-in user also sees
    *Users*; an admin also sees "on the site" and the guests count.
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
  showing them online adds only "now"; usernames of web visitors are not public.

## Open questions

1. **Who sees the page?** Proposal: as above, everyone who may spectate sees clients, engines and *Away*;
   signed-in users also see *Users*; only admins see who has the site open and the guests count. Alternative:
   the whole page for admins only, under *Admin* next to *Users*.
2. **"Reserved" as you meant it?** Proposal: an engine is reserved while it has an entry in a running tournament
   and no game, i.e. it waits for its next game there. Engines entered only in tournaments that have not started
   count as idle (with the tournaments listed). Or should an entry in a registering or queued tournament also count
   as reserved?
3. **Web users at all?** Proposal: count signed-in users who had the site open in the last 5 minutes as online,
   in memory only. Or should *Users* mean only users with a connected client?
4. **Header link for everyone?** Proposal: *Online* in the header with the number of connected clients as badge.
   Or only in the user menu?
5. **Client details:** software and protocol version and limits shown to everyone, or only to admins and the
   client's owner?
