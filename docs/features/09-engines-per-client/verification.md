# F09: Verification

- **Pull requests:** server [#17](https://github.com/Big-Whoop/bestnode-server/pull/17) (protocol 0.5, server,
  web UI, docs), client: bestnode-client, branch `claude/project-thread-6ang4k` (limits, several engines, seat
  guard)
- **Built by:** Claude (F09 thread)
- **Reviewed by:** a second Claude agent (changes needed, no blockers: binding an entry from before F09 sent no
  event for its new id; binding with several engines also bound an entry whose engine had reported no `id name`;
  a reconnect with the same engines but lower limits did not re-check the entries; engine and client names
  containing `/` made entry ids ambiguous; the game page still showed the client name alone; the wording of a
  refusal. All fixed with tests; the other points are listed under deviations.)

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | `engines` with and without `limits` round-trips; 0.4 messages parse | `MessageJsonTests#roundTrips`, `#readsEnginesWithoutLimitsAsOneGameAtATime`, `#checksTheRangeOfLimits`, `#readsMessagesOfAnOlderMinorVersion` | pass |
| 2 | Several engines with limits accepted; 4004 for no engine, duplicates, too many, limits out of range; no `limits` = 1/1 | `LinkTests#showsSeveralEnginesOfAClientWithItsLimits`, `#refusesInvalidEnginesOrLimits`, `#refusesEngineNamesWithASlash`; `EnginesPerClientTests#aClientWithoutLimitsPlaysOneGameAtATime` | pass |
| 3 | Cost rules: a seat 1/1; own pairing 2 loaded and 1 busy without ponder, 2/2 with | `UsageTests#aSeatCostsOneLoadedAndOneBusyEngine`, `#twoOwnEnginesTakeTurnsWithoutPonderingAndSearchTogetherWithIt`, `#theDefaultsHoldOneGameAtATime`, `#largerLimitsHoldSeveralGames` | pass |
| 4 | Capability check: second engine refused with `loaded` 1, and with `busy` 1 when pondering; ponder on removes the later entry; reconnect with lower limits or without an engine withdraws or removes | `EnginesPerClientTests#entersASecondEngineOfAClientOnlyWhenItsEnginesCanMeet`, `#switchingPonderingOnRemovesTheLaterEngineOfAClientThatCannotLetThemMeet`, `#aReconnectWithLowerLimitsOrWithoutAnEngineWithdrawsTheLaterEntries`; `UsageTests#tellsWhenTwoOwnEnginesCanNeverMeet` | pass |
| 5 | Scheduling: defaults with four engines hold one game, own pairings played, finishes; 4/2 holds two but never more; across tournaments; older client one at a time | `EnginesPerClientTests#aClientWithFourEnginesAndTheDefaultsHoldsOneGameAtATimeAndItsEnginesMeet`, `#largerLimitsHoldTwoGamesAtOnceButNeverMore`, `#theLimitsHoldAcrossTournaments`, `#aClientWithoutLimitsPlaysOneGameAtATime`; over WebSockets `TournamentApiTests#playsARoundRobinOfFourToTheEndAndShowsItLive` (a client with two engines and 2/1: its own pairing is played, never two games at once) | pass |
| 6 | Migration: entries from before bind to the only engine or by `id name`, else withdrawn | `EnginesPerClientTests#bindsAnEntryFromBeforeToTheOnlyEngineOrTheOneWithItsIdName`; storing the binding in `TournamentRepositoryTests#loadsWhatWasStoredAndPlaysTheInterruptedGameAgain` (embedded PostgreSQL); `V4` on a database written by the F04 server by hand (below) | pass, see deviations |
| 7 | API and stream by client and engine, 400/404/409/422; `GET /api/clients` with limits and engines | `TournamentApiTests#playsARoundRobinOfFourToTheEndAndShowsItLive` (400 without engine, 422 unknown engine, 404 second withdrawal, `/api/clients` limits and engines, entries with client and engine in the stream); `TournamentsTests#listsKnownClientsWithTheirEngines` | pass |
| 8 | Client: announces all or the first `announced`; out-of-range limits stop it; own game on two processes; assign beyond limits answered with `end` | client `ServerLinkConfigurationTests#announcesEveryEngineWithTheDefaultLimits`, `#limitsOutOfRangeStopTheStart`, `#anEngineNameWithASlashStopsTheStart`; `ServerLinkApplicationTests#signsInDescribesItsEnginesAndPlaysWhatItIsAssigned` (3 engines, `announced` 2); `GamesTests#playsTwoEnginesOfTheClientAgainstEachOther`, `#answersAnAssignBeyondTheLimitsOrForAnEngineItDoesNotAnnounceWithEnd` | pass |
| 9 | UI logic: entering grouped by client with the new reasons; display names | `tournamentState.test.ts` (`says why an engine of a client cannot enter`, `lets a second engine of a client enter only when its limits let them meet`); display names `client/engine` in `ArbiterTests`, `PgnTests`, `GameStoreTests` | pass |
| 10 | `./gradlew build` green in CI in both repositories, rules unchanged or added to, no test disabled | CI on both pull requests; no ArchUnit rule touched | CI |
| 11 | By hand with Stockfish: three-engine client never plays two games at once, its engines meet; pondering tournament refuses its second engine | Below | pass |

## The run by hand (11)

A local PostgreSQL 16, the server jar with `bestnode.link.open=true` and three client jars with Stockfish 16
(`Threads 1`, `Hash 16`): `box` with three engines `sf-full`, `sf-skill10` (`Skill Level 10`) and `sf-skill5`
(`Skill Level 5`) and the default limits (unlimited/2/1), and `solo1`, `solo2` with one engine `sf` each.

- **Migration.** First the server of `main` (F04) created "Legacy cup" with the entry `legacy` of a one-engine
  client. The F09 server then logged `Migrating schema "public" to version "4 - entries per engine"` and, when
  the client connected, `Tournament Legacy cup: the entry legacy from before F09 is bound to legacy/sf`.
- **Pondering refused.** In a tournament with Ponder on, `box/sf-full` entered; `box/sf-skill10` was refused
  with 422 "box allows only 1 busy engine, so two of its engines cannot meet with pondering"
  ([screenshot](screenshots/enter-ponder.png), the entering list grouped by client with its limits).
- **"F09 cup".** Double round robin of five entries (`box/sf-full`, `solo1/sf`, `box/sf-skill10`, `solo2/sf`,
  `box/sf-skill5`), 10 s + 0.1 s, no ponder. All 20 games ended normally between 13:36:05 and 13:43:59 UTC
  ([game-starts.log](game-starts.log), the server's log lines of the game starts; PGN
  [engines-per-client-by-hand.pgn](engines-per-client-by-hand.pgn)). `box` played 18 games and never two at
  once: each of its games started after its previous one ended. Its own pairings 2.2.1, 2.2.2, 3.2.1, 3.2.2,
  5.3.1 and 5.3.2 were played, each on two Stockfish processes. `solo1` against `solo2` (5.2.1, 5.2.2) ran at
  the same time as `box` games. The `box` client never refused an assignment.

Screenshots: [the running tournament](screenshots/running.png), [finished](screenshots/finished.png),
[an own pairing, box/sf-full against box/sf-skill10](screenshots/own-game.png).

## Deviations

- **Limits on the home page.** The spec lists the limits next to the clients; they are shown in the entering
  list of a tournament page and in `GET /api/clients`, not on the home page, which lists no clients yet.
- **A seat counts until the game's end.** The server frees a client's limits when the game ends; the client
  releases its seat at the same `end`, not when the engine process has exited. Quitting takes milliseconds,
  and the next assignment starts a new process anyway, so a moment with one more process than `loaded` is
  possible.
- **Entry key.** `V4` keeps the column `entrant` as the key and fills it with `<client>/<engine>` (the client
  alone for an entry from before F09 until it is bound), instead of a key of client and engine.
- **Migration test.** Binding and storing it are tested against the embedded database; `V4` on rows written by
  the F04 schema was checked by hand only (above).
- **Old configuration.** A leftover `bestnode.server.engine` in a client's configuration is ignored, not
  refused.
- **Names with `/`.** Engine and client names may not contain `/` (4004 for an engine, the client's start
  stops), because entries are named `<client>/<engine>`.
