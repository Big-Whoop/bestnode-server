# F20: Verification

- **Pull requests:** server and protocol 0.10 from branch `claude/project-thread-53rpq2` (link in its description);
  the client follows in its own pull request in bestnode-client once protocol 0.10.0 is published from `main`.
  Criteria 6, 7 and 10 are filled in with the client pull request.
- **Built by:** Claude (the F20 spec thread).
- **Reviewed by:** a second Claude agent (see the pull request).

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Protocol: `engines` with and without `parallel`, `threads`, `hashMb`; 0.9 messages parse; `limits` with and without `cores` | `MessageJsonTests#carriesParallelGamesThreadsHashAndCores`, `#readsEnginesOfZeroNineWithoutParallelGamesOrCores`, `#choosesHalfTheCoresBetweenOneAndFour` | pass |
| 2 | Link: `parallel` 0 or above `max-parallel-per-engine` closes with 4004; no field = no engine cap; no `cores` = 2 cores | `LinkTests#refusesInvalidEnginesOrLimits` (parallel 0, parallel 65, cores 0); `ParallelGamesTests#automaticGivesHalfTheCoresBetweenOneAndFour` (a client without `cores` gets 1); engines without `parallel` in every older tournament test play unchanged | pass |
| 3 | Scheduling | `ParallelGamesTests#anEngineAllowedSixGamesPlaysSeveralAtOnceButNeverMoreThanSix` (six at once, never seven, finishes), `#oneGameAtATimeWhenTheTournamentOrTheEngineSaysSo`, `#theClientsBusyEnginesStillLimitTheGames` (busy 4), `#anEngineSharesItsGamesBetweenTournamentsTheEarlierFirst`, `#loweringTheLimitWhileRunningStartsNoMoreGamesAndEndsNone`, `#anEngineThatIsAwayStartsItsGamesOneAtATime`. Round by round with 2 games per encounter: partly, see deviations | partly |
| 4 | Machine load: per side the busy engines of its client, peak kept, replacement keeps the maximum, PGN tags and API | `ParallelGamesTests#theMachineLoadCountsTheBusyEnginesOfEachSidesClientAndKeepsItsPeak`, `#aReplacementGameKeepsThePeakOfTheGameItContinues`; `GameStoreTests#storesTheMachineLoadOfEachSideAndReadsItBack`; `PgnTests#writesTheMachineLoadOfBothSidesWhenKnown`. Two own engines count 1 busy without pondering and 2 with it through F09's `Usage` costs (`UsageTests`, unchanged) | pass |
| 5 | Settings: default `auto`, validated, old settings 1, changeable while running, `auto` per cores, per entry | `ParallelGamesTests#theLimitCanBeChangedOnlyWithinRangeAndNotAfterTheEnd`, `#settingsFromBeforeParallelGamesPlayOneGameAtATime`, `#automaticGivesHalfTheCoresBetweenOneAndFour` (16 → 4, 4 → 2, 2 → 1, none → 1, capped by a smaller `parallel`); `parallel.test.ts` (new forms default to automatic) | pass |
| 6 | Client | the client pull request | open |
| 7 | Client UI | the client pull request | open |
| 8 | Server UI: "×n" badge only above 1, form field and round-by-round hint, "n games running", engine details | `parallel.test.ts` (6 tests), `tournamentState.test.ts` (limits with cores), `palette.test.ts` (no new colour: the badge uses `text-muted-foreground`) | pass |
| 9 | `./gradlew build` green, ArchUnit rules unchanged, no test disabled | local `./gradlew build` (all tests, frontend 156 Vitest tests); CI on the pull request | pass |
| 10 | By hand with Stockfish | with the client pull request | open |

## Deviations from the spec

- `maxParallel` "auto" is stored and sent as `0` in the JSON settings (`null` means settings from before F20 and
  reads as 1). The form shows it as "Auto (half the cores, 1 to 4)".
- An away engine (F12) starts its games one at a time by giving it caps of 1 while away; F12's "only when its
  opponent has nothing else left" rule is unchanged.
- A replacement game keeps the peak of the part it continues only within one run of the server; after a restart
  the replacement starts with an unknown peak (the interrupted part's peak is not stored with the running game).
- "n games running" on the entries is computed in the frontend from the running pairings, not sent by the server.
- Criterion 3, round by round with 2 games per encounter: games per encounter arrive with F17; today's double round
  robin puts the two games of a pairing into different rounds, so the case is covered only by the general rule that
  the scheduler starts every pairing of the released round whose entries are under their caps.
- `bestnode.tournaments.max-parallel` (default 32) bounds the number a tournament owner may set; the spec named
  only "1..max".
