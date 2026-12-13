# F20: Verification

- **Pull requests:** server and protocol 0.10 from branch `claude/project-thread-53rpq2` (link in its description);
  the client follows in its own pull request in bestnode-client (branch `claude/project-thread-53rpq2`) once
  protocol 0.10.0 is published from `main`. Criteria 6 and 7 name the client's tests; they pass locally against
  protocol 0.10.0 from `publishToMavenLocal`, and the client pull request's CI checks them again.
- **Built by:** Claude (the F20 spec thread).
- **Reviewed by:** second Claude agents, one per pull request. Client: one major (the startup check used the
  logical CPUs as cores before they were read and could refuse a valid configuration) and minors (a warning that
  never went away for engines without a `Threads` option, tests for the startup refusal of `parallel` and the
  exact heat notice), all fixed. Server: two majors in the code (a replacement game's peak keyed without its
  tournament, peaks kept for games never replaced) and two tests that could not fail (six at once, away engine),
  all fixed; minors fixed (early loads cleared when full, an edit keeps `maxParallel`, a value set through the API
  shown in the select) or listed below (the load's shape in the API).

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Protocol: `engines` with and without `parallel`, `threads`, `hashMb`; 0.9 messages parse; `limits` with and without `cores` | `MessageJsonTests#carriesParallelGamesThreadsHashAndCores`, `#readsEnginesOfZeroNineWithoutParallelGamesOrCores`, `#choosesHalfTheCoresBetweenOneAndFour` | pass |
| 2 | Link: `parallel` 0 or above `max-parallel-per-engine` closes with 4004; no field = no engine cap; no `cores` = 2 cores | `LinkTests#refusesInvalidEnginesOrLimits` (parallel 0, parallel 65, cores 0); `ParallelGamesTests#automaticGivesHalfTheCoresBetweenOneAndFour` (a client without `cores` gets 1); engines without `parallel` in every older tournament test play unchanged | pass |
| 3 | Scheduling | `ParallelGamesTests#anEngineAllowedSixGamesPlaysSeveralAtOnceButNeverMoreThanSix` (six at once, never seven, finishes), `#oneGameAtATimeWhenTheTournamentOrTheEngineSaysSo`, `#theClientsBusyEnginesStillLimitTheGames` (busy 4), `#anEngineSharesItsGamesBetweenTournamentsTheEarlierFirst`, `#loweringTheLimitWhileRunningStartsNoMoreGamesAndEndsNone`, `#anEngineThatIsAwayStartsItsGamesOneAtATime`. Round by round with 2 games per encounter: partly, see deviations | partly |
| 4 | Machine load: per side the busy engines of its client, peak kept, replacement keeps the maximum, PGN tags and API | `ParallelGamesTests#theMachineLoadCountsTheBusyEnginesOfEachSidesClientAndKeepsItsPeak`, `#aReplacementGameKeepsThePeakOfTheGameItContinues`; `GameStoreTests#storesTheMachineLoadOfEachSideAndReadsItBack`; `PgnTests#writesTheMachineLoadOfBothSidesWhenKnown`. Two own engines count 1 busy without pondering and 2 with it through F09's `Usage` costs (`UsageTests`, unchanged) | pass |
| 5 | Settings: default `auto`, validated, old settings 1, changeable while running, `auto` per cores, per entry | `ParallelGamesTests#theLimitCanBeChangedOnlyWithinRangeAndNotAfterTheEnd`, `#settingsFromBeforeParallelGamesPlayOneGameAtATime`, `#automaticGivesHalfTheCoresBetweenOneAndFour` (16 → 4, 4 → 2, 2 → 1, none → 1, capped by a smaller `parallel`); `parallel.test.ts` (new forms default to automatic) | pass |
| 6 | Client: `parallel` and search threads refused at startup and with 400; assign beyond `parallel` ends; six games in six processes; `engines` with `parallel`, `threads`, `hashMb`; automatic limits | client `SettingsFileTests#engineSettingsThatSearchWithMoreThreadsThanTheMachineHasAreRefused`, `#theClientDoesNotStartWithMoreSearchThreadsThanTheMachineHas`, `#automaticLimitsAreLeftOutOfTheFileAndReadBackAsAutomatic`; `UiApplicationTests#refusesParallelGamesOutOfRangeAndMoreSearchThreadsThanTheMachineHas`; `GamesTests#playsSixGamesOfOneEngineInSixProcessesAndRefusesASeventh`, `#describesItsParallelGamesAndTheThreadsAndHashItPlaysWith`; `MachineTests` (cap, two own engines); `ServerLinkConfigurationTests#theLimitsDefaultToAutomaticAndAreChecked` (2, 4, 16 cores; set values stay); `ServerLinkApplicationTests` (`cores` and `threads` sent); `HardwareTests` | pass |
| 7 | Client UI: budget line, heat notice on the engines page and the limits, each warning exactly when its condition holds, "cores unknown" | client `budget.test.ts` (9 tests), `limits.test.ts`, `reconnect.test.ts` (`parallel` asks for a reconnect), `palette.test.ts`; screenshots `client-engines-light.png`, `client-limits-light.png` | pass |
| 8 | Server UI: "×n" badge only above 1, form field and round-by-round hint, "n games running", engine details | `parallel.test.ts` (6 tests), `tournamentState.test.ts` (limits with cores), `palette.test.ts` (no new colour: the badge uses `text-muted-foreground`) | pass |
| 9 | `./gradlew build` green, ArchUnit rules unchanged, no test disabled | local `./gradlew build` (all tests, frontend 156 Vitest tests); CI on the pull request | pass |
| 10 | By hand with Stockfish | see "By hand" below: up to 4 games of one engine at once (scaled to the container's 4 threads), "×n" badges, `WhiteLoad`/`BlackLoad` in every game of the PGN, the same tournament with `maxParallel` 1 one game at a time | pass, scaled down |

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
- The machine load is sent as `load: {now, peak}` (each `{white, black}`) in `GET /api/games/{id}` and the game
  list, and as its own SSE event `load` whenever it changes, instead of `whiteLoad`/`blackLoad` fields on the
  `game` and `clock` events: the tournaments know the load, not the game, so it travels on its own event.
- An edit of a tournament before its start that leaves out `maxParallel` keeps the stored value (1 for settings
  from before F20); a new tournament without it gets `auto`.
- `bestnode.tournaments.max-parallel` (default 32) bounds the number a tournament owner may set; the spec named
  only "1..max".

- The client counts a `Threads` or `Hash` that is not configured as 1 thread and 16 MB when it refuses a save (it
  does not start the engine for that); the web UI uses the engine's own defaults once the engine has been read and
  says so in a muted note, and warns only while they are unknown.
- The client's per-engine search threads use the smaller of `parallel` and `busy` for each engine (the spec's sum
  used `parallel` alone), which is never more than the spec's figure.
- The physical cores are read right after the client starts; until then (milliseconds, long before any connect)
  the logical CPUs count as cores. The check at startup runs before that read: an automatic `busy` is then
  computed from half the logical CPUs as cores (two threads per core), so that it never refuses a configuration
  the read cores allow; on a machine without hyperthreading a configuration with automatic `busy` that is too
  wide is refused at the next save in the web UI instead of at startup.
- The client's refusal names the property: "bestnode.engines: up to 24 search threads, but this machine has 16
  threads (lower parallel, Threads or bestnode.limits.busy)", at startup and as the web UI's 400.
- On the client's status page an engine without a cap of its own shows "n of busy games".
- The engines page shows "Games at once" as a line of each engine's entry (the page is a list, not a table).
- `GamesTests#anEndWhilePonderingStopsItAndQuits` failed once locally with a dropped `CancellationException` from
  `FluxSwitchOnFirst` and passed three times in a row after; the test and the code it covers are not touched by F20.

## By hand

In the cloud container (4 cores / 4 threads, 13 GB, Stockfish 16, PostgreSQL 16): the server in yolo mode and
three clients on the same machine. `client-a` with Stockfish `sf` (`parallel` 4, `Threads` 1, `Hash` 16, `busy` 4,
`loaded` 5); `client-b` with `e1`, `e2` and `client-c` with `e3`, `e4` (each `parallel` 1, `busy` 2). Double round
robin of the five engines, available opponents, 5 s + 0.1 s, no pondering, 20 games. The container has 4 threads,
so the spec's 6 games and 16-core machine are scaled to 4; the three clients share the 4 threads, so the wall
clock gains little.

| Tournament | `maxParallel` | Most `sf` games at once (polled each second) | Wall clock |
|---|---|---|---|
| Parallel cup | 4 | 4 | 231 s |
| One at a time cup | 1 | 1 | 261 s |

Game starts in the server log of "Parallel cup" (the opponents' busy limit decides who plays first):

```
22:30:08.727 Tournament Parallel cup: game 1.1.1 yolo/client-b/e1 - yolo/client-c/e4 starts
22:30:08.728 Tournament Parallel cup: game 1.2.1 yolo/client-b/e2 - yolo/client-c/e3 starts
22:30:55.655 Tournament Parallel cup: game 2.2.1 yolo/client-a/sf - yolo/client-b/e1 starts
22:30:55.655 Tournament Parallel cup: game 5.2.1 yolo/client-c/e4 - yolo/client-a/sf starts
22:31:05.705 Tournament Parallel cup: game 3.1.1 yolo/client-b/e2 - yolo/client-a/sf starts
```

The machine load in the PGN of "Parallel cup" (`[WhiteLoad "4"]` on `sf`'s games while it held four, 1 or 2
elsewhere; every one of the 20 games carries both tags):

```
[Round "2.2.1"]
[White "yolo/client-a/sf (Stockfish 16)"]
[Black "yolo/client-b/e1 (Stockfish 16)"]
[WhiteLoad "4"]
[BlackLoad "2"]
```

Screenshots in `screenshots/`: `game-running-light.png` (badges "×4" on `sf` and "×2" on `e1`),
`game-finished-light.png`, `tournament-running-light.png`, `client-engines-light.png` (budget line and heat
notice), `client-limits-light.png` (the machine line, set limits, heat notice; empty fields show "auto: n"), `client-status-light.png`.
