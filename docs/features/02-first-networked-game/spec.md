# F02: First networked game

- **Status:** approved
- **Repositories:** server, client, protocol (the spec lives here, in server)
- **Builds on:** F01 (engine configuration, typed UCI options, UCI session, process executor). F02 is
  built only after F01 is merged; where this spec relies on F01, it relies on the F01 spec as approved.

## Goal

Two engines, on one client or on two clients on different machines, play a match that the server
arbitrates. Each client connects out to the server over one WebSocket, signs in with a token and reports
its engines. The server starts the match from its configuration as soon as both engines are connected,
sends the positions and clocks, checks every move, measures time with a bounded lag compensation, decides
the results and stores each finished game in PostgreSQL, where it can be downloaded as PGN.

## Scope

In:

- The `protocol` module: the message records, their JSON form and the version check.
- Publishing `protocol` to GitHub Packages from the server's CI, and the client consuming it.
- Server `link`: the WebSocket endpoint for clients, sign-in with static tokens from configuration, the
  registry of connected clients and their engines, ping and round-trip measurement.
- Server `game`: the arbiter (position, legality, clocks, lag compensation, game end, result), and a match
  of N games between two configured engines with alternating colours.
- Storing finished games in PostgreSQL (R2DBC, Flyway) and `GET /api/games`, `GET /api/games/{id}/pgn`.
- Client `link`: connecting, `hello`, reporting engines, answering pings.
- Client `play`: playing assigned games with the F01 UCI session, typed `info` parsing, throttled `info`.

Not in:

- Spectating, SSE and the web UI: F03. The server keeps the latest `info` per game but shows it nowhere.
- Accounts, tokens in the database, managing engines on the web: F05. Tokens come from configuration.
- Tournaments, pairings, standings, capability checks, MultiPV and Ponder: F04.
- Reconnects, pausing, resuming a game after a lost connection: F06. In F02 a lost connection loses the
  game, and a client whose connection ends exits.
- Container image and deployment: F07. Moving `protocol` to Maven Central: F08.

## Behaviour

### Protocol

Messages are JSON objects with a `type` field, defined in `protocol` as records implementing a sealed
interface `Message`, with Jackson annotations only (no Spring). All times are milliseconds as integers,
moves are UCI notation (`e2e4`, `e7e8q`), positions are FEN. Unknown fields are ignored, so a minor version
can add fields.

| Type | Direction | Fields |
|---|---|---|
| `hello` | both, first message | `protocol {major, minor}`, `software` (name and version); from the client also `token` |
| `engines` | client → server | `engines`: list of `{name, idName, idAuthor, options}`; `options` are the typed UCI options of F01 (`check`, `spin`, `combo`, `button`, `string` with default, min, max, vars) |
| `assign` | server → client | `gameId`, `engine` (configured name), `color`, `startFen`, `timeControl {initialMs, incrementMs}`, `opponent` (display name) |
| `ready` | client → server | `gameId`; the engine for this game passed its handshake and `ucinewgame` |
| `go` | server → client | `gameId`, `moves` (all moves since `startFen`), `whiteMs`, `blackMs`, `whiteIncrementMs`, `blackIncrementMs` |
| `info` | client → server | `gameId`, `depth`, `selDepth`, `multiPv`, `score {cp \| mate, bound}`, `nodes`, `nps`, `timeMs`, `pv` (moves); every field but `gameId` optional |
| `bestmove` | client → server | `gameId`, `move`, `engineTimeMs` (measured by the client from writing `go` to reading `bestmove`) |
| `stop` | server → client | `gameId`; the engine is to stop thinking, its `bestmove` is no longer wanted |
| `end` | both | from the server: `gameId`, `result` (`1-0`, `0-1`, `1/2-1/2`), `termination`, `reason`; from the client: `gameId`, `reason`, meaning the engine for this game failed and cannot go on |
| `ping` | server → client | `nonce` |
| `pong` | client → server | `nonce`, sent at once |

`ProtocolVersion` stays at major 0; this message set is minor 2. A server refuses a client whose major
version differs.

`ready` and `pong` are added to the list in ADR 0005; the build pull request updates the ADR.

### Server configuration

```yaml
bestnode:
  site-name: BestNode              # PGN Site tag
  clients:                         # static until F05
    - name: peter-laptop
      token: ${PETER_LAPTOP_TOKEN} # at least 32 characters
  link:
    hello-timeout: 10s             # from the WebSocket opening to a valid hello
    ping-interval: 5s
    rtt-samples: 5                 # median of the last n round trips
    max-frame: 64KB
  arbiter:
    max-lag-compensation: 1s       # per move
    ready-timeout: 30s             # from assign to ready
  match:
    enabled: false
    white: { client: peter-laptop, engine: stockfish }   # the first game; colours alternate
    black: { client: other-box, engine: stockfish }
    games: 2
    time: 60s
    increment: 1s
    start-fen:                     # optional, default is the start position
spring:
  r2dbc:
    url: r2dbc:postgresql://localhost:5432/bestnode
  flyway:
    url: jdbc:postgresql://localhost:5432/bestnode
```

Validated at startup like F01: client names unique and not blank, tokens unique and at least 32
characters, the match names configured clients, `games` at least 1, times positive, `start-fen` valid.

### Connecting (server `link`)

The endpoint is `/ws/client`. The client's first message must be `hello` within `hello-timeout`. The
server checks the major version and the token (constant-time comparison); then it answers with its own
`hello`, sends a first `ping` and waits for `engines`. A refusal closes the WebSocket with a code and a
reason: 4001 unknown token, 4002 incompatible version, 4003 the client name is already connected,
4000 malformed or unexpected message. Frames over `max-frame` close with 1009.

The server pings every `ping-interval` and keeps the median of the last `rtt-samples` round trips per
connection; before the first answer it is 0. A `pong` with an unknown nonce is ignored.

The registry knows which clients are connected and which engines each reported. Every message a client
sends about a game is checked against that client: a `gameId` that is not one of its games, a `bestmove`
when its engine is not to move, or a `ready` that is not awaited is logged at WARN and ignored.

### Match and games (server `game`)

When `match.enabled` is true, the match runs when the server starts. Before each game it waits until both
configured clients are connected and have reported the configured engines; if a client reports engines
without the configured one, the server logs a WARN naming it and keeps waiting. Then:

1. `assign` to both sides. Each client answers `ready` within `ready-timeout`; otherwise that side loses
   by `abandoned` (both sides late: the game is not counted and the match stops with an ERROR).
2. The side to move gets `go` with the current clocks. The server notes the time it wrote `go`.
3. On `bestmove`, the server takes the elapsed time since writing `go` and the credit
   `min(rtt median, elapsed - engineTimeMs, max-lag-compensation)`, never below 0. The side's clock loses
   `elapsed - credit` and gains the increment. A move whose charged time exceeds the remaining time loses
   on time.
4. If no `bestmove` arrives within `remaining + min(rtt median, max-lag-compensation)`, the side loses on
   time: the server sends `stop`, then `end`.
5. The move must be UCI notation and legal (chesslib); otherwise the side loses by rules infraction.
6. After each legal move, the server checks the game end and continues with 2 for the other side.

The game ends with these results:

| Event | Result | `termination` |
|---|---|---|
| flag fell (3 or 4) and the opponent has mating material | the side loses | `time forfeit` |
| flag fell and the opponent has a lone king, king and knight, or king and bishop | draw | `time forfeit` |
| `bestmove` not UCI notation or not legal | the side loses | `rules infraction` |
| the side's client sends `end`, misses `ready-timeout`, or its connection ends | the side loses | `abandoned` |
| checkmate | the side that mated wins | `normal` |
| stalemate, threefold repetition, 50-move rule, insufficient material | draw | `normal` |

"Cannot mate by any series of legal moves" is approximated by the material list above; positions where
mate is impossible for structural reasons (blocked pawns) count as mating material.

Both clients get `end`. The next game starts after the previous one is stored, with colours swapped. When
the last game is stored, the server logs the match score and the match is over; the server keeps running.
A restart of the server starts the match again from game 1.

### Storing games

A Flyway migration creates `game`: `id` (UUID), `white_client`, `white_engine`, `white_engine_id_name`,
the same for black, `start_fen`, `initial_ms`, `increment_ms`, `started_at`, `ended_at`, `result`,
`termination`, `pgn`. A game is stored once, when it ends. Games in progress live only in memory.

The PGN has the seven tag roster (`Event "BestNode match"`, `Site` the `site-name`, `Date`, `Round` the
game number, `White` and `Black` as `<engine> (<client>)`, `Result`), plus `TimeControl`, `Termination`,
`WhiteEngine`/`BlackEngine` (the `id name`), `SetUp`/`FEN` when not from the start position, and after
each move the remaining clock as `{[%clk h:mm:ss.f]}`. Moves in SAN.

- `GET /api/games`: the stored games, newest first, without PGN.
- `GET /api/games/{id}/pgn`: the PGN as `application/x-chess-pgn`; 404 for an unknown id.

Both are public in F02; F05 adds sign-in.

### `info` on the server

The server validates `info` (moves in UCI notation, `pv` at most 256 moves, numbers not negative), keeps
the latest one per game and side in memory and logs it at DEBUG. F03 streams it.

### Client configuration

```yaml
bestnode:
  server:
    url: wss://bestnode.example.org/ws/client   # optional; no url, no connection
    token: ${BESTNODE_TOKEN}
    connect-timeout: 10s
  info-interval: 100ms
  engines: ...                                   # as in F01
```

Self-play (F01) and a server connection exclude each other: both configured stops the client at startup,
naming the properties. With neither, the client starts no engine and exits with code 0, as in F01.

### Client behaviour (client `link` and `play`)

1. On start, the client runs the F01 handshake once for each configured engine (with its configured
   options set and checked), reads `id` and the typed options, quits the engine and keeps the result. An
   engine that fails here stops the client with exit code 1, as in F01.
2. It connects to `server.url`, sends `hello` with the token and `engines` after the server's `hello`, and
   answers every `ping` with `pong` at once, independent of engine work.
3. `assign`: the engine name must be configured and `startFen` valid; then it starts a new process for
   this game, runs the handshake, sets the options, sends `ucinewgame` and `isready`, and answers `ready`.
   The same engine in two games, or on both sides of one game, runs as separate processes.
4. `go`: it checks the moves (UCI notation) and builds `position fen <startFen> moves ...` (or
   `position startpos moves ...`) and `go wtime btime winc binc` from the typed fields. It measures from
   writing `go` to reading `bestmove` and sends `bestmove` with `engineTimeMs`.
5. While the engine thinks, its `info` lines are parsed into typed `info` (lines that do not parse are
   logged at DEBUG and skipped) and sent at most once per `info-interval` per game, the latest one wins.
6. `stop`: it writes `stop` to the engine and discards the following `bestmove`.
7. `end` from the server: it sends `quit` to that game's engine and ends it after `quit-timeout` (F01).
8. If an engine fails during a game (process exits, handshake or `readyok` timeout), the client sends
   `end` with the reason for that game.
9. A refused connection or a closed connection ends every engine process and stops the client with exit
   code 1, logging the close code and reason. F06 adds reconnects.

Nothing from the server is written to an engine as text: every UCI line is built from typed, checked
fields (ADR 0004). A message that fails a check is logged at WARN; for a game, the client answers `end`
with the reason.

### Where the code lives

Server, under `ch.fahsel.bestnode.server`:

| Package | Content |
|---|---|
| `link` | WebSocket handler, sign-in, client registry, ping/RTT, message validation, JSON (the only package using the WebSocket API) |
| `game` | arbiter, clocks with lag compensation, game end, match `Lifecycle`, PGN, game repository, `/api/games` |
| `reactive` | `@SchedulerWrapper`, unchanged unless the build needs a hand-off |

`game` does not depend on `link`; `link` hands moves to `game` and takes the messages to send from it
through interfaces owned by `game`. An ArchUnit rule checks this direction.

Client, under `ch.fahsel.bestnode.client`:

| Package | Content |
|---|---|
| `link` | WebSocket client, `hello`, `engines`, `pong`, JSON (the only package talking to the server) |
| `play` | assigned games: engine process per game, `position`/`go` from typed fields, `info` parsing and throttling |
| `engine`, `process`, `selfplay`, `reactive` | as in F01; the typed UCI options move from `engine` to `protocol` |

The client's `link` `Lifecycle` is the one place that subscribes for networked play. Stopping the client
cancels the connection and every game, which ends every engine process.

### Publishing `protocol`

A workflow in bestnode-server publishes `protocol` to GitHub Packages on every push to `main` that
changes `protocol/`, with `packages: write` and the job's `GITHUB_TOKEN`. `protocol` carries its own
version (`0.2.0` for F02); a change that does not raise it fails the publish, which is intended. The
client takes the package from `https://maven.pkg.github.com/Big-Whoop/bestnode-server`, restricted to the
group `ch.fahsel.bestnode`, with `GITHUB_TOKEN` in CI and `gpr.user`/`gpr.key` locally.

**Needs Peter once**, after the first publish: in the package settings of `bestnode-protocol`, give the
repository bestnode-client read access ("Manage Actions access"). The builder asks for it when it is
needed.

## Acceptance criteria

1. Every message type round-trips through JSON with the field names above; an unknown field is ignored;
   an unknown `type` is rejected. Tested in `protocol`.
2. A client with an unknown token is closed with 4001, one with another major version with 4002, one that
   sends no `hello` within `hello-timeout` or a malformed message with 4000, a second connection with the
   same client name with 4003.
3. After `hello`, the server answers `hello` and `ping`; the RTT median follows the `pong` times (tested
   with virtual time).
4. With `match.enabled`, a match with two games between two test clients runs to the end: colours swap,
   both games are stored, `GET /api/games` lists them, and `GET /api/games/{id}/pgn` returns a PGN that
   chesslib reads back with the same moves, result and `[%clk]` comments.
5. The match waits while a configured client or engine is missing, and starts when it arrives.
6. Clocks: the charged time is `elapsed - min(rtt, elapsed - engineTimeMs, max-lag-compensation)`, never
   with a negative credit; the increment is added; `go` carries the current values. Tested with virtual
   time for a client reporting honest, inflated and zero engine times.
7. Time forfeit by a late `bestmove` and by charged time over the remaining time; draw instead when the
   opponent has a lone king, king and knight, or king and bishop.
8. A move that is not UCI notation, and an illegal move, lose by rules infraction.
9. A client that closes its connection, sends `end`, or misses `ready-timeout` loses by abandonment; the
   opponent gets `end`.
10. Checkmate, stalemate, threefold repetition, the 50-move rule and insufficient material end the game
    on the server with the right result (from set-up positions).
11. Messages about another client's game, a `bestmove` out of turn and an unexpected `ready` are ignored
    and logged; they change no clock and no position.
12. Client: `assign` with an unknown engine or a bad FEN, and `go` with a move that is not UCI notation,
    write nothing to any engine and answer `end`.
13. Client: with the fake engine of F01 against a test server, an assigned game runs: one process per
    assignment, `ready`, `position`/`go` lines as expected, `bestmove` with `engineTimeMs`, `info` at most
    once per `info-interval`, `quit` after `end`.
14. Client: `stop` makes the engine stop and its `bestmove` is not sent; a lost connection ends every
    engine process with its children and the client exits with code 1.
15. Client configuration with both self-play and `server.url` stops at startup, naming the properties.
16. Server configuration errors (duplicate client names or tokens, short token, unknown match client,
    `games` 0, bad `start-fen`) stop the server at startup, naming the property.
17. `game` does not depend on `link`; JDBC is used only by Flyway (the ArchUnit rule from ADR 0008 is
    added); the WebSocket API appears only in `link` in both repositories.
18. `./gradlew build` is green in CI in both repositories, with all ArchUnit rules unchanged or added to,
    and no test disabled. Server tests use embedded PostgreSQL.
19. By hand: a server with embedded or local PostgreSQL and two clients (on one machine is enough), each
    with Stockfish if available, otherwise the fake engine, play a two-game match; described in
    `verification.md` with the stored PGNs.

## Decisions

- The match comes from the server's configuration; F04 replaces it with tournaments and keeps the
  arbiter. Assigning is the server's job from the start, so the client never chooses its games.
- Tokens are static in the server's configuration and travel in `hello`. F05 changes their source, not the
  protocol.
- Lag compensation credits at most the measured round trip, at most what the client says its engine did
  not use, and at most `max-lag-compensation` (1 s) per move. A client lying about `engineTimeMs` gains
  nothing beyond its real round trip. Recorded as ADR 0014 in the build pull request.
- A falling flag against a lone king, king and knight, or king and bishop is a draw (FIDE 6.9,
  approximated by material).
- A new engine process per game, as in F01, so no state carries over between games.
- The client parses `info` and throttles it to one message per 100 ms per game (ADR 0006), even though
  F02 only logs it, so that F03 only adds the spectator side.
- `ready` and `pong` join the messages of ADR 0005: `ready` keeps the engine's start-up off its clock,
  `pong` lets the server measure round trips.
- `end` from the client reports a failed engine for one game, so a client never claims a result.
- Finished games are stored in PostgreSQL from F02 on (ADR 0008), so the database, Flyway and embedded
  PostgreSQL in tests are in place before accounts arrive.
- `protocol` goes over GitHub Packages for now (ADR 0001); because GitHub Packages needs a token even for
  public packages, F08 gets "publish `protocol` to Maven Central" in its scope.

## Open questions

None. Answered by Peter on 2026-12-12: the match from server configuration; static tokens in `hello`;
games in PostgreSQL with a PGN endpoint; lag compensation from measured round trips, capped at 1 s per
move; FIDE draw on time against insufficient material; a lost connection loses the game; typed and
throttled `info`, only logged on the server; `protocol` via GitHub Packages, Maven Central for F08.
