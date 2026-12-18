# F11: Verification

- **Pull requests:** server only, from branch `claude/project-thread-hergu6` (no protocol or client change)
- **Built by:** Claude (F11 thread)
- **Reviewed by:** a second Claude agent: no blockers. Fixed: the released round was computed again for every
  pending pairing (now once per tournament and schedule); the JSON path for settings stored without
  `roundMode` is now tested; the 400 handler names the innermost field also for a bad list element. Left for
  Peter: in round by round mode an absent entry whose next game is in a later round is still withdrawn after
  the absence timeout, as before F11; limiting the absence to the released round would change the spec.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Default `round-by-round`; `available-opponents` kept; unknown value 400 for `roundMode`; stored settings without the field read as available opponents | `RoundModesTests#aNewTournamentPlaysRoundByRoundAndOldSettingsWithAvailableOpponents`; `TournamentRepositoryTests#settingsStoredBeforeRoundModesPlayWithAvailableOpponents` (the stored JSON through the application's `JsonMapper`); `TournamentApiTests#playsARoundRobinOfFourToTheEndAndShowsItLive` (400 with `field: roundMode`, default in the created view) | pass |
| 2 | Mode changeable before the start, 409 after | `RoundModesTests#theModeCanBeChangedOnlyBeforeTheStart` | pass |
| 3 | Round 2 starts only when both games of round 1 have ended | `RoundModesTests#roundByRoundStartsTheNextRoundWhenEveryGameOfTheRoundHasEnded`; run by hand below | pass |
| 4 | A game that did not count is played again before the next round | `RoundModesTests#roundByRoundPlaysAGameThatDidNotCountAgainBeforeTheNextRound` | pass |
| 5 | An absent entry holds its round until the absence timeout withdraws it | `RoundModesTests#roundByRoundWaitsForAnAbsentEntryUntilItIsWithdrawn` | pass |
| 6 | Limits hold up the released round, no later game fills the gap | `RoundModesTests#roundByRoundNeverStartsALaterRoundWhileLimitsHoldUpTheReleasedOne` (a client with two engines and one busy, played to the end) | pass |
| 7 | Unresumed interrupted game as the last of the round: forfeited at once with `overtime` 0; after the overtime otherwise; a resume in time finishes the round with the replacement game | `RoundModesTests#roundByRoundForfeitsAnUnresumedGameWithoutOvertimeOnceTheRestOfTheRoundIsDone`, `#roundByRoundGivesAnUnresumedGameTheOvertimeOfTheRound`, `#roundByRoundStartsTheNextRoundAfterAGameResumedInTheOvertime` | pass |
| 8 | After a restart in a round, only that round's games start | `RoundModesTests#roundByRoundContinuesAfterARestartWithTheRoundItWasIn`; by hand: a restart during round 2 continued its four games as replacement games, round 3 started after them | pass |
| 9 | Available opponents unchanged | `EnginesPerClientTests`, `TournamentsTests`, `InterruptedGamesTests` unchanged and green (their settings come from the pre-F11 constructors, which mean available opponents); `RoundModesTests#availableOpponentsStartsGamesOfLaterRoundsAsBefore`; earliest startable game first, also across cycles (added 2026-12-14): `RoundModesTests#availableOpponentsAlwaysStartsTheEarliestGameWhoseEnginesAreFree`; no game waits while both its engines are free (ADR 0067, replaced ADR 0044's two-round look-ahead on 2026-12-18): `RoundModesTests#availableOpponentsNeverLetsTwoFreeEnginesWaitForAGameBetweenThem`, `#availableOpponentsNeverLetsTwoFreeEnginesWaitAcrossTwoMachines`, `#availableOpponentsKeepsPlayingWhileTwoEnginesThatMeetAreAwayAndPlaysTheirGameLast` | pass |
| 10 | Two tournaments: an engine waiting for the next round plays in the other | `RoundModesTests#anEngineWaitingForTheNextRoundPlaysInAnotherTournament` | pass |
| 11 | Progress bar with coloured label and legend; "Games: (6 / 4 / 18)" for Peter's example | `tournamentState.test.ts` ("counts completed, running and pending games by round and in all"); screenshots below | pass |
| 12 | Rounds list counts per round; settings line and form show the mode | screenshots below; `tournamentForm.test.ts` unchanged and green | pass |

`./gradlew build`: 218 server tests and 53 frontend tests green, no ArchUnit rule touched.

## The run by hand

Locally: server from this branch with PostgreSQL 16, four clients (protocol 0.5.0) with two Stockfish 16
engines each (limits 2 loaded, 2 busy), eight entries, 20+0.2.

- **Available cup** (available opponents): rounds 1, 2 and 6 were played at the same time; the header read
  "Games: (2 / 4 / 22)".
  [`available-tournament-dark.png`](screenshots/available-tournament-dark.png),
  [`available-game-wide-light.png`](screenshots/available-game-wide-light.png).
- **Round cup** (round by round): round 1 ran its four games; when two had ended nothing else started; round 2
  started when the last of round 1 ended. The server was restarted during round 2: its four games continued as
  replacement games and round 3 started only after all four had ended.
  [`round-tournament-dark.png`](screenshots/round-tournament-dark.png),
  [`round-tournament-light.png`](screenshots/round-tournament-light.png),
  [`round-tournament-phone.png`](screenshots/round-tournament-phone.png), the compact column on the game page
  [`round-compact-dark.png`](screenshots/round-compact-dark.png) and
  [`round-compact-light.png`](screenshots/round-compact-light.png).

## Deviations from the spec

- In the compact column the Details button sits beside the legend instead of beside the label, so that
  "Round 2, Games: (3 / 1 / 0)" fits on one line in the narrow column.
- A request body that cannot be read now gets a 400 `Failure` that names the innermost field, e.g. an unknown
  value of `format`, `access` or `roundMode`; before, Spring's generic 400 without a field. Other unreadable
  input of the tournament API (a malformed id in a path) gets the same body with "the request cannot be read".
- Pending counts every pairing that is neither done nor running, so an interrupted game waiting for a resume
  counts as pending (grey), as does an aborted game of a cancelled tournament.

## Notes for later features

- The released round is derived from the pairings (`Tournament.releasedRound`); a format with rounds that
  depend on results (Swiss) can build on it.
