# F12: Verification

- **Pull requests:** server Big-Whoop/bestnode-server#29, client Big-Whoop/bestnode-client#11, both from branch
  `claude/project-thread-hergu6`; no protocol change (the client stays on protocol 0.5.0)
- **Built by:** Claude (F11/F12 thread)
- **Reviewed by:** a second Claude agent: no blockers. Fixed after the review: a present side that does not get
  ready while its opponent is away now loses (before, the game did not count and was played again and again);
  a re-assign or a repeated `go` no longer ends the ponder info stream; a re-assign keeps the client UI's game
  view; sent and held moves are pruned with the server's `end`; a new test for a `bestmove` held across a lost
  connection; the spec names the configuration key as built. Also in this PR, asked by Peter on the same day:
  the tournament form takes the time in seconds and the increment in milliseconds.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Peter's three examples, ponder on and off | `ToleranceBudgetTests#bothLateEachPaysItsOwnAndTheLessLateKeepsTheDifference`, `#theEnginesMeasurementIsGrantedWhileTheBudgetLasts`, `#theLateSideIsChargedItsEngineTimeAndTheOpponentGetsTheDisagreement` (parameterized over ponder) | pass |
| 2 | Disagreement beyond the budget; flag decided after the budget; deadline = remaining + lag + budget | `ToleranceBudgetTests#aDisagreementBeyondTheBudgetCreditsTheRestOfTheBudgetAndChargesTheRemainder`, `#theFlagIsDecidedAfterTheRestOfTheBudgetIsCredited`, `#theFlagFallsAfterTheRemainingTimeTheLagAllowanceAndTheBudgetLeft`; gain/start/cap in `#theGainIsFivePercentOfAnAverageMoveStartingAtThreeAndCappedAtSevenGains`, `#punctualMovesRefillTheBudgetUpToItsCap` | pass |
| 3 | Lost connection mid-search, back before the flag: move accepted within the budget; not back: loses on time | `ToleranceBudgetTests#aLateMoveAfterALostConnectionIsAcceptedWithItsEngineTimeWithinTheBudget`, `GameRunnerTests#aLostConnectionCostsTheSideOnlyItsClock`, `ArbiterTests#aLostConnectionStopsNothingAndOnlyTheFlagDecides`; by hand below | pass |
| 4 | Away during the opponent's turn: `go` after it is back, game never stopped | `ArbiterTests#aGameStartsWithoutASideThatIsAwayAndAssignsItWhenItIsBack`, `GameRunnerTests#aGameStartsWithoutAnEngineThatIsAwayAndItTakesItsSeatWhenItsClientIsBack`, `ToleranceBudgetTests#theTimeASideWasAwayBeforeItsEngineGotGoIsItsClocksAloneNotADisagreement` | pass |
| 5 | No withdrawal for absence; `absentTimeout`/`overtime` gone; old settings load | `TournamentsTests#neverWithdrawsAnAbsentEntryAndStartsItsGamesWithoutItOnceNothingElseIsLeft`, `TournamentRepositoryTests` (old JSON with the removed fields, `ignoreUnknown`) | pass |
| 6 | Round by round: released game starts without its away engine, which loses on time; next round follows | `RoundModesTests#roundByRoundStartsAReleasedGameWithoutItsAbsentEngineAndGoesOn`; by hand below | pass |
| 7 | Available opponents: away engine's game only when the present one has nothing else | `RoundModesTests#availableOpponentsStartsAnAbsentEnginesGameOnlyWhenThePresentOneHasNothingElseLeft` | pass |
| 8 | Restart continues games; F06 pairings waiting for a resume become replacement games | `InterruptedGamesTests` (restart tests unchanged), `#aGameThatWaitedForAResumeBeforeF12IsContinuedAtTheFirstStart`; by hand: the local database from the F11 run migrated to V6 and loaded its old tournaments | pass |
| 9 | Client keeps engine and game, sends a held `bestmove` after the sign-in, keeps the engine on re-assign, ends an unassigned seat after 30 s, UI disconnect quits engines | `ServerLinkHeldMoveApplicationTests`, `ServerLinkHangUpApplicationTests`, `GamesTests#keepsTheEngineWhenTheServerAssignsTheSeatAgainAndAnswersARepeatedGoWithTheSameMove`, `#aSeatThatIsNotAssignedAgainAfterASignInEnds`, `ConnectionsApplicationTests` (disconnect paths unchanged and green) | pass |
| 10 | Builds green, rules unchanged, no test disabled | `./gradlew build` in both repositories: 230 server tests, 52 frontend tests; client green | pass |
| 11 | By hand with Stockfish | below | pass |

## The run by hand

Locally: server from this branch (PostgreSQL 16, migrated V5 to V6), three clients with one Stockfish 16 each;
box2 connected through a small TCP proxy that can cut the connection. "F12 cup": double round robin, round by
round, 30+0.3.

- **Cut mid-search.** In game 1.2.1 (sf2 white) the proxy cut box2 for about three seconds while sf2 searched.
  The client reconnected; sf2 kept searching, its move `f1d3` was held ("keeping the move f1d3 until the
  server assigns the seat again") and sent right after the re-assign. The server logged "white f1d3 in 6683 ms
  (tolerance 290 ms, 290 ms to the opponent)": the budget paid what it had left, the rest went on white's
  clock, black got 290 ms. The game went on normally.
  [`away-dark.png`](screenshots/away-dark.png) (game page while away: "White's client is away since …",
  budgets ±0.29 s beside the clocks, "away since" in the standings),
  [`back-dark.png`](screenshots/back-dark.png).
- **Gone for good.** box3 was then stopped. Its running game 1.2.1 ended "black's flag fell"; its later games
  1.2.2, 3.2.1 and 3.2.2 started without it in their rounds and ended on its flag; nothing was withdrawn and the
  tournament finished with all six games played.

## Deviations from the spec

- The configuration is `bestnode.arbiter.tolerance.{percent,moves,start,cap}` instead of
  `bestnode.game.tolerance.*`, next to the arbiter's other settings; the spec text is corrected.
- The tournament form's time fields are "Time (s)" and "Increment (ms)" (Peter, 2026-12-12); the settings stay
  `initialMs`/`incrementMs`.

## Known limits

- Replacement games (after a server restart, and the F06 pairings that waited for a resume) still wait for both
  clients, as before. A pairing whose client never comes back keeps its tournament open.
- The browser shows times in its own time zone (the container's was UTC).
