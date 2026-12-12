# F06: Interrupted games: replacement games and resuming

- **Status:** draft
- **Repositories:** server, client, protocol (the spec lives here, in server)
- **Builds on:** F04 (tournaments, absence, restart replays the interrupted game), F09 (limits, greedy
  schedule across rounds, protocol 0.5) and F10 (the client starts offline and connects from its web UI).
  F05 (accounts) later adds who may resume a game.

## Goal

An interruption no longer throws a game away. When the **server** stops or crashes, every running game is
kept as far as it went and is continued automatically, first, as a replacement game from the current
position. When a **client** loses its connection, its game goes on as long as the client is back in time:
its clock keeps running, and a client that returns and moves before the window closes simply plays on. If it
is away too long, the game is stopped at the current position and can be resumed from there in the games
overview while the tournament runs (Peter, 2026-12-12). Clients reconnect by themselves after a connection
they had made is lost.

## Scope

In:

- Server: writing each running game's position and clocks as it is played; a shutdown hook that interrupts
  the running games and closes every client with 1012 (service restart); replacement games from the
  interrupted position, scheduled before any pending game.
- Server: a client's lost connection during a game no longer loses the game at once: a window of 5 % of the
  clock, then the game is stopped at its position; resuming it from the games overview.
- Protocol 0.6: the seats a client still holds in `engines`, `assign` with `resume`.
- Client: reconnecting by itself after a connection it had made is lost; keeping its seats (engine process,
  a found `bestmove`) for a while; playing on when the server takes the seat up again.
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
- **Replacement game:** a new game of the same pairing that starts from the interrupted part's final
  position (FEN) with the clocks it had then. Its result is the pairing's result. A pairing may have several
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
2. stops every running game with a new arbiter input `Interrupt`: no clock is charged for the stop; the side
   to move keeps the time it had when its `go` was sent;
3. stores each as an interrupted part and sets its pairing to `interrupted` with the current FEN and clocks;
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
- The game waits for the absent client for at most **5 % of the time control's initial time** from the loss
  (15 s at 5 minutes, 3 s at 1 minute), but never longer than its clock: its flag falling first is a time
  forfeit as always.
- If the client is back in time, the game simply goes on (see "Taking up a held seat"): it makes its move,
  or, if it was disconnected during the opponent's turn, it gets the opponent's move with the next `go`.
- If the window passes, the game is **stopped at its current position**: stored as an interrupted part, the
  pairing `interrupted` with the FEN and the clocks (the absent side's clock less the window). It is not
  continued automatically: it waits for a resume.

### Resuming in the games overview

While its tournament is `running`, an `interrupted` pairing that a client interruption stopped shows a
**Resume** button on the games list, the game page and the tournament page. `POST
/api/tournaments/{id}/pairings/{round.board.game}/resume` records the resume.

- Until F05 there are no users: one resume continues the game.
- With F05 (recorded here for later): if both clients belong to the same user, that user's resume continues
  the game; if they belong to different users, each of the two must resume, and the page shows who has.

A resumed pairing becomes a replacement game, scheduled like one interrupted by the server.

An interrupted pairing that is not resumed keeps the tournament running. If an entrant of an interrupted
pairing is withdrawn (absence, removed, lost capability), the pairing is scored as a forfeit for the
withdrawn side, or 0-0 when both are withdrawn (F04 forfeit rules).

### Scheduling replacement games first

The schedule (F09) treats replacement games before every pending game, in the order tournaments started and
then in playing order. A replacement game starts when the clients of both entrants are connected and its
cost fits their limits, as any game; it is a new game for the clients (`assign` with the FEN as `startFen`
and the clocks of the pairing as `timeControl.initialMs` per side, see protocol).

### Protocol 0.6

All optional, so a 0.5 peer ignores them:

| Message | Field | Meaning |
|---|---|---|
| `engines` | `seats` | the seats (`gameId`, `color`) the client still holds from a lost connection |
| `assign` | `resume` | true: take up the held seat of this `gameId` and `color` again |
| `assign` | `whiteMs`, `blackMs` | the clocks a replacement game starts with, when they differ from `initialMs` |

### Taking up a held seat

When a client signs in again and reports held seats, the server answers each one:

- its game is still waiting for this client: `assign` with `resume: true`, then, when it is the client's
  turn, `go` with all moves and the current clocks; the client answers `ready` at once without restarting
  the engine. If its engine already found a `bestmove` for exactly these moves, it sends it at once; if it is
  still searching them, it goes on searching; otherwise it searches as for any `go`. The server charges the
  time from the original `go`, as the clock ran (lag credit as in ADR 0014 on the client's `engineTimeMs`);
- otherwise (the window passed, or the server restarted): `end` with `aborted`, and the client quits the
  engine.

A seat the opponent's client holds while the absent one comes back needs nothing: it keeps its connection.

### Client: reconnecting

The F10 rule "connecting is always done by hand" stays for the **first** connect of each run: the client
starts offline. Once a connection made by hand has been signed in, the client reconnects by itself when that
connection is lost:

- on close 1012, on any other close or error not listed below, and on a connection that cannot be opened;
- not after a disconnect from the UI, a refusal (4000 to 4004) or an incompatible protocol;
- at once, then after 1 s, doubling to at most 30 s, each with up to 20 % jitter, until it is signed in again
  or the user presses Disconnect; the number of attempts is not limited;
- with the engines and limits of the settings at the moment of the attempt.

While reconnecting, the client keeps its seats for `bestnode.reconnect.seat-grace` (default 2 min): the
engine process keeps running, a search finishes and its `bestmove` and `engineTimeMs` are held; `info` lines
are dropped. Held seats count against `loaded` and `busy`. A seat ends (engine quit) when the grace runs out,
when the server answers it with `end`, or when the user disconnects.

On the server, a client that signs in while an older connection of the same name is still open (the server
has not noticed the loss yet) replaces it: the old connection is closed with 4005 `replaced` instead of
refusing the new one with 4003. This is what makes a quick return within the 5 % window possible.

### Web UI

- Server: status `interrupted` in the games list, the game page ("Interrupted at move 34: the server
  restarted" or "... white's client lost its connection") and the tournament page, with the Resume button
  where it applies; a replacement game links to its interrupted parts and they to it. While a client is away
  within its window, the game page shows "white's client is reconnecting" with the window counting down.
  New game-stream event `interrupted`; the tournament stream sends `pairing` as for any status change.
- Client: the connection state `reconnecting`, with attempt number, next attempt and the last error, a
  Disconnect button that stops reconnecting, and held seats on the status page as "waiting for the server".

## Acceptance criteria

1. Every running game has a `running_game` row with its current FEN, clocks and moves after each move; the
   row is gone when the game ends (embedded database test).
2. Stopping the application context during a tournament game (embedded database, fake clients) stores the
   game as an interrupted part (`aborted`, not counted), sets the pairing `interrupted` with FEN and clocks,
   charges no clock for the stop, closes the clients with 1012, and blocks no thread.
3. After a new start on the same database, the replacement game is scheduled before every pending game and
   starts by itself when both clients are back, from the stored FEN and clocks; its result counts; its PGN
   has `SetUp`/`FEN` and names the interrupted part. A `running_game` left by a killed server is handled the
   same way.
4. Client lost while the server runs, in virtual time: back and moving within 5 % of the initial time, the
   game goes on with the clock having run; disconnected during the opponent's turn and back in time, it gets
   the opponent's move; flag falling within the window is a time forfeit; window passed: the pairing is
   `interrupted` at the current FEN and is not continued without a resume.
5. Resume: the endpoint turns an interrupted pairing into a replacement game that is played first; it is
   refused (409) for a tournament that is not running or a pairing that is not interrupted; a withdrawn
   entrant scores the interrupted pairing as a forfeit.
6. A new sign-in of a client name that is still connected replaces the old connection (4005).
7. Protocol 0.6: held seats in `engines` are answered with `assign` + `resume` or `end`; a held `bestmove`
   is sent after the resumed `go` without restarting the engine; replacement games carry `startFen` and
   the clocks; a 0.5 client still plays replacement games; codec tests cover the new fields.
8. Client: reconnects with the described backoff after a lost connection it had made; not after a UI
   disconnect, a refusal or an incompatible protocol; stays offline at start; held seats end when the grace
   runs out, on `end`, or on disconnect.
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
- **5 % of the initial time** as the window for a client's return (Peter, 2026-12-12); the clock keeps
  running meanwhile, so waiting costs only the absent side.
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

1. **What "5 % der Uhr" is measured on.** Recommended: 5 % of the time control's initial time (one fixed
   window per game, e.g. 15 s at 5+0). Alternative: 5 % of the absent side's remaining time at the loss.
2. **Clocks of a replacement game after a server interruption.** Recommended: as they were when the side to
   move got its `go` (the server's outage is charged to no one). After a client interruption: the absent
   side's clock less the time it was away.
3. **An interrupted pairing that nobody resumes.** Recommended: the tournament waits (it cannot finish with
   a pairing open) until it is resumed, an entrant is withdrawn (then forfeit), or the tournament is
   cancelled. Alternative: score it 0-0 after a time.
4. **Seat grace on the client.** 2 minutes by default: long enough for a network outage within the 5 %
   window of slow games, short enough not to keep engines running for nothing. Recommended as written.
