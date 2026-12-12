# 0021: Interrupted games: replacement games, the 5 % window and reconnecting

- **Status:** accepted; the 5 % window, the Resume, `overtime` and "keeps no engine" superseded by
  [0022](0022-disconnects-on-the-clock.md)
- **Date:** 2026-12-12
- **Decided by:** Peter (spec F06, `docs/features/06-resume-games/spec.md`)
- **Supersedes:** "a game interrupted by a restart is played again" (F04) and, in the client, F10's "a lost
  connection is not reconnected"

## Context

Until F06 a game whose client lost its connection was abandoned, and a game cut off by a server restart was
played again from its start position. A restart threw away work; a short network glitch lost a game. Peter
first thought of resuming games with move times the client reports, then decided on what follows.

## Decision

- **Replacement games.** A game that is interrupted continues as a new game from the FEN and the clocks before
  the interrupted half-move. The part played so far is stored as a game without a result (`*` in its PGN,
  termination `aborted`), and the replacement links to it (`game.continues`). A game the server interrupted
  (shutdown or crash) is resumed at once and played before any other game of its clients.
- **Positions per move.** Each running game keeps its current FEN, clocks and moves in `running_game` and
  `running_game_move`, written after each move, so that even a crash leaves the position to continue from.
  The shutdown hook (`bestnode.shutdown.timeout`, default 10 s) interrupts the running games, waits for the
  writes and closes the clients with 1012.
- **The 5 % window.** When a client loses its connection the clock keeps running, and the game waits for it
  at most 5 % of the absent side's remaining time. A client back in time simply plays on with fresh engines.
  After the window the game is interrupted, its pairing becomes `interrupted` and waits for a Resume in the
  UI (until F05 one click; with F05 each user of the two clients). Unresumed games are forfeited by the
  interrupting side once the tournament's other games are over, after the new setting `overtime` (0 to 7
  days, default 0).
- **Replacing a stale connection.** A sign-in under a name whose old connection is still open replaces it;
  the old one is closed with 4005 `replaced` instead of refusing the new one with 4003.
- **Protocol 0.6.** `assign` carries `whiteMs` and `blackMs` for a game that does not start with the time
  control's clocks. A 0.5 client still plays it: the clocks come with each `go`.
- **Reconnecting clients.** A client never connects by itself at start (F10). Once a connection made by hand
  is signed in, it reconnects by itself when it is lost: at once, then from 1 s doubling to 30 s with up to
  20 % jitter, until it is signed in or the user disconnects; not after a refusal (4000 to 4005) or an
  incompatible protocol. It keeps no engine across a lost connection.
- **One server instance.** The running games of the database belong to the one server that runs; two
  instances on one database would interrupt each other's games.

## Consequences

- A game can have several parts; their moves are stored per part, and the PGN of a replacement starts with
  `[FEN]`, `[SetUp]` and a comment naming the part it continues.
- A client whose connection is lost reconnects even while the user is away; Disconnect stops it. A client
  replaced by another of the same name (4005) does not reconnect, or two clients would replace each other.
- The deployment must stop the old server before the new one starts (a `Recreate` strategy, not a rolling
  update).
