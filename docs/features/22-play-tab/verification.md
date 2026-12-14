# F22: Verification

- **Pull requests:** server with protocol 0.13 ([#77](https://github.com/Big-Whoop/bestnode-server/pull/77), merged)
  and client ([bestnode-client#25](https://github.com/Big-Whoop/bestnode-client/pull/25)), both from branch
  `claude/project-thread-m67zvt`. The client needs protocol 0.13.0, which the server published when #77 merged.
- **Built by:** Claude (the F22 spec thread). Protocol 0.13 replaces F20's `parallel`/`threads`/`hashMb` limits with
  `Limits {threads, memoryMb, autoJoinPercent, autoJoinPick}` and `EngineDescription.footprint`; ADR 0035 is accepted.
- **Reviewed by:** a second Claude agent: no blockers. Fixed after the review: connecting (and a second save of the
  Play tab) is refused with 409 while engines are measured; the measuring pipeline survives a failed check or
  measurement; a relative command is stamped in the engine's working directory and binaries are keyed by engine;
  editing an engine keeps its footprint (it then reads "changed, not measured" until measured again); a footprint
  out of range counts as missing; "All" for Chess960 skips engines without `UCI_Chess960`.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Limits: defaults from the machine, ranges checked at startup and on save, values above the machine refused, old keys ignored with a WARN | client `HardwareTests#emptyLimitsAreTheCoresSeventyFivePercentOfTheMemoryAndHalfForAutoJoin`, `#limitsOutOfRangeAreNamedByTheirProperty`, `#limitsBeyondTheMachineAreRefused`; `SettingsFileTests#limitsBeyondTheMachineAreRefusedOnSave`, `#theClientDoesNotStartWithLimitsBeyondTheMachine`, `#theLimitsAndParallelGamesOfBeforeTheHardLimitsAreIgnored`; `UiApplicationTests#savesThePlayTabAllOrNothingAndMeasuresTheEngines` (400, nothing kept); frontend `footprint.test.ts` | pass |
| 2 | Measurement within 10 %, one engine after another, a failure marks the engine and keeps it unannounced, stale footprints not announced | client `MachineTests#aMeasurementTakesTheThreadsFromTheCpuTimeAndAddsTenPercentToThePeakMemory`, `#thePeakMemoryIsReadFromProcStatus`; `GamesTests#measuresTheThreadsAndPeakMemoryOfOneSearch`, `#anEngineThatCannotStartFailsItsMeasurement`; `UiApplicationTests#measuresTheEnginesOneAfterAnotherAndMarksOneThatFails`; `SettingsFileTests#aFootprintIsStaleOnceTheEngineOrItsFileChanged`; `ServerLinkApplicationTests` (an unmeasured engine is left out of `engines`) | pass, see deviations |
| 3 | Cost rule at the boundaries | server `UsageTests` (one seat, two seats with and without pondering, exactly fitting starts, one thread or one MB more does not, share); client `MachineTests#oneSeatCostsItsFootprintAndExactlyFittingStarts`, `#oneThreadOrOneMegabyteMoreDoesNotFit`, `#twoSeatsOfOneGameTakeTurnsWithoutPonderingAndAddUpWithIt`, `#autoJoinedSeatsAlsoFitTheShareAndSeatsByHandUseWhatItLeaves` | pass |
| 4 | Server scheduling, share, reservations, refusals naming client and limit | server `HardLimitsTests` (`anEngineWithinSixThreadsPlaysSixGamesAtOnceButNeverMore`, `anAutoJoinedEntryStaysWithinTheShareAndAHandEntryUsesTheRest`, `anExpensiveEntryStartsItsGamesAlthoughCheapGamesWait`, `anIdleEntryKeepsItsReservationSoThatItsNextGameStarts`, `enteringOrStartingBeyondTheReservationsIsRefusedNamingTheClient`, `lowerLimitsAfterAReconnectWithdrawTheEntryOfTheTournamentThatStartedLast`); `UsageTests#reservationsKeepRoomForTheNextGameOfEveryIdleEntry`, `#admissionNeedsOneGamePerEntryWithinTheLimitsAndTheShare` | pass |
| 5 | The client's guard answers an assignment beyond its limits with `end` | client `GamesTests#answersAnAssignBeyondTheLimitsOrForAnEngineItDoesNotAnnounceWithEnd`, `#playsSixGamesOfOneEngineInSixProcessesAndRefusesASeventhBeyondTheLimits`, `#gamesOfEntriesThatJoinedByThemselvesStayWithinTheAutoJoinShare` | pass |
| 6 | Play tab: limits, summary, heat notice, matrix with footprint and "at once" following the typed limits, All row, Save with progress | screenshots 1 to 4; `UiApplicationTests` (`PUT /api/play`, measuring progress in the settings view); frontend `footprint.test.ts` | pass |
| 7 | Locked while connected: banner, 409; servers and connect/disconnect usable | client `ConnectionsApplicationTests#theEnginesAndThePlayTabAreLockedWhileConnectedAndTheServersAreNot`; screenshot 5 | pass |
| 8 | Status: load against limits and share, each game's footprint and auto badge | screenshots 6 and 7; the badge comes from `Assign.autoJoined` (server `AutoJoinTournamentsTests#theGamesOfAnEntryThatJoinedByThemselvesAreMarkedForItsClient`, `MessageJsonTests#marksTheAssignOfAnEntryThatJoinedByItself`) | pass |
| 9 | Tournament limit: "No limit" by default, set before the start only, stored `auto` reads as no limit, entries show their cap | server `HardLimitsTests#aTournamentLimitOnlyLowersWhatTheLimitsAllow`, `#storedAutoReadsAsNoLimitAndSettingsFromBeforeParallelGamesPlayOneAtATime`, `#entriesShowHowManyGamesFitTheirClientAndTheTournament`; frontend `parallel.test.ts`; screenshot 8 | pass |
| 10 | Protocol 0.13: limits and footprints in `engines`, out of range 4004, older clients refused | server `LinkTests#showsSeveralEnginesOfAClientWithItsLimits`, `#refusesInvalidEnginesOrLimits`, `#refusesAClientOlderThanHardLimitsWithAnUpdateMessage` (4002, see deviations); client `ServerLinkApplicationTests` (expects `Limits(1, 1024, 25, FIRST)` and footprints) | pass |
| 11 | Order and pick mode, skip rule | server `AutoJoinsTests#firstMatchingTakesTheTopmostEngineThatFits`, `#roundRobinGoesOnAfterTheEngineThatJoinedLastAndWrapsToTheTop`, `#roundRobinSkipsAnEngineThatDoesNotFitAndGivesItTheNextTurn`, `#roundRobinShutsNoEngineOutWhenOneNeverFits`, `#randomTakesOnlyEnginesThatFit`, `#aUserWithTwoClientsHasOneOfThemDrawnAndThatClientPicks`; `AutoJoinTournamentsTests#thePickOfAClientDecidesWhichOfItsMatchingEnginesJoins`; client `UiApplicationTests` (order saved, `withOrder` must name every engine once) | pass |
| 12 | Only named palette colours, none added | `palette.test.ts` in both repositories, unchanged palettes | pass |
| 13 | Screenshots | below | pass |

Also run: server `./gradlew build` and client `./gradlew build` (all tests, ArchUnit, frontend `tsc` and vitest).

## Deviations from the spec

- **CPU ratio only for a search of at least 1 s.** Threads are `max(Threads, ceil(cpu / wall - 0.05))`, but the CPU
  ratio counts only when the measured search took at least a second; a process that answers at once spends its time
  starting up (a JVM test engine showed 4 threads otherwise).
- **Memory without `/proc`** (not Linux) is the configured Hash plus 64 MB, marked "estimated" with an asterisk.
- **Older clients get 4002**, not 4000: 4002 is the code clients already treat as "update the client".
- **`Assign.autoJoined`** (added while building): the server tells the client which seats belong to an entry that
  joined by itself, so that the client checks them against the share and the Status tab shows the badge.
- **LOST is not locked.** The configuration is locked in every phase except offline, refused and lost; while the
  client reconnects after a lost connection it is locked again.
- **Connect waits for the measurement.** Connecting, authorizing and saving the Play tab are refused with 409 while
  engines are measured, so a server never sees engines without their footprints.
- **Save is enabled without changes**, so that engines whose file changed on disk can be measured. Since
  2026-12-14 (Peter) it measures only engines whose footprint is missing, failed or stale; **Measure all again**
  measures every enabled engine on purpose (`UiApplicationTests#measuresTheEnginesOneAfterAnotherAndMarksOneThatFails`:
  a second save keeps an unchanged footprint, Measure all again measures in order, 409 while measuring).
- **Stale footprints** are detected by a digest of command, arguments, working directory and options plus the
  command file's size and modification time; they show as "changed, not measured".

## Screenshots

Taken with the built web UIs against stubbed data (five engines: measured, stale, never measured, failed).

1. The Play tab offline, light and dark:
   ![Play tab, light](verification/01-play-light.png)
   ![Play tab, dark](verification/02-play-dark.png)
2. Editing: the thread limit typed as 20, the summary and "at once" follow:
   ![Editing](verification/03-editing-light.png)
3. Measuring after Save:
   ![Measuring, dark](verification/04-measuring-dark.png)
   ![Measuring, light](verification/04b-measuring-light.png)
4. Locked while connected:
   ![Locked, light](verification/05-locked-light.png)
   ![Locked, dark](verification/05b-locked-dark.png)
5. Status with the load against the limits and the auto badge:
   ![Status, light](verification/06-status-light.png)
   ![Status, dark](verification/07-status-dark.png)
6. The server's tournament form with the optional limit:
   ![Tournament limit](verification/08-tournament-limit-light.png)

Nothing was deployed to the dev server.
