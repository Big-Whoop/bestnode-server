# Architecture

This is the picture the code grows into. Features fill it in one by one (`docs/features/`); the decisions
behind it are in `docs/decisions/`.

## Parts

```
 user's machine                         BestNode server                          browser
┌──────────────────────┐   WebSocket   ┌─────────────────────────────────┐  SSE  ┌─────────────┐
│ bestnode-client      │──────────────▶│ link      clients, engines      │──────▶│ spectator   │
│  process: UCI engine │  (outbound)   │ game      arbiter, clocks       │       │ UI (React,  │
│  link:    protocol   │◀──────────────│ tournament pairings, standings  │◀──────│ chessground)│
└──────────────────────┘               │ account   users, registration   │ HTTP  └─────────────┘
                                       │ live      SSE streams           │
                                       └───────────────┬─────────────────┘
                                                       │ R2DBC
                                                ┌──────┴──────┐
                                                │ PostgreSQL  │
                                                └─────────────┘
```

- **Client** (other repository): runs the user's UCI engines as local processes and connects out to the
  server over one WebSocket. It listens only for its own web UI, on the loopback interface by default (client ADR
  1003), and builds every UCI line itself from typed fields. It ships as installers with their own Java runtime
  and updates itself from signed releases (ADR 0038, 0041).
- **Server**: one Spring Boot WebFlux application on Netty. It owns clocks, legality and results.
- **Browser**: a React app (`server/src/main/frontend`) built by Gradle and bundled into the server jar.
  Spectators receive live events over SSE.
- **Launcher** (F28, ADR 0047): `ch.fahsel.bestnode.launcher`, its own source set and jar, plain Java outside the
  server's rules like the client's. It starts the server version the server chose from the app folder in its own
  class loader, switches to another in the same JVM when the server asks, and marks a version `broken` and starts
  the previous one when it does not start. Without an app folder it starts only its own jar.
- **PostgreSQL**: accounts, engines, tournaments, games, through R2DBC. Flyway migrates the schema.

## Packages of the server

Each appeared with the feature that needed it. They are plain packages under
`ch.fahsel.bestnode.server`, guarded by ArchUnit, without Spring Modulith (ADR 0002).

| Package | Responsibility | From |
|---|---|---|
| `link` | WebSocket endpoint for clients; the only package that talks to them | F02 |
| `game` | One game: position, clocks with lag compensation, adjudication, result | F02 |
| `live` | SSE streams for games (F03) and tournaments (F04), the games' read API, the UI's routes | F03 |
| `tournament` | Tournaments, entries, capability checks, pairings, standings; updates that hold every running game (F53, ADR 0070) | F04 |
| `account` | Users, registration, sessions and Spring Security, clients and their tokens, device authorization (ADR 0023), the `/play` page's links | F05 |
| `book` | Opening books: uploaded EPD and PGN suites and the positions a tournament plays from them (ADR 0031) | F19 |
| `tablebase` | Syzygy WDL probing for adjudication (ADR 0028) | F16 |
| `update` | The server's own releases: signed `update.json`, download and verification into the app folder, early access, the hand-over to the launcher (ADR 0047) | F28 |
| `reactive` | `@SchedulerWrapper` and the few hand-offs: virtual threads, the bounded hashing scheduler (`BlockingEdge`) | F00 |

## Protocol

`protocol` is a plain Java module with the message records exchanged over the WebSocket as JSON:
`hello`, `engines`, `assign`, `ready`, `go`, `info`, `bestmove`, `stop`, `hold`, `end`, `ping`, `pong`, `maintenance`. Messages
about a game name a seat, `gameId` and `color` (ADR 0015). It carries a `ProtocolVersion`; client and server
agree on a major version in `hello` (ADR 0005). Since 0.3 `assign` carries the tournament's MultiPV and Ponder
setting, `bestmove` the ponder move and `info` a ponder flag (ADR 0016). Since 0.5 a client reports several engines
with its limits (ADR 0019). Since 0.7 the server's `hello` names the client's account, `username/client` (ADR 0023).
Since 0.13 the limits are hard limits in threads and memory with an auto-join share, each engine carries the footprint
its client measured, and older clients are refused (ADR 0035).
Since 0.14 `hold` tells a seat that an admin's pause holds its game: the client stops pondering and keeps the
engine without a time limit until `go` or `end` (ADR 0037); a 0.13 client gets `stop` instead.
Since 0.15 `maintenance` tells a client of a scheduled update, that it gets no more game before it, and when to
connect again after it (ADR 0046); older clients are not told.

## A game

`link` signs clients in, keeps their round trips and hands their messages for a seat to `game` through
interfaces that `game` owns (`PlayerDirectory`, `Player`, `Seat`); `game` never depends on `link`. In
`game`, the `Arbiter` is a plain state machine (position, clocks, lag compensation of ADR 0014, game end),
and `GameRunner` feeds it the seats' messages, lost connections, timers and aborts with Reactor. Every game
is a tournament game: `tournament` decides who plays.

## A tournament

`Tournaments` is a plain state machine of all tournaments: entries (an engine of a client) and the capability
check, pairings by format and cycle (ADR 0029), the schedule across tournaments within each client's hard limits
(`Usage`, ADR 0035; with available opponents every game whose engines are free, ADR 0067),
held to the lowest round with games left in round by round mode (F11), due games started without an engine that
is away (F12, `AwayPlayer`), withdrawals, standings. It returns `Effects` (writes, games to launch or abort,
events). `TournamentDirector`, a `Lifecycle`, loads the state at start, serializes requests, lobby changes and
ended games into it, and carries the effects out: it writes through `TournamentRepository` and plays games with
`GameRunner`. A client that is away costs its side only its clock, with a tolerance budget for moves reported
late (ADR 0022). A game the server interrupts by a restart continues as a
replacement game from the position before the interrupted half-move (ADR 0021); `RunningGameStore` writes the
position after each move so that a crash loses nothing, and the shutdown hook interrupts the running games
before the clients are closed with 1012. Finished games are stored in PostgreSQL and published as
`GameEvent`s for the spectators of F03.

## Accounts

Spring Security guards the site (ADR 0023): a session cookie backed by `user_session`, CSRF by cookie and header,
Argon2id hashes. A tournament has an owner and slots (the owner's engines, invited users, a number of open slots);
its visibility decides who sees it, its games and their streams, and what a viewer may not see answers 404. Clients
belong to users and sign in with a token they get by device authorization or from the account page. Yolo mode
(`bestnode.account.yolo`) makes everyone one admin, for local runs and tests.

## Live data

The engine's `info` lines are throttled by the client to one update per 100 ms per engine. The arbiter checks
each PV against the position and keeps the side to move's analysis; each move is stored with the mover's
analysis (`game_move`). `live` keeps the state per running game and sends each spectator a snapshot, every
move, and of the analysis what is newest
(`onBackpressureLatest`), with a heartbeat every 30 s so proxies keep the stream open (ADR 0006).

The game page can follow a tournament from game to game. The tab tells the server what it follows and gives its
streams its id; a game's first `go` waits, through `game`'s `StartGate`, until the tabs following into it have it
open, at most the tournament's wait, 20 s by default (`live.Followers`, ADR 0025).

| Stream | Events |
|---|---|
| per game | `snapshot`, `move`, `pv`, `ponder`, `clocks`, `gameEnded` |
| per tournament | `snapshot`, `entry`, `settings`, `status`, `pairing`, `gameStarted`, `result`, `standings`, `deleted` |
| boards (all running games the viewer may see, or one tournament's) | `snapshot`, `board`, `removed` |

The live boards widget (F26) reads the board stream, `GET /api/boards/events`, instead of one game stream per board
(ADR 0040). `live.Boards` keeps a small view per running game (names, clocks, FEN, last move, up to three lines,
eval, Elo, load) and sends a game's analysis at most once per `bestnode.live.board-interval` (1 s), moves, clocks and
ends at once, and to a slow spectator only each game's newest view. Filtering and sorting happen in the browser.

## Rules that hold everywhere

See `CLAUDE.md`, "Working rules". They are enforced in `server/src/test/java/.../architecture/`.
