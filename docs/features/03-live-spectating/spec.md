# F03: Live spectating

- **Status:** draft
- **Repositories:** server (the spec lives here). The client is unchanged unless F02 leaves out a field
  listed under "What F03 needs from F02".

## Goal

Anyone with a browser opens the BestNode site, sees the running and finished games, and follows a game
live: the board, both clocks counting down, the move list, and each engine's current analysis with its
MultiPV lines drawn as arrows. A finished game, or an earlier move of a running one, can be stepped through
with the analysis each engine had when it played the move, and an evaluation graph shows the game at a
glance. This is the first time BestNode has a web UI.

## Scope

In:

- The `live` package: per game a replaying state and an SSE stream (`snapshot`, `move`, `pv`, `clocks`,
  `gameEnded`, heartbeat), as in ADR 0006.
- Turning the engines' throttled `info` updates from F02 into checked analysis: PVs validated against the
  position and converted to SAN on the server.
- Storing, per move, the analysis of the engine that played it, with the game in PostgreSQL.
- A read API for the game list and one game with its moves and analysis.
- Evaluation comments in the PGN of `GET /api/games/{id}/pgn`.
- The web UI (ADR 0009): a game list and a game page, built by Gradle and bundled into the server jar.

Not in:

- Accounts, sign-in and the operator's switch whether guests may spectate: F04. In F03 every game is public.
- Tournament streams (`pairing`, `gameStarted`, `result`, `standings`) and the tournament setting that
  allows or forbids spectating: F05.
- Showing ponder analysis: F05 (pondering is not played before).
- Reconnects of spectators beyond what `EventSource` does by itself (a new `snapshot` on reconnect is
  enough): nothing more is planned.
- Translations of the UI: a later feature if wanted. The UI is in English.
- Chat, comments, user preferences stored on the server.

## Behaviour

### What F03 needs from F02

F03 builds on F02's game arbitration. It needs, and adds if F02 does not have them (as a minor protocol
version step, ADR 0005):

- the `info` message with `multipv`, `depth`, `seldepth`, a score (`cp` or `mate`, with `lowerbound` and
  `upperbound` flags), `nodes`, `nps`, `time` and `pv` as a list of moves in UCI notation;
- the ply the `info` belongs to, so the server can drop analysis of a position that is no longer on the
  board;
- the game state as events inside the server: game started, move played (with the clocks after the move
  and the lag credit), game ended (result and termination).

### Analysis on the server

For each game and each side the server keeps the latest analysis: the lines by `multipv` rank, each with
its last values. A line is accepted only if its ply is the current one and the side is to move (the
analysis of the side that just moved, or of a ply that is over, is dropped). Before a line is kept:

- the PV is replayed with chesslib from the current position; it is cut at the first move that is not
  legal, and kept as UCI and as SAN;
- a line with an empty PV after cutting is dropped;
- the number of lines is capped at the game's MultiPV setting (1 in F02 and F03; F05 sets it per
  tournament), the PV length at 32 moves.

Scores are kept as the engine reported them, from the point of view of the side to move, and turned to
White's point of view only for the UI and the graph.

When a move is played, the analysis of the side that played it, as it stood at that moment, becomes the
move's analysis and is stored; the live analysis of that side is cleared.

### Stored analysis

A Flyway migration adds a table `game_move`:

| Column | Type | Content |
|---|---|---|
| `game_id` | reference to F02's game | |
| `ply` | int | 1 for White's first move |
| `uci` | text | the move |
| `san` | text | the move in SAN |
| `think_ms` | int | the time the server charged for the move |
| `clock_ms` | int | the mover's remaining time after the move, increment included |
| `analysis` | jsonb, nullable | the move's analysis: lines with rank, depth, seldepth, score, bound, nodes, nps, time, PV (UCI and SAN) |

Moves are written as they are played, so the read API shows a running game's moves and analysis without
waiting for the game to end.

### HTTP API

All under `/api`, JSON, readable without sign-in in F03.

- `GET /api/games?status=running|finished&page=&size=`: id, white and black (client name, engine name,
  engine `id name`), time control, status, result, termination, start and end time, number of moves.
  Newest first; `size` at most 100.
- `GET /api/games/{id}`: the same header plus the start FEN, all moves with `san`, `uci`, `think_ms`,
  `clock_ms` and `analysis`. 404 for an unknown game.
- `GET /api/games/{id}/pgn` (from F02): each move gets the comment `{[%eval 0.35,24] [%clk 0:00:58]}`
  (score from White's view in pawns or `#n`/`#-n`, depth; remaining clock), the format other chess tools
  read.

### SSE stream per game

`GET /api/games/{id}/events`, `text/event-stream`. Every event has `event:` and a JSON `data:`; `id:` is
the game's event sequence number.

| Event | When | Data |
|---|---|---|
| `snapshot` | first event for every subscriber | header, start FEN, all moves with analysis, clocks, the live analysis of the side to move, status |
| `move` | a move is played | ply, `uci`, `san`, FEN after the move, `think_ms`, `clock_ms`, the move's analysis |
| `clocks` | game start and after every move | `white_ms`, `black_ms`, `running` (`white`, `black` or none), `server_time` |
| `pv` | the side to move's analysis changed | ply, side, lines (rank, depth, seldepth, score, bound, nodes, nps, time, PV in UCI and SAN) |
| `gameEnded` | the game is over | result, termination, final clocks |

- The server keeps the state of each running game in one replaying holder; a new subscriber gets the
  `snapshot` built from it, then the live events. For a finished game the stream sends the `snapshot`
  with status finished and completes.
- `pv` events are sent with `onBackpressureLatest` per subscriber: a slow spectator skips intermediate
  analysis but gets every `move`, `clocks` and `gameEnded`. A subscriber that cannot keep up with these
  is dropped (its browser reconnects and gets a `snapshot`).
- A comment line (`: heartbeat`) every 30 s, configurable.
- An unknown game answers 404 before the stream starts.
- The browser counts the running clock down from the moment it receives `clocks`; it does not try to
  synchronise with `server_time`, which is there for debugging.

### Configuration

```yaml
bestnode:
  live:
    heartbeat: 30s
    max-pv-length: 32
    subscriber-buffer: 256   # move, clocks and gameEnded events a subscriber may lag behind
```

### Web UI

React, TypeScript, Vite, Tailwind, shadcn/ui; chessground for the board and arrows, chessops for the
positions while stepping through moves, uPlot for the graph (ADR 0009). Built by Gradle through a Node
plugin, served by the server as static resources; client-side routes fall back to `index.html`. Responsive
down to a phone in portrait, light and dark theme following the system.

**Game list** (`/`): running games on top, then finished ones, each with players, time control, result or
the side to move, number of moves. Refreshed every 10 s; a click opens the game.

**Game page** (`/games/{id}`):

- Board, oriented with White at the bottom, with a button to flip it. The last move is highlighted.
- A clock per side with the engine name and the engine's `id name`. The running clock counts down in
  tenths of a second below 10 s; a clock at zero shows 0.0 until the server's `gameEnded`.
- Move list in SAN with each move's score and depth from its analysis.
- An analysis panel per engine: its lines by rank with score (from White's view, `+0.35` or `#5`, marked
  when it is a bound), depth/seldepth, nodes, nps and the PV in SAN with move numbers. The side to move's
  panel is live; the other shows the analysis of its last move.
- Arrows for the side to move: one per line, from the first move of the PV. Colour by rank (a fixed
  palette, rank 1 strongest); width and opacity by the gap to the best line's score (full at 0, minimum at
  2 pawns or more; mate scores count as larger than any centipawn score). The expected reply, the second
  move of the best line, is drawn as a thin grey arrow.
- Toggles, kept in the browser's local storage: arrows on/off, expected reply on/off.
- Evaluation graph: score from White's view per ply for both engines, clipped at ±10 pawns, mate at the
  edge. Clicking a point goes to that move.
- Stepping through: arrow keys and a click in the move list or the graph show an earlier position with
  the analysis stored for the move played from it (arrows included); the board stops following the game
  and a "Live" button returns to it. Moves keep arriving in the list meanwhile.
- When the stream reports an error or the game ends, the page says so; a finished game shows the result
  and termination.

### Where the code lives (server)

| Package | Content |
|---|---|
| `live` | per-game state holders, PV validation and SAN conversion, the SSE endpoint, the game read API |
| `game` | from F02; publishes started, move and ended events that `live` subscribes to, writes `game_move` |
| `server/src/main/frontend` (not a Java package) | the React app, built into the jar's static resources |

`live` is fed by `game`, not by `link`: only `link` talks to clients, only `live` talks to spectators.

## Acceptance criteria

1. A `pv` line whose PV contains an illegal move is cut before it; a line for an old ply, or from the side
   that is not to move, is dropped; lines above the MultiPV setting and PV moves beyond `max-pv-length`
   are dropped. SAN of the kept PV is correct (checks, captures, promotion, castling, disambiguation).
2. A subscriber to a running game first gets a `snapshot` that contains every move so far, the clocks and
   the live analysis, then the following events in order. A subscriber to a finished game gets one
   `snapshot` and the stream completes. An unknown game gets 404.
3. A subscriber that reads slowly receives every `move`, `clocks` and `gameEnded`, and only the newest
   `pv` (StepVerifier with limited demand); the game and other subscribers are not slowed.
4. A heartbeat comment is sent after the configured interval without events (virtual time).
5. Each played move is stored in `game_move` with the analysis the moving engine had at that moment (or
   none), and `GET /api/games/{id}` returns it. A move played before the engine sent any `info` has no
   analysis.
6. The PGN carries `[%eval]` and `[%clk]` comments that chesslib reads back without error, and its moves
   and result are unchanged.
7. `GET /api/games` lists running and finished games, newest first, filtered by status and paged.
8. UI logic (Vitest): score to White's view and its formatting, arrow colour/width/opacity from lines
   (including mate scores and bounds), the expected-reply arrow, clock countdown, applying `snapshot`,
   `move`, `pv`, `clocks` and `gameEnded` to the page state, stepping back and returning to live.
9. The frontend build runs inside `./gradlew build`; the jar serves `/`, `/games/{id}` (fallback to
   `index.html`) and the assets.
10. End-to-end (Playwright, if Chromium runs on the llmb runners; otherwise by hand and described in
    `verification.md`): with a game fed into the server from a test, the game page shows the board, the
    moves, the clocks counting and arrows for the side to move, and follows a new move.
11. A real game between two clients with Stockfish at MultiPV 1, watched in a browser on a phone and a
    desktop, light and dark, is described in `verification.md` with screenshots.
12. `./gradlew build` is green in CI, with all ArchUnit rules unchanged and no test disabled. A new rule
    keeps `live` from depending on `link`.

## Decisions

- Every game is public in F03; access control arrives with accounts (F04) and tournaments (F05).
- The server validates PVs and converts them to SAN once, so every spectator gets clean data and a
  modified client cannot send the UI garbage. The browser does not need its own move validation for live
  data; chessops is used only to rebuild positions while stepping through.
- Only the side to move's analysis is live. Analysis of a position that is no longer on the board is
  meaningless and is dropped.
- The analysis stored per move is the last one before `bestmove`, the same thing chess GUIs show as the
  engine's evaluation of its move. It is stored as `jsonb`, since it is only read whole.
- PGN evaluations use the `[%eval]` and `[%clk]` comment commands, which Lichess, ChessBase and others
  read.
- The browser counts clocks down from the receipt of `clocks`; network delay towards spectators is not
  compensated. The server stays the only authority on time.
- chessground draws no dashed arrows, so the expected reply is drawn as a thin grey arrow instead.
- The UI is English only, without an i18n layer.

## Open questions

None. Answered by Peter on 2026-12-12: all games public in F03; game list and game page with board,
clocks, move list and analysis panels, responsive, light and dark; arrows for the side to move by rank and
score gap, with a toggle and the expected reply; analysis stored per move with an evaluation graph,
stepping through and PGN comments; stepping back during a live game with a "Live" button; Vitest and
StepVerifier, Playwright only if Chromium runs on the runners; English UI.
