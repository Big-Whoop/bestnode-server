# F36: Swiss and knockout — verification

F36 is built in two parts. **Part 1, the Swiss**, is verified here (branch `claude/project-thread-ryuz2h`,
2026-12-15); part 2, the knockout, adds its rows when it is built. `./gradlew build` green locally (JDK 25), CI on
the pull request.

## Part 1: Swiss

| # | Criterion | How it was checked |
|---|---|---|
| 1 | Settings with defaults; `cycles` 2 refused naming `cycles`; `available-opponents` naming `roundMode`; out-of-range rounds; dropped from other formats | `SwissTournamentsTests.validatesTheSwissSettingsAndDropsThemFromOtherFormats` (cycles 2, available opponents, rounds 0 and 31, defaults `ranking` / `Swiss(null)` / round by round / Swiss tiebreaks, seeding and `swiss` dropped from a round robin); `TournamentApiTests` the same over HTTP (`swiss.rounds` 31, `roundMode`). |
| 2 | Seeding by ranking (unrated after, in the logged random order), random, slots; the seed stored and shown | `SwissTournamentsTests.seedsByTheRankingWithTheUnratedAfterThemOrByTheSlots`; `TournamentRepositoryTests.aSwissContinuesAfterARestartWithItsSeedsPositionsAndTheSameNextRound` (seeds 1 to 5 read back); seed column and opponents' seeds in the screenshots. The by-hand run logged `seeded by SLOTS with seed …: [order]`. |
| 3 | Pairing on generated fields of 3 to 64: no repeat while avoidable, top half against bottom half in round 1, colours within ±2 and no three in a row while avoidable, one bye per round, never a second bye while another has none, deterministic | `SwissPairingTests`: round 1 halves and colours, the bye to the lowest seed, a score-group example, `generatedSwissesKeepEveryRuleWhileItCanBeKept` (every n from 3 to 64, up to n − 1 rounds, random results, 1 and 2 games per encounter; "while avoidable" for repeats checked with a maximum matching of the unplayed pairs, the colour rules checked up to the smaller of the default rounds and n/2, where a full field still leaves room), `theSameEntriesGiveTheSamePairing`, 64 entries paired in under 200 ms. |
| 4 | 9 entries over 4 rounds paired round by round; the bye scores a won encounter and counts no game; a withdrawn entry is no longer paired | `SwissTournamentsTests.ninePlayFourRoundsEachPairedWhenTheOneBeforeIsDone` (no round 2 pairing before round 1 ends, 4 byes to 4 entries, bye = 1 point and 0 games), `aWithdrawnEntryIsNoLongerPaired`, `theFirstByeScoresAWonEncounterOfTwoGamesAndALaterOneNothing`. |
| 9 | A Swiss whose round was paired continues after a restart with the same pairings | `TournamentRepositoryTests.aSwissContinuesAfterARestartWithItsSeedsPositionsAndTheSameNextRound` (embedded Postgres; seeds, positions, round 2 pairings equal after the restart). |
| 10 | A Swiss orders by points and the Swiss tiebreaks | Default tiebreaks BH-C1, BH, SB, DE, W (`Tiebreak.defaults`, `lib/tiebreaks.ts`); standings in the screenshots. |
| 11 | `max-games` refuses a Swiss above the limit with the upper bound | `SwissTournamentsTests.refusesASwissAboveTheGameLimitWithItsUpperBound` ("16 games" with a limit of 15). |
| 12 | Auto-join: `round-robin` only does not join a Swiss, `swiss` does; the client offers the value | `SwissTournamentsTests.autoJoinTakesASwissOnlyForCriteriaThatNameItOrNoFormat`; client: `swiss` in the auto-join format list and a Swiss column in the Auto-join matrix (client pull request). |
| 13 | The Swiss round table renders from the API; screenshots light and dark | `lib/swiss.test.ts` (round cells "+4w (1)", the bye, running rounds, encounters of two games, the form's Swiss fields, summary, progress with unpaired rounds), screenshots below. |
| 14 | By hand: a Swiss of 7 engines over 3 rounds, followed to the end in the browser | Local server (yolo) and two clients with 7 Stockfish 17.1 engines at Skill Levels 20, 17, 14, 11, 8, 4, 2 (seeded in slot order in that order), 4+0.05, 3 rounds. Round 1 paired 1–4, 2–5, 3–6 with seed 7 on the bye; rounds 2 and 3 were paired only when the round before ended ("round 2 of 3 paired" in the log), the byes went to seeds 7, 6 and 5 (the lowest score without a bye each time), no repeat, nobody had the same colour three times. 9 games, all ended normally. |
| 15 | Build green, rules unchanged, nothing disabled | `./gradlew build` exit 0. |

Criteria 5 to 8 and the knockout halves of 9, 10, 13 and 14 belong to part 2.

Screenshots (light/dark): running Swiss in round 2 with the progress bar's unpaired round grey
([light](verification/running-light.png), [dark](verification/running-dark.png)); finished Swiss with seeds, the
round-by-round table and the byes ([light](verification/final-light.png), [dark](verification/final-dark.png));
the tournament form with Swiss chosen: Rounds field instead of Cycles and round mode, Seeding in Entries, the "Swiss
evening" template ([light](verification/form-light.png), [dark](verification/form-dark.png)). No colour was added or
changed: a running round's cell uses `text-info`, as running games do elsewhere.

Deviations:

- **The bye is chosen before the matching**, not as an extra node in it: the lowest score without a bye, among
  equals the lowest seed. This keeps the rule "never a second bye while another has none" exact, and the matching
  then pairs an even field.
- **Colours above score in the weights**: the spec orders the matching's goals repeats, scores, colours. An absolute
  colour rule (a third equal colour in a row, or a difference above 2) is weighted above the score difference, with
  the remaining colour wishes below it, because criterion 3 asks for the colour limits to hold whenever they can.
- **Start positions are stored** in a new table `tournament_position` (migration V26), because a Swiss pairs its
  later rounds after the start and must give them the positions drawn at the start, also after a restart. The spec's
  persistence section listed only `entry.seed`.
- **Seeds are a field of each entry** (`EntryView.seed`) instead of a separate `TournamentView.seeds` map.
- **`roundsPerCycle` of a Swiss** is all of its rounds once started, so the progress bar shows the rounds not yet
  paired as grey segments and the label reads "Round 2 of 3".
- **Opponents in the round table are named by their seed** ("+4w" = won against seed 4 with White), which stays
  fixed while places change.
- The Swiss pictogram in the form shows three rounds of four entries each paired anew.
- **The spec's sentence on score groups** ("a pair one point apart is preferred to two pairs half a point apart")
  contradicts its own formula: with squared differences one pair a point apart costs 4, two pairs half a point apart
  cost 2. The code follows the formula, the usual choice; the sentence is the slip.
- **Weights are doubles**: the largest weight stays below 2^53 up to the default 64 entries (about 3·10^13); fields
  of several hundred entries over 30 rounds could lose precision in the lowest criteria. Not reachable with the
  default `max-entrants`.

Review (second agent): no must-fix finding. Fixed from it: the round table scored every bye (the server scores only
an entry's first), a double forfeit read as a draw, an engine away between rounds was not shown away once paired,
and seeding by ranking right after a server start (no ranking computed yet) now warns that it falls back to random.
