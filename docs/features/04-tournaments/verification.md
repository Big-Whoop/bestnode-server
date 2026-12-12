# F04: Verification

- **Pull requests:** server [#12](https://github.com/Big-Whoop/bestnode-server/pull/12) (protocol, server, web UI,
  docs), client: bestnode-client, branch `claude/project-thread-4n7gcx` (MultiPV, Ponder, pondering)
- **Built by:** Claude (F04 thread)
- **Reviewed by:** REVIEW

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Berger pairings for 2 to 9 entries, byes, DRR back to back, colours, start positions per round | `BergerTests` (FIDE tables for 4 and 6, every pair once and nobody twice in a round for 2 to 9, DRR both colours back to back, start FENs round by round, labels) | pass |
| 2 | Capability check for MultiPV and Ponder; on a new connection a lost capability or changed `id name` withdraws or removes | `TournamentsTests#entersOnlyConnectedAllowedAndCapableClients`, `#raisingMultiPvRemovesEntriesThatCannotPlayIt`, `#withdrawsOrRemovesAnEntryWhoseEngineLostACapabilityOrChanged` | pass |
| 3 | Entering refused (422/409 with reason): unknown, not connected, not allowed, already entered, full, after start | `TournamentsTests#entersOnlyConnectedAllowedAndCapableClients` (every reason); over HTTP `TournamentApiTests` (422 unknown client) | pass |
| 4 | Settings validated; edit only while registering; start needs 2; delete only while registering; cancel only while running | `TournamentsTests#validatesTheSettings`, `#allowsChangesOnlyBeforeTheStart`; HTTP 400/409 in `TournamentApiTests`; the form's own checks in `tournamentForm.test.ts` | pass |
| 5 | Four entries on four test clients: a round in parallel, one game per client, later games as clients free up, all games stored with tournament and round | `TournamentsTests#runsGamesInParallelOneGamePerClientUntilTheTournamentIsFinished`; end to end over WebSockets with four fake clients, SSE and stored games: `TournamentApiTests#playsARoundRobinOfFourToTheEndAndShowsItLive` | pass |
| 6 | A client in two running tournaments plays one game at a time | `TournamentsTests#aClientInTwoTournamentsPlaysOneGameAtATime` | pass |
| 7 | Absence: withdrawn after `absentTimeout` with forfeits, played games stand, earlier reconnect keeps it; a lost connection loses the game by abandonment | `TournamentsTests#withdrawsAnEntryThatStaysAbsentAndForfeitsItsGames` (time passed in, see deviations), `#abortsTheGameOfAWithdrawnEntryAsLostAndKeepsPlayedGames`; `ArbiterTests#anEngineThatFailsOrALostConnectionLosesByAbandonment` | pass |
| 8 | Standings with SB, direct encounter, wins, shared places, forfeits and byes | `StandingsTests` (5 prepared result sets, each tie-break deciding once, forfeits and byes, DRR crosstable) | pass |
| 9 | Restart with a running tournament: continues, interrupted game replayed, finished games stand | `TournamentRepositoryTests#loadsWhatWasStoredAndPlaysTheInterruptedGameAgain` (embedded PostgreSQL), `TournamentsTests#playsAGameAgainThatWasInterruptedByARestart` | pass, see deviations |
| 10 | Cancel stops running games with `*`/`aborted`, starts none, keeps standings | `TournamentsTests#playsAGameAgainThatDidNotCountAndAbortsGamesOfACancelledTournament`; `ArbiterTests#anAbortWithoutALoserEndsTheGameWithoutAResultAndWithOneItIsLostByAbandonment` | pass |
| 11 | New fields round-trip, older messages parse; 4004 for zero or two engines | `MessageJsonTests#roundTrips`, `#writesTheFieldNamesOfTheSpec`, `#readsMessagesOfAnOlderMinorVersion`; `LinkTests#refusesAClientReportingOtherThanOneEngine` | pass |
| 12 | Client: MultiPV 3 and Ponder set; pondering with ponderhit, miss, stop and end; ponder `info` flagged | client `GamesTests#setsMultiPvAndPonderFromTheAssign`, `#pondersOnTheExpectedReplyAndPlaysOnAfterPonderhit`, `#stopsPonderingOnAnotherMoveAndDropsItsBestMove`, `#aStopWhilePonderingStopsItAndDropsItsBestMove`, `#anEndWhilePonderingStopsItAndQuits`, `#doesNotPonderWhenTheTournamentDoesNot`, `#throttlesEachLineOfTheMultiPvOnItsOwn`; `EngineTests#readsThePonderMoveAndPondersUntilPonderhit`, `#stopsPonderingAndDropsTheBestMove`; `InfoParserTests#marksOutputWhilePondering`; `UciCommandsTests#pondersWithTheSameClocks` | pass |
| 13 | Client: several engines without `server.engine`, or an unknown one, stop the start naming the property | client `ServerLinkConfigurationTests#withSeveralEnginesOneMustBeNamed`, `#anUnknownEngineStopsTheStart` (built in F02) | pass |
| 14 | Up to `multiPv` lines kept; ponder analysis only for the ponder move's position from the side that just moved, streamed and not stored | `ArbiterTests#keepsUpToTheGamesMultiPvLines`, `#acceptsPonderOutputOnlyForThePonderMoveOfTheSideThatJustMoved`, `#ignoresAPonderMoveWhenTheGameDoesNotPonderOrTheMoveIsIllegal`; `LiveGameTests#streamsPonderAnalysisAndForgetsItWithTheNextMove` | pass |
| 15 | API and SSE answer as described incl. 400/404/409/422; stream order snapshot, pairing, gameStarted, result, standings, entry, status | `TournamentApiTests#playsARoundRobinOfFourToTheEndAndShowsItLive` (400, 404 for a tournament and its stream, 409, 422, `/api/clients`, the stream from `snapshot` through every event to the final `status`, versions increasing); the state machine behind every endpoint in `TournamentsTests` | pass, see deviations |
| 16 | Tournament PGN: every played game in round order, `Event` and `Round`, chesslib reads it back | `TournamentApiTests#playsARoundRobinOfFourToTheEndAndShowsItLive` (6 games read back by chesslib, in round order); the by-hand PGN below | pass |
| 17 | UI logic in Vitest: events applied, allowed actions, why a client cannot enter, crosstable and standings, ponder panel | `tournamentState.test.ts`, `tournamentForm.test.ts`, `gameState.test.ts` (ponder), 35 tests in `testFrontend` | pass |
| 18 | `tournament` ↛ `link`, `game` ↛ `tournament`, `live` ↛ `link`; the match is gone | `ArchitectureTests` `TOURNAMENT_DOES_NOT_DEPEND_ON_LINK`, `GAME_DOES_NOT_DEPEND_ON_TOURNAMENT` (both new), `LIVE_DOES_NOT_DEPEND_ON_LINK`; `Match`, `MatchProperties` and `bestnode.match` removed | pass |
| 19 | `./gradlew build` green in CI in both repositories, rules unchanged or added to, no test disabled | CI on both pull requests | CI |
| 20 | By hand: DRR of three entries with MultiPV 2 and Ponder, followed in the browser to the end | See below: three clients with Stockfish 16 | BYHAND |

## The run by hand (20)

BYHAND_TEXT

## Deviations from the spec

- **An interrupted game is not stored as `aborted`.** Games are written to `game` only when they end (F02,
  F03), so a game cut off by a restart leaves no row; its pairing returns to `pending` and is played again,
  which is what the criterion needs. Games stopped by a cancel or a withdrawal do end, and are stored with
  `*`/`aborted` or as lost by abandonment.
- **More stream events.** Besides those of the spec the tournament stream sends `settings` (edited before
  the start) and `deleted`, and every event carries the tournament's version as its id (ADR 0016).
- **Absence in virtual time** is tested in the state machine, which takes the time as input; the director
  turns its timers into `Mono.delay`. The stream order of criterion 15 is checked on the recorded events of
  a real stream rather than with `StepVerifier`, because the events come from games played by four clients.
- **Found in the run by hand and fixed in these pull requests:** the client throttled `info` across all
  MultiPV lines, so mostly the last line arrived (now per line); after `ponderhit` Stockfish often answers at
  once, which left the move without analysis (the newest analysis while pondering is now sent as that
  search's); the game page named players by their engine's configured name instead of the client; a double
  round robin listed each bye twice.
