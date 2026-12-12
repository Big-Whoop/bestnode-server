# F06: Interrupted games: replacement games and resuming

- **Status:** approved when this pull request is merged
- **Repositories:** server, client, protocol (the spec lives here, in server)
- **Builds on:** F04 (tournaments, absence, restart replays the interrupted game), F09 (limits, greedy
  schedule across rounds, protocol 0.5) and F10 (the client starts offline and connects from its web UI).
  F05 (accounts) later adds who may resume a game.

## Goal

An interruption no longer throws a game away. When the **server** stops or crashes, every running game is
kept as far as it went and is continued automatically, first, as a replacement game from the current
position. When a **client** loses its connection, its game goes on as long as the client is back in time:
its clock keeps running, and a client that returns and moves before the window closes simply plays on. If it
is away too long, the game is stopped at the position before the interrupted half-move and can be resumed
from there in the games overview while the tournament runs (Peter, 2026-12-12). Clients reconnect by
themselves after a connection they had made is lost.

## Scope

In:

- Server: writing each running game's position and clocks as it is played; a shutdown hook that interrupts
  the running games and closes every client with 1012 (service restart); replacement games from the
  interrupted position, scheduled before any pending game.
- Server: a client's lost connection during a game no longer loses the game at once: a window of 5 % of the
  absent side's remaining time, then the game is stopped; resuming it from the games overview; the
  tournament setting `overtime` for interrupted games that are not resumed.
- Protocol 0.6: the clocks a replacement game starts with, in `assign`.
- Client: reconnecting by itself after a connection it had made is lost. It keeps no engine across a lost
  connection: engines quit on the loss, as today, and start again from the position the server sends.
- Web UI (server): status `interrupted` and the resume button; client web UI: state `reconnecting`.
- F06's backlog row narrows to this; see "Decisions".

Not in:

- Owners and permissions for resuming (same user: one click, different users: both click): F05. Until then
  there are no users, so one click in the open UI resumes (as everything in the F04 UI is open).
- Several server instances or a hand-over between two running servers: the server stays a single instance.
- Adjourning or pausing a game by hand; moving a game to another client.
- Connecting automatically when the client starts: it still starts offline (F10).

## Behaviour

### Words

- **Interrupted part:** the moves of a game up to an interruption. It is stored like a finished game with the
  termination `aborted` and does not count; its PGN stays available.
- **Interrupted half-move:** the half-move the side to move was thinking about when the game was
  interrupted. Its search is lost.
- **Replacement game:** a new game of the same pairing that starts from the position **before the
  interrupted half-move** (FEN) with both clocks **as they were before it**, that is, as in the last `go`
  (Peter, 2026-12-12). Both engines start fresh from that FEN. The server's outage or the client's absence
  is charged to no one in it. Its result is the pairing's result. A pairing may have several
  interrupted parts; the PGN of each part names the part before it.

### Running games are written as they are played

A Flyway migration adds `running_game`: the game id, tournament, pairing (round, board, game), start FEN,
`started_at`, the current FEN and both clocks, the side to move, and the moves so far (the fields of
`game_move`). It is written when the game starts and after every move; a failed write is logged at ERROR and
does not stop the game. When the game ends, the game is stored in `game` and `game_move` as before and the
row is deleted in the same transaction. `game` gains `continues` (the id of the interrupted part a
replacement game continues, or null). `tournament_game.status` gains `interrupted`, with the FEN and the two
clocks to continue from.

### Server interruption

**Shutdown.** The server enables Spring Boot's graceful shutdown. `TournamentDirector` stops in a phase
before the web server (SmartLifecycle `stop(Runnable)`, without blocking) and:

1. stops starting games and stops the absence timers;
2. stops every running game with a new arbiter input `Interrupt`;
3. stores each as an interrupted part and sets its pairing to `interrupted` with the FEN and clocks before
   the interrupted half-move;
4. publishes it on the game and tournament streams;
5. lets `link` close every client with **1012** and the reason `the server restarts`.

The whole stop is bounded by `bestnode.shutdown.timeout` (default 10 s); what is not written by then counts
as a crash.

**Crash.** At start, a `running_game` row (the server did not stop cleanly) is stored as an interrupted part
from its last written move, and its pairing becomes `interrupted`, the same as after a shutdown. A pairing
that is `playing` without a row (from before this feature) is replayed from the start, as in F04.

**Continuing.** A pairing interrupted by the server is scheduled again **automatically**, as a replacement
game. No one has to click.

### Client interruption

When a client loses its connection during a game, the game is not lost at once (this replaces F04's
"losing the connection during a game loses it by `abandoned`"):

- The clocks run as always: the absent side's clock runs while it is to move; when the opponent is to move,
  the opponent plays on and its move is kept for the absent side.
- The game waits for the absent client for at most **5 % of the absent side's remaining time** at the loss
  (Peter, 2026-12-12): 9 s with 3 minutes left, 1.5 s with 30 s left. The window is shorter than the clock,
  so the flag cannot fall inside it; a flag that falls later because the side used up its time is a time
  forfeit as always.
- If the client is back in time, the game simply goes on (see "Coming back in time"): it makes its move, or,
  if it was disconnected during the opponent's turn, it gets the opponent's move with the next `go`.
- If the window passes, the game is **stopped**: stored as an interrupted part, the pairing `interrupted`
  with the FEN and clocks before the interrupted half-move. When the absent side lost the connection during
  the opponent's turn and the opponent has moved since, the opponent's move stands and the interrupted
  half-move is the absent side's. It is not continued automatically: it waits for a resume.

### Resuming in the games overview

While its tournament is `running`, an `interrupted` pairing that a client interruption stopped shows a
**Resume** button on the games list, the game page and the tournament page. `POST
/api/tournaments/{id}/pairings/{round.board.game}/resume` records the resume.

- Until F05 there are no users: one resume continues the game.
- With F05 (recorded here for later): if both clients belong to the same user, that user's resume continues
  the game; if they belong to different users, each of the two must resume, and the page shows who has.

A resumed pairing becomes a replacement game, scheduled like one interrupted by the server.

By default an interrupted pairing must be resumed while the tournament runs, that is, before its last other
game has ended. A tournament can give interrupted games more time with the new setting `overtime` (Peter,
2026-12-12):

| Setting | Range | Default |
|---|---|---|
| `overtime` | 0 to 7 days | 0 |

When every other pairing is done, the tournament waits `overtime` for the interrupted pairings still open.
A pairing not resumed by then (at once with the default 0) is scored as a forfeit for the side whose client
interrupted it; then the tournament finishes. If an entrant of an interrupted pairing is withdrawn earlier
(absence, removed, lost capability), the pairing is scored as a forfeit for the withdrawn side, or 0-0 when
both are withdrawn (F04 forfeit rules). Replacement games after a server interruption start by themselves
and are not affected.

### Scheduling replacement games first

The schedule (F09) treats replacement games before every pending game, in the order tournaments started and
then in playing order. A replacement game starts when the clients of both entrants are connected and its
cost fits their limits, as any game; it is a new game for the clients (`assign` with the FEN as `startFen`
and the clocks of the pairing as `timeControl.initialMs` per side, see protocol).

### Protocol 0.6

All optional, so a 0.5 peer ignores them:

| Message | Field | Meaning |
|---|---|---|
| `assign` | `whiteMs`, `blackMs` | the clocks a replacement game starts with, when they differ from `initialMs` |

An older client that ignores them only shows a wrong clock; `go` carries the real clocks anyway.

### Coming back in time

The client keeps no engine across a lost connection (Peter, 2026-12-12): its engines quit when the
connection ends, as today. When it signs in again within the window, the server assigns its seat again
(`assign` with the same `gameId` and `color`, the game's start FEN and the clocks now); the client starts the
engine as for a new seat and answers `ready`. When it is its turn, it gets `go` with all moves since the
start FEN, so the engine knows the game's history. The time the absent side's clock ran stays charged: the
server measures the half-move from the original `go` (lag credit as in ADR 0014). The opponent's seat is
untouched; it keeps its connection and its engine.

### Client: reconnecting

The F10 rule "connecting is always done by hand" stays for the **first** connect of each run: the client
starts offline. Once a connection made by hand has been signed in, the client reconnects by itself when that
connection is lost:

- on close 1012, on any other close or error not listed below, and on a connection that cannot be opened;
- not after a disconnect from the UI, a refusal (4000 to 4004) or an incompatible protocol;
- at once, then after 1 s, doubling to at most 30 s, each with up to 20 % jitter, until it is signed in again
  or the user presses Disconnect; the number of attempts is not limited;
- with the engines and limits of the settings at the moment of the attempt.

On the server, a client that signs in while an older connection of the same name is still open (the server
has not noticed the loss yet) replaces it: the old connection is closed with 4005 `replaced` instead of
refusing the new one with 4003. This is what makes a quick return within the 5 % window possible.

### Web UI

- Server: status `interrupted` in the games list, the game page ("Interrupted at move 34: the server
  restarted" or "... white's client lost its connection") and the tournament page, with the Resume button
  where it applies; a replacement game links to its interrupted parts and they to it. While a client is away
  within its window, the game page shows "white's client is reconnecting" with the window counting down.
  New game-stream event `interrupted`; the tournament stream sends `pairing` as for any status change.
- Client: the connection state `reconnecting`, with attempt number, next attempt and the last error, and a
  Disconnect button that stops reconnecting.

## Acceptance criteria

1. Every running game has a `running_game` row with its current FEN, clocks and moves after each move; the
   row is gone when the game ends (embedded database test).
2. Stopping the application context during a tournament game (embedded database, fake clients) stores the
   game as an interrupted part (`aborted`, not counted), sets the pairing `interrupted` with the FEN and
   clocks before the interrupted half-move, closes the clients with 1012, and blocks no thread.
3. After a new start on the same database, the replacement game is scheduled before every pending game and
   starts by itself when both clients are back, from the stored FEN and clocks; its result counts; its PGN
   has `SetUp`/`FEN` and names the interrupted part. A `running_game` left by a killed server is handled the
   same way.
4. Client lost while the server runs, in virtual time: back and moving within 5 % of its remaining time, the
   game goes on with its clock having run and a freshly started engine; disconnected during the opponent's
   turn and back in time, it gets the opponent's move; window passed: the pairing is `interrupted` at the
   FEN and clocks before the interrupted half-move and is not continued without a resume.
5. Resume: the endpoint turns an interrupted pairing into a replacement game that is played first; it is
   refused (409) for a tournament that is not running or a pairing that is not interrupted; a withdrawn
   entrant scores the interrupted pairing as a forfeit; with every other pairing done, an unresumed pairing
   is scored as a forfeit for the interrupting side after `overtime` (at once with 0) and the tournament
   finishes.
6. A new sign-in of a client name that is still connected replaces the old connection (4005).
7. Protocol 0.6: replacement games carry the FEN as `startFen` and the clocks; a 0.5 client still plays
   replacement games and a re-assigned seat; codec tests cover the new fields.
8. Client: reconnects with the described backoff after a lost connection it had made; not after a UI
   disconnect, a refusal or an incompatible protocol; stays offline at start; its engines quit when the
   connection is lost.
9. UI: `interrupted` with the Resume button, the links between parts, the reconnect countdown on the game
   page; `reconnecting` in the client UI.
10. `./gradlew build` green in both repositories in CI, the ArchUnit rules unchanged or added to, no test
    disabled.
11. By hand, recorded in `verification.md`: a local server and two Stockfish clients play a tournament game;
    (a) the server is stopped (SIGTERM) and started again: both clients reconnect by themselves and the
    replacement game starts first from the interrupted position; (b) one client's network is cut for less
    than the window: the game goes on; (c) cut for longer: the game is interrupted, resumed with the button
    and finished. Repeated (a) once on the dev server with `bestnode-dev-update`.

## Decisions

- **Replacement games from the FEN** (Peter, 2026-12-12) rather than continuing the same game: a new game is
  a game like every other for clients, arbiter and spectators, and needs no special clock rules. The
  interrupted parts stay as `aborted` games so that nothing played is lost.
- **Repetitions across an interruption do not count**: a FEN carries the halfmove clock for the 50-move
  rule but not the earlier positions, so a threefold repetition starts counting anew in the replacement
  game.
- **Positions are written as they are played**, not only by the shutdown hook, so that a crash, an
  out-of-memory kill or a stop beyond the timeout also leaves a position to continue from. The cost is one
  small write per move.
- **5 % of the remaining time** as the window for a client's return (Peter, 2026-12-12); the clock keeps
  running meanwhile, so waiting costs only the absent side, and the window shrinks as the game gets tight.
- **The client keeps no engine across a lost connection** (Peter, 2026-12-12): engines start fresh from the
  position the server sends, so nothing on the client survives a loss and no move found offline is ever
  played.
- **Unresumed interrupted pairings**: resumed within the tournament by default; the tournament's `overtime`
  can give them more time, then they are forfeits for the interrupting side (Peter, 2026-12-12).
- **Auto-reconnect only after a connection made by hand** keeps F10's rule that a client never connects on
  its own at start. F10's decision "a lost connection is not reconnected" is replaced by this.
- **A new sign-in replaces a stale connection** (4005) instead of being refused (4003), because the server
  may notice a lost TCP connection only after the client is already back.
- **Close code 1012** (service restart, RFC 6455 registry) tells the client that the server is coming back.
- **F06 is this feature.** The backlog's F06 "Robustness" (reconnects, lost clients, time forfeits, crash
  handling) becomes "Interrupted games": reconnects, lost clients and crashes are covered here, time
  forfeits exist since F02. An ADR (0021) records replacement games, the 5 % window and reconnecting.
- **The server stays one instance**: a deployment stops the old server before it starts the new one. The dev
  deployment in nixos-infra is checked for this during the build; changing it would be an infrastructure
  change for Peter.

## Open questions

None; answered by Peter on 2026-12-12.
