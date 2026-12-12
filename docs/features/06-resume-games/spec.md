# F06: Resume games after a server restart

- **Status:** draft
- **Repositories:** server, client, protocol (the spec lives here, in server)
- **Builds on:** F04 (tournaments, absence, restart replays the interrupted game), F09 (limits, greedy
  schedule across rounds, protocol 0.5) and F10 (the client starts offline and connects from its web UI).

## Goal

A restart of the server no longer costs a running game. The server remembers every running game as it is
played and, when it is stopped, suspends the games and tells the clients that it is restarting. The clients
keep their engines, reconnect on their own and keep searching while the server is away. When the server is
back, the suspended games are resumed first, from the position and clocks where they stopped; a move the
engine to move found during the outage is accepted with the time the client measured for it (Peter,
2026-12-12). Updating the dev server after a merge (`bestnode-dev-update`) then only pauses the tournaments.

## Scope

In:

- Server: writing each running game's moves as they are played; a shutdown hook that suspends running games
  and closes every client with 1012 (service restart); resuming suspended games after the start, before any
  pending game; game and tournament status `suspended` in the API, the streams and the UI.
- Crashes: because the moves are written as they are played, a game interrupted by a crash or a kill is
  resumed the same way; only the hook's clean close is missing then.
- Protocol 0.6: `assign` for a resumed game.
- Client: reconnecting by itself after a connection that it had made is lost; keeping its seats (engine
  processes, a found `bestmove`) while it is reconnecting; resuming them when the server assigns them again.
- Client web UI: the state `reconnecting` and the seats it holds.
- F06's backlog row narrows to this; see "Decisions".

Not in:

- A client that loses its connection while the server keeps running: see open question 1. Until it is
  decided, such a loss still loses the game by `abandoned` (F04), but the client reconnects and keeps playing
  the tournament.
- Several server instances or a hand-over between two running servers: the server stays a single instance,
  and a new one starts after the old one has stopped.
- Pausing a game by hand, adjourning, or moving a game to another client.
- Connecting automatically when the client starts: it still starts offline (F10); see "Client".

## Behaviour

### Running games are written as they are played

A Flyway migration adds `running_game`: the game id, tournament, pairing (round, board, game), the game's
setup (players, client and engine names, start FEN, time control, MultiPV, Ponder, round label), `started_at`,
status (`playing`, `suspended`), `suspended_at`, and the moves played so far as JSON, each with the fields of
`game_move` (UCI, SAN, think time, clock after the move, lag credit, analysis). It is written when the game
starts and after every move, in the same order as the moves; a failed write is logged at ERROR and does not
stop the game. When the game ends, the finished game is stored in `game` and `game_move` as before and its
`running_game` row is deleted in the same transaction.

`tournament_game.status` gains `suspended`.

### Shutdown

The server enables Spring Boot's graceful shutdown. `TournamentDirector` stops in a phase before the web
server (SmartLifecycle, `stop(Runnable)`, without blocking) and:

1. stops starting games and stops the absence timers;
2. suspends every running game: the `GameRunner` gets a new input `Suspend`; the arbiter stops its timers,
   records nothing against any clock and ends the game run without a result; its `running_game` row and
   pairing become `suspended`, with `suspended_at`;
3. publishes `suspended` on the game and tournament streams;
4. lets `link` close every client connection with **1012** and the reason `the server restarts`.

A `bestmove` that arrives before step 2 for a game is played as usual. The whole stop is bounded by
`bestnode.shutdown.timeout` (default 10 s); what is not written by then is lost like in a crash (the last
written move stands). Clients do not get `end` for a suspended game.

### Start

At start, `TournamentDirector` loads the state as in F04 and, in addition, every `running_game`:

- `suspended`: the game stays suspended;
- `playing` (the server did not stop cleanly): it becomes `suspended` with `suspended_at` = the start time.

The F04 rule "a game that was `playing` is aborted and replayed" applies only to a pairing that is `playing`
without a `running_game` row (a game from before this feature). Absence timers start again from the start,
as in F04.

### Resuming first

A suspended game is resumed as soon as the clients of both its entrants are connected and have announced
the engines of the game. The schedule (F09) treats suspended games before every pending game, in the order
tournaments started and then in playing order, and:

- a suspended game's cost (ADR 0019) counts against the limits of each of its clients that is connected,
  also while the other is not back yet, so that its machine is not given another game in the meantime (its
  engine may still be searching);
- a suspended game is never refused for limits: it held its cost before the restart.

If an entrant of a suspended game is withdrawn (absence, removed by hand, lost capability), the game ends:
lost by `abandoned` for the withdrawn side, or `aborted` without a result when both are withdrawn. It is
stored with its moves and PGN like any finished game, and counts like one.

### Resuming a game: protocol 0.6

The server sends both seats `assign` again, with the same `gameId` and `color` and the new optional field
`resume: true` (an older client ignores the field and treats it as a new game). Then:

| Client | On `assign` with `resume` |
|---|---|
| holds the seat (same `gameId`, `color`) | answers `ready` at once; the engine keeps running |
| does not hold it (restarted, or its grace ran out) | starts the engine as for a new seat, `ready` after the handshake |

Once both are ready, the server sends the side to move `go` with all moves so far and the clocks **as they
were when the interrupted ply began** (the outage is not charged by the server). The client of the side to
move:

- holds a `bestmove` its engine found for exactly these moves during the outage: sends it at once, with
  `engineTimeMs` measured from the original `go`;
- is still searching exactly these moves: keeps searching and sends `bestmove` with `engineTimeMs` from the
  original `go`;
- otherwise: searches as for any `go`.

For the first move after a resume, the arbiter charges the side exactly the `engineTimeMs` the client
reports, without lag credit and without its own measured time; if it exceeds the side's remaining time, the
flag fell (`time forfeit`). Its deadline runs from the resumed `go` with the remaining time plus the usual
lag allowance. From the next ply on, clocks work as before (ADR 0014). The side not to move keeps pondering
if it was; the next `go` decides `ponderhit` or `stop` as in F04.

`ready-timeout` applies to a resumed game as to a new one; a side that is not ready in time loses by
`abandoned` (unchanged F02 rule).

### Client: reconnecting

The F10 rule "connecting is always done by hand" stays for the **first** connect of each run: the client
starts offline. Once a connection made by hand has been signed in (the server answered `hello`), the client
reconnects by itself when that connection is lost:

- on close 1012, on any other close or error not listed below, and on a connection that cannot be opened;
- not on a disconnect from the UI, on a refusal (4000 to 4004) or an incompatible protocol: these end in
  `refused` or `offline` as in F10;
- after 1 s, then doubling to at most 30 s, each with up to 20 % jitter, until it is signed in again or the
  user presses Disconnect; there is no limit on the number of attempts;
- with the engines and limits of the settings at the moment of the attempt (a changed engine is announced
  then, as in F10).

While reconnecting, the client keeps every seat it holds for `bestnode.reconnect.seat-grace` (default
10 min, from the loss): its engine process keeps running, a searching engine finishes its search, and its
`bestmove` with the measured `engineTimeMs` is held; `info` lines are dropped. Held seats count against
`loaded` and `busy` as before. When the grace runs out, or the user disconnects, the seats' engines quit.
After signing in again, a held seat that the server does not assign again within the grace is ended the same
way. A user's "disconnect after games" while reconnecting stops reconnecting and ends the held seats.

### Client web UI

The connection state gains `reconnecting`, with the attempt number, the time of the next attempt and the last
error, and a Disconnect button that stops reconnecting. The status page lists held seats as
"waiting for the server" with the game's link. Both come over the existing SSE stream.

### Spectators

`GameStatus` gains `suspended`. The game stream sends `suspended` (with `suspendedAt`) and, on resume, a new
`snapshot`; the game page shows "Suspended: the server restarted" and the clocks stopped, and the games list
and tournament page show the game as suspended. The tournament stream sends `status` for its pairings as for
any status change. While a game is suspended, its page is served from `running_game` (moves, clocks, the last
analysis), so a spectator after the restart sees the game as far as it went.

## Acceptance criteria

1. Every running game has a `running_game` row with all its moves after each move; the row is gone and the
   game is in `game` and `game_move` when it ends (embedded database test).
2. Stopping the application context during a tournament game (embedded database, fake clients) suspends the
   game: the pairing and row are `suspended`, no clock is charged for the stop, the clients are closed with
   1012, and the stop takes no thread (`DroppedSignalsExtension`, BlockHound or the ArchUnit rules as
   today); a stop that exceeds `bestnode.shutdown.timeout` still ends.
3. After a new start on the same database with both clients back, the suspended game is resumed before any
   pending game, both seats get `assign` with `resume`, and `go` carries all moves and the clocks at the start
   of the interrupted ply; the game finishes and the tournament goes on.
4. A `bestmove` that the client held from the outage is accepted with its `engineTimeMs`: the side's clock
   is charged exactly that time; a reported time beyond the remaining time is a time forfeit.
5. A `running_game` left `playing` (a killed server) is resumed like a suspended one.
6. While one client of a suspended game is back and the other is not, the returned client gets no other
   game within its limits; when the absent entrant is withdrawn, the suspended game ends lost by `abandoned`
   for it and is stored with its moves.
7. Client: after a lost connection made by hand it reconnects with the backoff described; it does not
   reconnect after a disconnect from the UI, a refusal or an incompatible protocol; it stays offline at start.
8. Client: a held seat whose engine finishes its search during the outage sends that `bestmove` with the
   time measured from the original `go` after the resumed `go`; a held seat answers a resumed `assign` with
   `ready` without restarting the engine; a seat not held starts the engine and plays from the moves of `go`;
   held seats end when the grace runs out or the user disconnects.
9. UI and streams: `reconnecting` with attempt and next try in the client UI; `suspended` on the game page,
   the games list and the tournament page, and the game page shows a suspended game's moves after a restart.
10. Protocol 0.6: an older client (0.5) ignoring `resume` still plays a resumed game from the moves of `go`;
    the codec tests cover the new field.
11. `./gradlew build` green in both repositories in CI, the ArchUnit rules unchanged or added to, no test
    disabled.
12. By hand, recorded in `verification.md`: a local server and two Stockfish clients play a tournament
    game; the server is stopped during the game (SIGTERM) and started again after a minute; both clients
    reconnect by themselves, the game continues from where it stopped, a move found during the outage is
    played with its reported time, and the tournament finishes. Repeated once on the dev server with
    `bestnode-dev-update`.

## Decisions

- **Moves are written as they are played**, not only by the shutdown hook. The hook alone would lose every
  game on a crash, an out-of-memory kill or a timeout of the stop; writing each move makes the hook's job
  small (mark suspended, close with 1012) and covers crashes too. The cost is one small write per move.
- **The client's time counts for the move across the outage** (Peter, 2026-12-12): for that one ply the
  server trusts `engineTimeMs` entirely, because it cannot measure a search it was not there for. A client
  could claim less time than it used; that is the same trust a client already has within the lag credit, and
  clients are known by token.
- **Clocks stop while the server is down.** The server does not charge the outage to anyone; only the
  reported engine time counts.
- **Auto-reconnect only after a connection made by hand** keeps F10's rule that a client never connects on
  its own at start, while a restart of the server no longer needs anyone at the client machines. The F10
  decision "a lost connection is not reconnected" is replaced by this.
- **Close code 1012** (service restart, RFC 6455 registry) tells the client that the server is coming back;
  the client treats every other loss the same way, so a crash also brings it back.
- **Suspended games go first and keep their machines**, so that a resumed engine never shares its machine
  with another game and a suspended game cannot be crowded out by pending ones.
- **F06 is this feature.** The backlog's F06 "Robustness" (reconnects, lost clients, time forfeits, crash
  handling) becomes "Resume games": reconnects and crashes are covered here, time forfeits exist since F02,
  and a client lost while the server runs is open question 1. An ADR (0021) records resuming, the client's
  time across the outage and reconnecting.
- **The server stays one instance**: a deployment must stop the old server before it starts the new one, or
  two servers would play the same game. The dev deployment in nixos-infra is checked for this during the
  build; changing it, if needed, is an infrastructure change for Peter.

## Open questions

1. **A client that loses its connection while the server keeps running.** Today it loses the game by
   `abandoned`. With reconnecting and held seats, the same resume could apply: the game is suspended for
   both sides (the opponent's clock stops too) until the client is back, at most `absentTimeout` (10 min by
   default), then lost by `abandoned`. A new sign-in with the same client name would then replace a stale
   connection instead of being refused with 4003. Recommended: include it here, because the client side is
   the same and a short network outage should not cost a game; the alternative is to keep `abandoned` and
   decide later.
2. **Seat grace on the client.** 10 minutes by default, so that a dev update (build and start) fits?
   Recommended as written; the server's `absentTimeout` stays independent.
3. **Shutdown timeout.** 10 s for suspending and closing, inside Spring's default 30 s per phase and
   Kubernetes' default 30 s grace? Recommended as written.
