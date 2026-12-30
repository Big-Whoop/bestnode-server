# F53: Verification

- **Pull requests:** server (this one), client #56
- **Built by:** Claude (project thread "Harden BestNode against new vulnerabilities")
- **Reviewed by:** a second Claude agent, see the pull request

## Acceptance criteria

Short names: `SU` is `ScheduledUpdateTournamentsTests` (the scheduler with a fixed clock), `AP` is `ArbiterPauseTests`
(one game with virtual time), `RT` is `RestartTests` (the real server and PostgreSQL, stopped and started).

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Every update holds the games, stops only once all are held and written, and goes on with the same ids, moves and clocks | `SU#newGamesStartUntilTAndThenTheRunningOnesAreHeldAndTheServerUpdatesOnceAllAreWritten`, `#earlyAccessHoldsTheGamesAtOnceAndUpdates`, `#theMachinesUpdaterHoldsTheGamesUntilItLiftsThePauseOrItsTimeIsOver`; `RT#aGameHeldForMaintenanceGoesOnAfterTwoRestartsWithTheSameClocks` compares the clocks to the millisecond; by hand, below | pass |
| 2 | A move under way is played and charged; one longer than the limit makes the update wait and the games go on | `AP#holdsTheGameAfterTheMoveUnderWayAndItsClocksStand`; `SU#anUpdateWaitsAnHourForALongMoveAndIsTriedAgainSixHoursLater` | pass |
| 3 | No `go` before both engines are ready and both round trips are measured | `GameRunnerTests#theFirstGoWaitsUntilBothRoundTripsAreMeasured` | pass |
| 4 | The server's delay at the first move after a hold costs neither clock nor budget | `AP#whatTheServerIsSlowAtTheFirstMoveAfterAHoldIsNotCharged`, `#anEngineStillPaysItsOwnTimeAndDelaysBeyondTheAllowance` | pass |
| 5 | Back within 10 minutes: the held game with its clocks; not back: a draw no ranking counts, games not yet started start without it | `SU#aHeldGameWhoseClientsAreBackWithinTheLimitIsLeftAlone`, `#aClientThatIsNotBackWithinTheLimitMakesItsHeldGameADraw`, `#theNextGameWaitsForAClientTheUpdateCutOffAndThenStartsWithoutIt`, `#aSecondStopWhileTheClientsComeBackGivesThemTheirTimeAgain`; `RankingStoreTests`; `InterruptedGamesTests` for the 15 minutes of an unannounced restart | pass |
| 6 | A version that does not start is undone, the held games go on under the previous one | `SU#anUndoneVersionFailsTheUpdateAndAPendingEarlyAccessUpdateGoesOnAfterAStart`, `#afterTheUpdateTheGamesGoOnOnlyOnceTheNewVersionHasProvenItself`; by hand, below | pass |
| 7 | An admin's pause and an update's outlast each other | `SU#anAdminsPauseOutlastsTheUpdatesAndTheOtherWayRound` | pass |
| 8 | Maintenance: `404`, `403`, `409`; outlasts two restarts; ends at `until` | `MaintenanceApiTests`; `RT#aGameHeldForMaintenanceGoesOnAfterTwoRestartsWithTheSameClocks`; `SU#theMachinesUpdaterHoldsTheGamesUntilItLiftsThePauseOrItsTimeIsOver` | pass |
| 9 | The client keeps its engine processes and does not update while a seat is held; clients too old for the new version finish their games first | client `GamesTests#aHeldSeatThatIsNotAssignedAgainEndsAfterItsLongerTimeout`, `UpdatesApplicationTests#waitsWithAnAutomaticUpdateWhileTheServerHoldsAGameAndWhileItIsAway`; `SU#clientsTooOldForTheNewVersionFinishTheirGamesWhileTheOthersPlayOn`, `#anOldClientThatLeavesDuringItsGameStillFinishesIt`; engine processes by hand, below | pass |
| 10 | Both builds green, rules unchanged, no test disabled | `./gradlew build` in both repositories | pass |
| 11 | By hand, 20 games at once at 10 s + 0.1 s | below | pass |

## By hand

On 2026-12-26, on one computer with 4 cores: the server with its launcher (bundled 1.1.0, then 1.1.4, releases signed
with a test key and served locally), PostgreSQL 16, Caddy in front, two clients with four Stockfish 16 each. One tournament
at 10 s + 0.1 s, 30 games at once, 60 engine processes. All held games were compared before and after through
`GET /api/games/{id}`.

| What | Away | Held | Same clocks and moves | All games go on | Engines of held games |
|---|---|---|---|---|---|
| Self-update 1.1.4 to 1.1.6 | 6 s, clients connect again after 33 s | 30 | 30 | yes | the same processes |
| Update to 1.1.5, which does not start, undone | 6 s, clients connect again after 32 s | 30 | 30 | yes | the same processes |
| PostgreSQL and Caddy restarted during a maintenance pause of 46 s | 5 s | 30 | 30 | yes | the same processes |
| Server, PostgreSQL and Caddy down as in a reboot, during a maintenance pause of 55 s | 47 s | 30 | 30 | yes | the same processes |

- Every game was held within 1 s. The shortest clock while held was 0.6 s; that game went on too.
- The longest first move after a hold was charged 1.2 s, the median 0.15 to 0.19 s, as in the rest of the games.
- 668 games ended; none on time, none by an absence or a rule of this feature.
- A first round with the server at 1.1.0 and 1.1.1 found two problems, both fixed, and the table is from after the fixes:
  - **The client stopped for good** once as many engines were silent as the computer has logical CPUs, for longer than
    30 s: it did not connect again. Fixed in the client (its ADR 1011). A hold must not meet clients without the fix, so
    the client is released first.
  - **A second update waited the whole 10 minutes** after the first, although every client was back. The wait now ends
    once all are back and every game goes on (`SU#nobodyIsWaitedForAnyMoreOnceEveryClientIsBackAndItsGameGoesOn`).
- Not tried by hand: a real reboot of play.bestnode.org. It follows with the machine's updater, when no tournament runs.

## Review

In three rounds the second agent found the normal path sound and these gaps, all closed with a test in `SU` or `AP`:

- A client that connected only during the pause, or was still on its way back after a crash, was not waited for afterwards.
- After a crash with an update due, the server updated before any client was back and before it had proven itself.
- A client too old for the new version that was away when the pause began was updated over in the middle of its game.
- A game could stay held for good when a client gave its seat back and then left, or left again just after the 10 minutes.
- A scheduled update that was waiting when the server crashed counted as done without being installed.
- A next update could count games as held that were just going on, and an engine that never got ready kept its game held.
  Now the pause ends only when each of its games went on or ended, after at most another 10 minutes.
- An engine still loading at the end of the 10 minutes could pay for it with its clock.
- An engine that ended while loading left its connected client counted as away. It gets another engine, and no clock
  runs for it meanwhile.
- A lost write of a move held all games for an hour every 6 hours; now for 2 minutes.

The hand test ran before these changes, which concern crashes and clients coming and going, not its cases.

## Deviations from the spec

- **The 10 minutes end early** once every client is back and every game goes on, so that a next update need not wait.
- **A client that is already leaving** (its own automatic update, or its user's "disconnect after the games") when the
  hold begins gives its held seat back. The game goes on with a fresh engine and the same clocks once the client is
  back, or becomes the draw after 10 minutes. Its engine's hash is lost.
- **A client that is away while it is its turn** is held only after its move or its flag: its clock was running
  because it left, not because of the update.
- **An admin's own pause** that holds a game of a client too old for the new version puts the update off until the admin
  resumes the tournament.

## Notes for later features

- A release that raises `bestnode.link.minimum-protocol` must let its clients update first: `release.yml` writes the
  number into `update.json`, and the server that installs it waits for the games of older clients.
- The proxy must not pass `/api/site/maintenance` on to the internet; the token protects it, but nobody outside needs it.
