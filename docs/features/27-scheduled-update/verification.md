# F27: Verification

- **Pull requests:** server (with protocol 0.15) first, then client, both from branch `claude/project-thread-k8xhen`
  (links in the PR descriptions). The client PR needs protocol 0.15.0, which the server PR publishes when it merges.
  Client: [bestnode-client#40](https://github.com/Big-Whoop/bestnode-client/pull/40) (merged). The run by hand was
  done with F28 (see its verification).
- **Built by:** Claude (the F27/F28 spec thread), on main after F26 and #109; the migration is `V19__site_update.sql`.
- **Reviewed by:** a second Claude agent (see the pull request).

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Schedule, change and cancel only by admins (`401`/`403`); T at least a minute ahead; the schedule outlasts a restart before T; a start after T (server down across T) ends it instead of stopping again | `ScheduledUpdateTournamentsTests#onlyAdminsScheduleAnUpdateAtLeastAMinuteAheadWithVersionsThatLookLikeVersions`, `#theStartAfterTheUpdateEndsItAndAScheduledOneKeepsItsTimer` | pass |
| 2 | No new game from `T − (2 × initial + 120 × increment) − 5 min` on; games assigned before go on | `#aTournamentGetsNoNewGameFromItsCutoffOnAndAgainOnceTheUpdateIsCancelled`, `#aGameAssignedBeforeTheCutoffStartsAndOneAfterItWaits` (available-opponents mode); round by round, due games with an away engine and parallel games go through the same filter of running tournaments in `schedule()`, auto-join through `candidates()` | pass (round by round, away engines and parallel games by code) |
| 3 | A client is told `free` once, gets no game and no auto-join candidate until the update; cancelling tells it and lets it play | `#everyClientHearsOfTheUpdateAndIsToldOnceItGetsNoMoreGame`, `#aFreeClientStaysFreeEvenIfAShortTournamentCouldStillFit`, `#aTournamentGetsNoNewGameFromItsCutoffOnAndAgainOnceTheUpdateIsCancelled`; a client back before its former connection was noticed as gone is told again: `ClientRegistryTests#aClientBackBeforeItsFormerConnectionWasNoticedAsGoneIsToldAgain` | pass |
| 4 | A free 0.15 client with automatic installation installs at once | client `UpdatesApplicationTests#installsAtOnceAVersionTheServerNeedsAlthoughOneWasInstalledByItselfToday` | pass |
| 5 | At T: `update` with `reconnectAt` = T + 2 min to every client, close 1001, the running games interrupted for replacement games (F06) | `#atTTheClientsAreToldToUpdateAndNoGameStartsAnyMore`, `ClientRegistryTests#aScheduledUpdateIsToldOnlyToClientsThatKnowItAndTheStopForItSaysGoingAway`; the stop goes through the director's usual stop, which interrupts running games (F06, `RestartTests`) | pass |
| 6 | Client installs or shows the notice; no reconnect before T + 2 min | client `ConnectionsMaintenanceApplicationTests#waitsForTheServersUpdateBeforeConnectingAgainAndForgetsItOnceTheServerIsBackOrCancelsIt`, `maintenance.test.ts`; by hand: told at 19:11:33, reconnected 19:13:36 and 19:13:41 for T + 2 min = 19:13:33 | pass |
| 7 | After the start the update is `done`, games are assigned again; an admin's own pause stays | `#theStartAfterTheUpdateEndsItAndAScheduledOneKeepsItsTimer` (the site pause is a separate row and is not touched) | pass |
| 8 | A client below the minimum protocol is refused with a reason; a 0.14 client gets no `maintenance` | `LinkTests#refusesAClientOlderThanHardLimitsWithAnUpdateMessage`, `LinkPropertiesTests`, `ClientRegistryTests#aScheduledUpdateIsToldOnlyToClientsThatKnowItAndTheStopForItSaysGoingAway`; the client's notice: client banner (`MaintenanceBanner`, `maintenance.test.ts`) | pass |
| 9 | Without F28 the server stops with exit code 0 at T | `SelfUpdateTests#stopsForItsOperatorWithoutAVerifiedVersion` (the director stops through `UpdateInstaller.stopFor` on the blocking edge, after the clients were told) | pass |
| 10 | Yellow notice top centre, cutoff line, Update card, existing palette names only | `update.test.ts`; `bg-warning`, `text-warning` only; `palette.test.ts` unchanged | pass (server) |
| 11 | `./gradlew build` green; rules unchanged; no test disabled | server `./gradlew build` (3007 tests with F28); client `./gradlew build` | pass |
| 12 | By hand with Stockfish | two Stockfish clients, two tournaments, update to 0.10.2 at T: see F28 verification, run by hand | pass |

## Deviations from the spec

- **Property name and default of the minimum protocol:** `bestnode.link.minimum-protocol`, default `0.13` (the hard
  limit of F22), instead of `bestnode.clients.minimum-protocol` with the server's own minor. `bestnode.clients` is
  already the list of known clients (`ClientsProperties`), and a default of the server's own minor would refuse every
  0.14 client the moment 0.15 is deployed; a release that needs newer clients sets the property.
- **Where the UI reads the update:** `GET /api/site/update` (public, polled every 60 s by the notice) instead
  of a field of `GET /api/site` and its stream. The site settings are cached by the pages and admins only change
  them; a separate small endpoint kept the site view unchanged.
- **The refusal reason** names only the protocol ("update the client: this server needs protocol 0.15"), not a
  client version: the link knows no client releases, and a scheduled update's client version is gone once the
  update is done. The client's notice adds what its update check finds.
- **The client version** is a field the admin fills (or leaves empty) until F28 takes it from the server release's
  manifest.
