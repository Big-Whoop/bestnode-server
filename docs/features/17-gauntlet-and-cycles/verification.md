# F17: Verification

- **Pull request:** server from branch `claude/project-thread-163vdj` (link in its description). The protocol and
  the client do not change.
- **Built by:** Claude (the F17 spec thread).
- **Reviewed by:** a second Claude agent: one blocker (compiled `.js` files committed next to the sources, which
  Vite would have preferred to the `.ts` files) and further findings, fixed or listed below: withdrawn challengers
  left out of the tournament list, no direct-encounter value in gauntlet standings, thousands grouped in the
  "too many games" message.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Defaults, 400s naming the field, `double-round-robin` read as round robin with 2 games, old settings, new form in responses | `GauntletAndCyclesTests#defaultsValidationAndTheFormatBeforeF17`; `TournamentApiTests#playsARoundRobinOfFourToTheEndAndShowsItLive` (400 for format `swiss`, `gamesPerEncounter` 3, `cycles` 101; a `double-round-robin` request answers 201 with `round-robin`, 2, 1); `TournamentRepositoryTests#aDoubleRoundRobinStoredBeforeF17ReadsAsRoundRobinWithTwoGamesPerEncounter` | pass |
| 2 | Round robin, n = 2 to 9, 1 to 3 cycles, 1 and 2 games: every pair `gamesPerEncounter` × `cycles` times, nobody twice in a round, rounds across cycles, even cycles swapped | `GauntletAndCyclesTests#roundRobinCyclesRepeatTheBergerTableWithColoursSwappedInEvenCycles`; `BergerTests` unchanged | pass |
| 3 | Gauntlet k = 1 to 4 × m = 1 to 6: once per cycle, no other meetings, min(k, m) boards, max(k, m) rounds, who sits out | `GauntletAndCyclesTests#aGauntletMeetsEveryFieldEngineOncePerCycleAndNobodyElse`, `#theExampleOfTheSpec`; `schedule.test.ts` "lists who sits a gauntlet round out"; local run | pass |
| 4 | Colours: one challenger alternates, even cycles swap, 1 game × 2 cycles plays both colours | `GauntletAndCyclesTests#coloursAlternateForOneChallengerAndEvenCyclesSwapThem`, `#roundRobinCycles…` | pass |
| 5 | Positions: single games replay their pair of cycles, 2 games continue the list, 1 cycle as F04; per encounter (F19) | `GauntletAndCyclesTests#singleGamesReplayThePositionsOfTheirPairOfCyclesTwoGamesTakeNewOnes`, `#perEncounterNumbersTheEncountersOfEachGroupOfCycles`; the F14 and F19 tests unchanged | pass |
| 6 | Start refuses without challenger, without field, above `max-games` (409 with the reason); challenger mark dropped in a round robin | `GauntletAndCyclesTests#theStartRefusesAGauntletWithoutChallengerOrFieldAndTooManyGames`, `#aGauntletNeedsAFieldAndARoundRobinDropsTheChallengerMark`; `schedule.test.ts` "checks cycles and drops challenger marks in a round robin" | pass |
| 7 | Invited challenger slot enters as challenger, open slots are the field | `GauntletAndCyclesTests#theChallengersComeFromTheirSlotsAndOpenSlotsAreTheField` | pass |
| 8 | Round by round waits for the cycle's last round; available opponents runs ahead | `GauntletAndCyclesTests#roundByRoundWaitsForTheLastRoundOfACycleBeforeTheNextCycle`. Available opponents: cycles are only more rounds, and the F11 scheduler, whose tests are unchanged and green, starts any pending game whose engines are free | pass, see deviations |
| 9 | Gauntlet standings in two groups, ordered without direct encounter, games and percentage | `StandingsTests#aGauntletRanksChallengersAndFieldApartWithPercentagesAndCrossesThemOnly` (prepared results), `GauntletAndCyclesTests#theChallengersComeFromTheirSlots…` | pass |
| 10 | Crosstable cells with 3+ games show score and "+w =d −l"; gauntlet challengers × field | `schedule.test.ts` "shows results up to two games, then the score with wins, draws and losses"; `StandingsTests#aGauntletRanks…` (rows are the challengers, columns the field); screenshots | pass, see deviations |
| 11 | A running `double-round-robin` continues with the same pairings | `TournamentRepositoryTests#aDoubleRoundRobinStoredBeforeF17…` (embedded PostgreSQL, settings in the old form, same labels and colours as F04); pairings are stored rows, which F17 does not touch; `RestartTests` unchanged | pass |
| 12 | UI logic in Vitest, screenshots | `schedule.test.ts` (settings line, total of games and limit, rounds by cycle, crosstable cells), `tournamentForm.test.ts`, `palette.test.ts`; screenshots below | pass |
| 13 | By hand: one Stockfish against three, 2 games, 3 cycles, to the end | local run below | pass |
| 14 | `./gradlew build` green, ArchUnit unchanged, nothing disabled | CI of the pull request; no rule or test touched | pass |

## Deviations from the spec

- The gauntlet crosstable is not a separate table: the standings table carries one column per challenger, so the
  field rows show their results against each challenger and the challenger rows show "×". The API's crosstable
  is as specified (challengers as rows, the field as columns); the total is the points column.
- The secrecy of drawn Chess960 positions (F14) is now keyed by start FEN and opening, since with cycles the same
  position comes back in a later round.
- A crosstable cell with 3 or more games shows "+w =d −l" in small type below the score instead of in a tooltip
  (a tooltip is out of reach on a phone), and instead of linking to a games list filtered to the pairing (no
  such list exists) it opens F18's head-to-head of the two entries, which lists their results.
- The form's game limit (10 000) is fixed in the web UI; a server with another `max-games` still refuses at the
  start with the reason.
- Criterion 11 is tested on the stored settings and the schedule they produce, not by restarting a running
  tournament: its pairings are stored rows that F17 does not touch.
- Criterion 8's "available opponents" part has no new test of its own; it rests on the unchanged scheduler.
- `roundsPerCycle` (tournament view) and `percentage` (standing) are optional in the TypeScript types so that
  older fixtures and views read.

## Local run

Server (yolo, PostgreSQL 16) and four clients with Stockfish 16, built from this branch, in the cloud container.
"Challenge": gauntlet, `yolo/client-a` as challenger against b, c and d, 2 games per encounter, 3 cycles, 5+0.1,
round by round: 18 games in 9 rounds, rounds 4 to 6 with colours swapped, played to the end in the browser.

Screenshots (in [`screenshots/`](screenshots/)): `form-gauntlet-light.png` (size line "1 challenger × 3 field ·
6 games per cycle · 18 games"), `running-wide-light.png`, `running-wide-dark.png`, `running-phone.png` (rounds by
cycle, who sits out, two standings groups), `finished-wide-light.png`, `finished-wide-dark.png`,
`finished-phone.png` (finished cycles folded, crosstable cells as score with "+w =d −l" below).
