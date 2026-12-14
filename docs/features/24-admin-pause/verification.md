# F24: Verification

- **Pull requests:** server (with protocol 0.14) and client, both from branch `claude/project-thread-2bztxc` (links
  in the PR descriptions). The client PR needs protocol 0.14.0, which the server PR publishes when it merges.
- **Built by:** Claude (the F24 spec thread), on main after F23; the migration is `V16__admin_pause.sql`.
- **Reviewed by:** a second Claude agent (see the pull request).

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Drain: no new games, running games play to their end, reached once none runs | `PauseTournamentsTests#afterRunningGamesNoNewGameStartsUntilTheTournamentIsResumed` | pass |
| 2 | Site pause covers every tournament, also one started later; the stronger pause wins; the mode can change | `PauseTournamentsTests#aStrongerPauseReplacesAWeakerOneAndTheSitesPauseCoversEveryTournament` | pass |
| 3 | Freeze: held after the move under way, clocks stand, `hold` to both seats; a game before its first `go` is held at once | `ArbiterPauseTests#holdsTheGameAfterTheMoveUnderWayAndItsClocksStand`, `#aGameFrozenBeforeItsFirstMoveIsHeldOnceItsEnginesAreReady`, `PauseTournamentsTests#afterCurrentMovesTheRunningGamesAreFrozenAndHeldUntilTheResume`; by hand: clocks unchanged 5 s later | pass |
| 4 | Freeze with an away side to move: its clock runs, held only after its move | unchanged F12 path: `hold` is sent only after a `bestmove` (`Arbiter#bestMove`), the away side's deadline stays | pass (by code) |
| 5 | Resume sends `go` with the standing clocks once both seats are ready; an away client is waited for | `ArbiterPauseTests#aHeldGameWaitsForAClientThatLeftUntilItIsBack`, `#aClientBackWhileTheGameIsStillFrozenIsToldToHold`; by hand: after the restart the clients came back 27 s later and the games went on then | pass |
| 6 | Client: `hold` stops pondering, keeps the engine past the reassign timeout and a server restart, answers the new `assign` at once with the same process | client `GamesTests#aHoldStopsPonderingAndKeepsTheEngineAcrossASignInWithoutTheReassignTimeout`; by hand: same Stockfish PIDs before and after the server restart | pass |
| 7 | Server restart while frozen: same game id, no interrupted part, no replacement game; the pause applies again | `RestartTests#aGameHeldByAPauseStaysTheSameGameAcrossARestart`, `ArbiterPauseTests#aGameARestartFoundHeldContinuesAsTheSameGame`, `#aStopWhileHeldEndsTheGameSilentlyToContinueAsTheSameGame`; by hand (below) | pass |
| 8 | A held seat released on the client sends `end`; the game is not lost; on resume a fresh engine | `ArbiterPauseTests#aSeatReleasedWhileHeldIsNoFailureAndGetsAFreshEngineOnResume`, client `GamesTests#aHeldSeatReleasedByItsOwnerEndsAndItsEngineQuits`; by hand (below) | pass |
| 9 | A 0.13 client gets `stop` instead of `hold` | `ConnectionTests#aClientBeforeProtocol014IsToldToStopInsteadOfToHold` | pass |
| 10 | Only admins (`401`/`403`, buttons hidden); shown on site settings, list, tournament and game page in `--color-warning` | `PauseTournamentsTests#onlyAdminsPauseARegisteringOrRunningTournament`; `pause.test.ts`; screenshots `10`–`13` (built UI, from the run by hand) | pass |
| 11 | Cancelling a paused tournament aborts its held games | `Arbiter#on`: `Aborted` finishes a held game like any other and sends `end` to both seats | pass (by code) |
| 12 | Builds green, rules unchanged, no test disabled, `palette.test.ts` unchanged | server and client `./gradlew build`; only `text-warning`/`border-warning` (existing token) | pass |
| 13 | By hand with Stockfish: freeze, server restart, same PIDs, resume, tournament finishes | below | pass |

The PGN of a held game has `{Paused 04:03–04:05 UTC}` after the move it was held at (`RestartTests` and by hand).

## Run by hand

Server in yolo mode with an empty database, two clients with Stockfish 16 (`client-a`, `client-b`), a double round
robin 20+0.2 with pondering, both games at once. Six seconds after the start: *Pause after current moves*. Both games
were held after 9 moves (`reached`, 2 held), the clocks did not move in 5 s, the clients logged "held by a pause on the
server; stockfish-a stays loaded". The server was stopped (SIGTERM) and started again: the log said "2 held games stay
held", after the start "game 1.1.1 was held across the restart and continues as the same game"; the tournament showed
both pairings `playing` with the same game ids, 9 moves, `held`; the four Stockfish processes had the same PIDs before
and after. After *Resume* both games went on as soon as the clients were signed in again, and the tournament finished
(two draws), with the pause in each PGN. A second run released one held seat on the client (`202`), the server logged
the release as no failure, and after the resume the side played on with a fresh engine.

## Deviations from the spec

- The site's pause is read from `GET /api/site/pause` (with `PUT`/`DELETE` there for admins), not from
  `GET /api/site`.
- "Reconnect to announce the changes" in the client is not offered while engines are held (it would unload them);
  the banner says to reconnect once the pause is over.
- After *Disconnect* → *After the running games* the client releases its held seats (they would never end), so
  the disconnect goes through; *Now* closes the connection and the engines quit without `end`, the game waits for the
  client as for any away client.
