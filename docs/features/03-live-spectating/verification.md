# F03: Verification

- **Pull requests:** server (this one). The client is unchanged: F02 already sends `info` with `ply`.
- **Built by:** Claude (F03 thread)
- **Reviewed by:** a second Claude agent (changes needed: backpressure through the SSE stage, heartbeat
  overflow, final clocks after a time forfeit, a server-side `info` throttle; all fixed in the pull request; a second review of the fixes approved, its
  point about held-back lines is fixed too)

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | PV cut before an illegal move, old ply / side not to move / beyond MultiPV dropped, PV length capped; SAN correct | `PvLinesTests` (cut, empty, 32 moves, SAN with castling both ways, promotion with check, capture-promotion, capture, both rook disambiguations, mate); `ArbiterTests#keepsOnlyTheSideToMovesAnalysisOfTheCurrentPositionAndGivesItToItsMove` | pass |
| 2 | Snapshot with all moves, clocks, live analysis, then events in order; finished game: snapshot and end; unknown game 404 | `LiveGameTests#aSpectatorGetsASnapshotOfEverythingSoFarAndThenTheEventsInOrder`, `#aFinishedGameSendsItsSnapshotAndEnds`, `#eventIdsIncreaseFromTheSnapshotOn`; over HTTP: `LiveControllerTests#streamsARunningGameFromItsSnapshotToItsEnd`, `#listsFinishedGamesNewestFirstInPagesAndShowsAStoredGame`, `#answersNotFoundAndBadRequest` | pass |
| 3 | A slow subscriber gets every `move`, `clocks`, `gameEnded` and only the newest `pv`; others not slowed | `LiveGameTests#aSlowSpectatorGetsEveryMoveButOnlyTheNewestAnalysis` (limited demand: all ordered events, at most two `pv`, the last one current), `#aSpectatorThatFallsTooFarBehindIsLetGo` (bounded buffer, the game goes on), `#aSpectatorThatLeavesIsForgotten`; through the SSE stage with its heartbeat: `HeartbeatTests#keepsASlowSpectatorToTheNewestAnalysisAndLetsItGoWhenItFallsTooFarBehind` | pass, see deviations |
| 4 | Heartbeat after the interval (virtual time) | `HeartbeatTests` (also: a stalled reader loses heartbeats, not its stream) | pass |
| 5 | Each move stored with the mover's analysis at that moment (or none), returned by `GET /api/games/{id}` | `GameStoreTests#storesTheMovesWithTheirAnalysisAndReadsThemBack`; analysis attached to the move and not carried over: `ArbiterTests#keepsOnlyTheSideToMoves…`; HTTP: `LiveControllerTests#listsFinishedGames…` | pass, see deviations |
| 6 | PGN with `[%eval]` and `[%clk]` that chesslib reads back, moves and result unchanged | `PgnTests#writesEachMoversEvaluationFromWhitesViewThatChesslibReadsBack` (cp both colours, mate with bound); `MatchTests` reads stored PGNs back | pass |
| 7 | `GET /api/games` lists running and finished games newest first, filtered and paged | `LiveControllerTests#listsRunningGamesAndShowsOne`, `#listsFinishedGamesNewestFirstInPagesAndShowsAStoredGame`, `#answersNotFoundAndBadRequest`; `MatchTests` | pass |
| 8 | UI logic in Vitest: scores, arrows, reply arrow, clocks, events applied, stepping back and live | `src/main/frontend/src/lib/*.test.ts`: `score`, `arrows`, `clock`, `positions` (incl. castling), `gameState`, `router`; 25 tests, run by `testFrontend` in `check` | pass |
| 9 | Frontend built in `./gradlew build`; jar serves `/`, `/games/{id}` and the assets | Gradle tasks `buildFrontend` → `processResources` (`static/`), `testFrontend` → `check`; `LiveControllerTests#servesTheWebUiForItsOwnRoutesAndItsAssets` | pass |
| 10 | End to end in a browser | By hand in this thread's container, not in CI (see below): Chromium through Playwright against the jar, fed by two fake clients | pass |
| 11 | Real game with Stockfish, phone and desktop, light and dark, screenshots | Fake engines first; after F02's client was merged, two real clients with Stockfish 16, see below | pass |
| 12 | Build green, rules unchanged, new rule `live` ↛ `link` | `ArchitectureTests` `LIVE_DOES_NOT_DEPEND_ON_LINK` and `GAME_DOES_NOT_DEPEND_ON_LIVE` (both new); CI on this pull request | pass |

`./gradlew build` locally: all Java and Vitest tests green.

### The run by hand (10, 11)

The jar ran against a local PostgreSQL with `bestnode.link.open=true` and a four-game match between the
clients `fake-white` and `fake-black`. `server/src/main/frontend/scripts/fake-match.mjs` played both: random
legal moves after 0.6 to 2.5 s, with an `info` every 250 ms (rising depth, a score, a random 7-move PV).
Chromium (Playwright) then opened the list and a running game at 1280×800 and as an iPhone 13, in light and
dark, and a finished game.

Observed: the list shows the running game and refreshes; the game page shows the board with the last move,
the green arrow of the side to move's best line and the grey expected reply, both clocks with the running
one counting down, the move list with each move's score and depth, both analysis panels (the side to move's
marked live), and the graph filling move by move. Arrow keys step back, the board then shows the stored
analysis of the move played from that position, and "Live" returns. Clicking the graph of a finished game
(0-1 on time) jumps to that move. No console errors. Games ended by time forfeit and, before the fake script
was fixed to write castling as UCI, by rules infraction (`e8a8`), each shown with its result and reason.

| Desktop, light | Desktop, dark |
|---|---|
| ![game, light](screenshots/game-light.png) | ![game, dark](screenshots/game-dark.png) |

| Finished game, stepped back from the graph | Phone, dark | Game list |
|---|---|---|
| ![finished](screenshots/finished-stepped.png) | ![phone](screenshots/game-phone-dark.png) | ![list](screenshots/list-light.png) |

### With Stockfish (11)

After F02's client was merged (bestnode-client#3), the server from `main` ran a 30+1 match between two
client jars, each with Stockfish 16 (`Hash` 32, `Threads` 1). In Chromium, desktop and phone, light and dark:
the live panel of the side to move with depth, nodes and nps, the PV with move numbers, the arrow of the
best move and the grey expected reply, castling as `O-O` in the move list, a bound shown as `≤+0.30`, and
the graph near zero for both engines. No console errors.

![Stockfish against Stockfish](screenshots/stockfish.png)

## Deviations from the spec

- **Moves are stored when the game ends, not as they are played.** F02 writes the `game` row only at the
  end (games in progress live only in memory), and `game_move` references it. So the moves and their
  analysis go into the database in the same transaction as the game. A running game's moves and analysis
  come from memory (`LiveGames`), so the read API and the stream show them anyway; a finished game stays in
  memory for `finished-retention` (1 min) so that it never disappears between its end and its save. The
  table has one more column than the spec, `lag_credit_ms`.
- **The PV is checked in `game`, not in `live`.** The arbiter has the position, so it validates the PV,
  writes the SAN and keeps the side to move's lines (`Arbiter`, `PvLines`, `Analysis`); `live` only follows
  the events. Otherwise `game` would need `live` to store the analysis, against the dependency direction.
  `InfoReceived` carries the resulting `Analysis`, `MoveMade` the `PlayedMove` with SAN, analysis and the
  FEN after the move, `GameStarted` a `GameHeader`, `GameEnded` the final clocks.
- **`max-pv-length` is a constant** (32, `PvLines.MAX_LENGTH`), because the check moved into the arbiter.
  MultiPV is a constant 1 in the arbiter (`Arbiter.MULTI_PV`) until F04 makes it a tournament setting.
- **JSON field names are camelCase** (`thinkMs`, `whiteMs`, `serverTime`), as in the protocol, not the
  snake_case of the spec's tables. The stream's data is grouped: `snapshot` is `{header, status, moves,
  clocks, analysis, end}`, the list entries `{header, status, moves, toMove, end}`.
- **`GET /api/games` without `status`** returns all running games, then one page of finished ones; paging
  applies to the finished ones only. The UI asks for each status separately.
- **`subscriber-buffer`** is rounded up by Reactor's queues (a buffer of 2 holds 8); the test checks that a
  slow spectator is let go, not the exact count. A spectator that is let go has its stream completed;
  the browser's `EventSource` reconnects and gets a new snapshot.
- **A slow spectator may see a few stale `pv`** (one per prefetching stage, up to three) before the newest,
  and under backpressure a `pv` of the new position may overtake its `move`. The UI drops a `pv` whose ply
  is not the current one, so the fresh analysis then shows with the next update.
- **The server throttles `info` as well** (not in the spec): per line at most one accepted update every 50 ms
  (`Arbiter.MIN_INFO_INTERVAL_MS`), so that a client that does not throttle cannot make the server check a PV
  for every line it sends. A line held back this way still counts for the move: on `bestmove` the newest
  held-back line per rank is checked and stored with the move.
  `ArbiterTests#acceptsALineAtMostEveryMinimumInterval`, `#givesAMoveTheNewestLineEvenWhenItCameTooSoonToBeShown`.
- **Final clocks of a stored game** come from each side's last move; after a time forfeit the side to move
  shows 0 (`StoredGameViewTests`). The final clocks are not stored.
- **Clock of the first move.** The clock of the side to move is shown running from `GameStarted`
  (assignment), a moment before the engines are ready and `go` is sent.
- **chessground moved** from `chessground` (deprecated on npm) to `@lichess-org/chessground` 10.5.0, the same
  library and licence (GPL-3.0-or-later).
- **shadcn/ui** components are written in its style (`components/ui`, `cn` with `clsx` and
  `tailwind-merge`) rather than generated by its CLI; only a button, a card and a switch are needed.
- **Playwright (10)** ran here, not in CI: whether Chromium runs on the llmb runners is not checked, and the
  spec makes it optional.

## Notes for later features

- F04 sets MultiPV per tournament: replace `Arbiter.MULTI_PV` with the game's setting; `PvLines`, the stream
  and the UI already handle several lines (colours by rank, weights by score gap).
- F05: every endpoint under `/api/games` and the UI routes are public; the guest switch and tournament
  permissions go in front of `LiveController` and `UiRoutes`.
- F06: a server restart loses running games (memory only); spectators then get 404 until the game is played
  again.
- The fake match script is handy for UI work: `npm run dev` in `server/src/main/frontend` proxies `/api` to
  a server on 8080.
