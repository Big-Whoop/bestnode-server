# F35: Verification

- **Pull requests:** server #139 (protocol 0.16.0, server, web UI) and client #45; merged after the tournament form
  redesign (F40, Peter, 2026-12-14), into whose Clock and Entries sections they add their fields
- **Built by:** Claude (project thread "Spezifizieren weiterer Zeitmodi")
- **Reviewed by:** a second Claude agent, see the pull requests

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Settings from before F35 read as one open stage; only `initialMs`/`incrementMs` gives the same; both forms in the response | `TimeControlSettingsTests#settingsFromBeforeF35ReadAsOneOpenStageAndAnswerWithBothForms`, `TimeControlTests#aMessageFromBefore016ReadsAsOneOpenStage` | pass |
| 2 | Each field out of range, a field of the other type, an open stage before the last, both forms: 400 naming the field | `TimeControlTests#namesEachValueOutOfRange`, `TimeControlSettingsTests#namesTheFieldOfEachProblem`, `#aFieldOfTheOtherTypeIsRefused` (a request with one reads as a 400 on `timeControl`) | pass, see deviations |
| 3 | Stages `40/120 min`, `rest/60 min + 15 s`: next stage with the 40th move, increment from the 41st, `movesToGo` counts down | `ArbiterTimeControlTests#theNextStageComesWithTheMoveThatCompletesAStageAndGoCountsTheMovesDown`, `TimeControlTests#theNextStagesTimeComesWithTheMoveThatCompletesAStage`; real run (below) | pass |
| 4 | A repeating stage adds its time after every period, `movesToGo` restarts | `ArbiterTimeControlTests#aLastStageWithMovesRepeats`, `TimeControlTests#aLastStageWithMovesRepeats` | pass |
| 5 | Book moves are no clock moves | `ArbiterTimeControlTests#aWrittenGameCountsItsClockMovesWithoutBookMoves`, `clock.test.ts` (`clockMoves`) | pass |
| 6 | `movetime`: a move within the budget is played, beyond move time + lag allowance + budget loses, nothing carries over | `ArbiterTimeControlTests#timePerMoveStartsEveryMoveAfreshAndCarriesNothingOver`, `#aMoveBeyondItsTimePerMoveLosesOnTime`, `#theBudgetPaysAnEngineThatOverrunsItsTimePerMoveByALittle`; real run | pass |
| 7 | Odds 200 %: that side's times doubled with either colour; odds tournaments not rated and say so | `ArbiterTimeControlTests#eachSideHasItsOwnClockWithTimeOdds`, `TimeControlSettingsTests#eachSideOfAGamePlaysWithItsEntrantsOdds` (`countsForRankings` false), `clock.test.ts`; screenshot `tournament-odds-light.png` ("Not rated (time odds)") | pass |
| 8 | `timePerSide` gives today's values; F12, F21, F27 use it | `TimeControlTests#timePerSideIsTodaysFormulaForOneOpenStage`, `ArbiterTimeControlTests#theBudgetGainsFivePercentOfTheEstimatedMove`; `AutoJoin.msPerSide`, `Tournaments.estimateMs` | pass |
| 9 | A client below 0.16 gets no stages/movetime game and cannot enter; it gets Fischer with odds | `TimeControlSettingsTests#anOlderClientPlaysOnlyBaseAndIncrement` | pass |
| 10 | The client's `go` lines per type, with `ponder`; conflicting `go` refused | client `UciCommandsTests#sendsMovesToTheControlAndATimePerMove`, `GoConflictTests` | pass |
| 11 | A restart in stage 1 continues with remaining time and clock moves | `ArbiterTimeControlTests#aReplacementGameGoesOnInTheStageItsPartsReached`, `InterruptedGamesStorageTests` (clock moves stored in the resume) | pass |
| 12 | PGN tags per type, White/BlackTimeControl with odds | `PgnTests#writesStagesTimePerMoveAndOddsAsTheStandardAndCutechessDo`; real run wrote `[WhiteTimeControl "10/40:20+0.4"]`, `[BlackTimeControl "10/20:10+0.2"]` | pass |
| 13 | Each type through the API; short forms in settings line, lists, mini boards, game page; moves to the control; move time counting down | real run through the API (below); `clock.test.ts`; screenshots | pass |
| 14 | Auto-join: `moveTime` false skips `movetime` tournaments, a missing field joins | `TimeControlSettingsTests#autoJoinSkipsTimePerMoveWhenTheEngineDoesNot`, `TimeControlTests#autoJoinSkipsMoveTimeOnlyWhenTold`, client `AutoJoinPropertiesTests`, `SettingsFileTests` | pass |

`./gradlew build` passes in both repositories (server: all tests, ArchUnit rules, web UI tests including
`palette.test.ts`; client with the protocol from the local Maven repository). The client's CI needs protocol 0.16.0
on Nexus, which the server's merge publishes.

## Tournament form (F40)

F40's spec names F35's fields; they are built into its sections:

- **Clock:** "Clock" or "Time per move"; the stage table (moves or "rest of the game", time, increment, remove), "+ Add
  a stage" (at most 5 stages), quick picks 1+0.1, 3+2, 10+5, 40/5′ and TCEC 120′/40 + 60′+15″, and the estimate per side
  with `timePerSide`. The summary line reads "40/120′, then 60′+15″" or "5 s per move" (`formSections.test.ts`).
- **Entries:** time odds in % on each engine slot's row (25 to 400, empty or 100 for none); an invited user's entry
  gets its odds through the API until it has an engine. A clone keeps the odds of the engine slots it keeps.
- **Summary:** "· time odds" on the clock line and the warning "Rated, but an entry has time odds: odds games are not
  rated." The duration line uses `timePerSide` with the largest odds.
- Checked by `tournamentForm.test.ts` (time controls of F35 in the form), `clock.test.ts` (`timePerSide`), and a
  tournament created through the form in the real run: it was stored with both stages and `{"yolo/client-b/sf": 200}`.
  Screenshots `form-stages-light.png` and `form-stages-dark.png`.

## Real run

Server and two clients from the branches, each with Stockfish 16, in the cloud container:

- "Classical stages": `10/20 s, then 10 s + 0.2 s`, ponder on, MultiPV 2, odds 200 % for client-b. client-b started
  with 40 s, client-a with 20 s; the engines spent about 9 s on White's first move (so `movestogo` reached them);
  after each side's 10th move its clock rose by 20 s and 10 s, then the increments 0.4 s and 0.2 s applied. Both games
  ended normally, PGN as in row 12.
- "Time per move" with 2 s: the first run lost every game on its first move, because an engine's own overrun of a few
  milliseconds was not paid from the budget. Fixed (see deviations); the second run played every move in 2 s.

Screenshots (`/mnt/project-files/bestnode/f35/` in the project files): `game-stages-light.png` (odds badge, moves to
the control under both clocks, both time controls in the info box), `game-movetime-dark.png` (2 s/move clock counting
down), `tournament-odds-light.png` (settings line with "time odds", "Not rated (time odds)", odds badge in the
standings). Only existing palette tokens are used.

## Deviations from the spec

- Sending both forms (`timeControl` and `initialMs`/`incrementMs`) gives a 400 only when they disagree. The views
  carry both forms, so a client that sends back what it read would otherwise be refused.
- An API edit that sends only base and increment equal to the stored first stage keeps the stored time control, and
  one without `timeOdds` keeps the stored odds; an empty `timeOdds` removes them
  (`TimeControlSettingsTests#anEditWithOnlyBaseAndIncrementKeepsTheStagesAndTheOdds`), so that a client that knows only
  base and increment loses neither.
- `MoveMade` and the live game carry no `movesToGo` per side; the web UI counts the clock moves from the moves and
  their book marks itself (`clock.ts`), with the same rule as the server.
- With time per move `go` carries at least 1 ms: a side back after its move time may still move within its lag
  allowance and budget, and UCI has no `movetime 0`.
- With time per move the budget pays whatever goes beyond the move time, not only the gap between the server's and
  the engine's measured time as with a clock: an engine told `go movetime 2000` reports about 2000 ms, so with no
  clock left over any overrun would lose at once. Still within the spec's rule "beyond move time, lag allowance and
  budget loses".
- F27's estimate uses the time control scaled by the largest odds in the tournament for both sides, an upper bound,
  instead of White's plus Black's per game.
- While pondering in a stage with moves the client sends `movestogo` one lower; at the last move before a control it
  leaves `movestogo` out, because the next stage's time is not known in the ponder search. The real search after
  `ponderhit` keeps the ponder line's times, as today.
- The odds badge on the game page needs the tournament column (the tournament's settings); the info box always shows
  both sides' time controls.
- The entries list shows the badge as "×2: 120+2" (as the standings), not "Time ×2".
- Client self-play (not a tournament) keeps base + increment.
