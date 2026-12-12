# F04: Verification

- **Pull requests:** server [#12](https://github.com/Big-Whoop/bestnode-server/pull/12) (protocol, server, web UI,
  docs), client: bestnode-client, branch `claude/project-thread-4n7gcx` (MultiPV, Ponder, pondering)
- **Built by:** Claude (F04 thread)
- **Reviewed by:** a second Claude agent (changes needed, no blockers: a withdrawn entry's game could return to
  pending after a game that did not count or a restart; a failed database write dropped the director's
  launches; the ponder clock did not subtract the time the move took; the client did not refuse an assign
  needing an option its engine lacks; the cancel wording here. All fixed in these pull requests, with tests; a second review of the fixes approved, its two small points
  are fixed too.)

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
| 20 | By hand: DRR of three entries with MultiPV 2 and Ponder, followed in the browser to the end | See below: three clients with Stockfish 16 | pass |

## The run by hand (20)

The server jar ran against a local PostgreSQL 16 with `bestnode.link.open=true`, three client jars
(`box-1` to `box-3`) each with Stockfish 16 (`Threads 1`, `Hash 16`). Chromium (Playwright) created the
tournament in the form (double round robin, 30 s + 0.3 s, MultiPV 2, Ponder on), entered the three clients on
the tournament page, started it, and followed it to the end. [tournament-by-hand.pgn](tournament-by-hand.pgn)
is its PGN download.

Observed: the clients set `MultiPV 2` and `Ponder true`; with three entries one game ran at a time and each
round's bye was shown; the game page showed two lines for each side, the side that had just moved marked
"pondering on …" with its ponder analysis, and the clients logged both ponderhits and misses. The page
updated live, the standings and crosstable were right at the end (Sonneborn-Berger checked by hand:
4.25, 4.00, 3.25), and the PGN has all six games in round order with `Event` and `Round`. No console errors.

The run found four bugs, fixed before the screenshots below were taken where they show: one `info` throttle
for all MultiPV lines (only one line arrived), players named by their engine's configured name, a bye listed
twice per round, and moves after a `ponderhit` without analysis; the review then found the ponder clock,
which most likely cost box-3 game 3.2.2 on time.

A second, short run with all fixes (one game, `box-1` against `box-2`, same settings) ended normally (1-0,
both with about 2.8 s left), with 111 ponderhits between the two clients: 156 of 157 moves were stored with
analysis, 153 of them with both lines. Its finished game is the screenshot below; the others show the first
run.

| Creating | Entering | Running |
|---|---|---|
| ![form](screenshots/form.png) | ![entries](screenshots/registering.png) | ![running](screenshots/running.png) |

| A game while the other side ponders | Finished game |
|---|---|
| ![ponder](screenshots/game-ponder.png) | ![finished game](screenshots/finished-game.png) |

| Finished, light | Finished, dark | Phone | Tournament list |
|---|---|---|---|
| ![light](screenshots/finished-light.png) | ![dark](screenshots/finished-dark.png) | ![phone](screenshots/finished-phone.png) | ![list](screenshots/list.png) |

## Deviations from the spec

- **Games that do not count are not stored.** Games are written to `game` only when they end with a result
  (F02, F03). A game cut off by a restart leaves no row; its pairing returns to `pending` and is played again
  (or is forfeited when an entry was withdrawn meanwhile). A game stopped by a cancel ends `*`/`aborted` and
  is not stored either: its pairing is `aborted` without a link to a game. A withdrawal's game is lost by
  abandonment and stored.
- **Ponder clocks.** The spec said `go ponder` takes "the clocks of the last `go`"; the mover's own time now
  also loses what its move took (spec updated), so the engine does not plan with time it no longer has.
- **Clients need protocol 0.3.** `aborted` is a new termination, which a 0.2 client cannot read; there are no
  0.2 clients outside development, and a 0.2 client could not report one engine for tournaments anyway.
- **Games that do not count are replayed without a limit.** Two engines that never get ready would retry
  every `ready-timeout`; withdrawing one of them ends it. A retry limit can come with F06.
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
