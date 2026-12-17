# F43: Verification

- **Pull requests:** server #(this PR); no client change
- **Built by:** Claude (project thread "Show connected users, clients and engines")
- **Reviewed by:** a second Claude agent (see the pull request)

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | A connecting client appears within 2 s with `user/client`, connected-since, for admins software and protocol; disappears within 2 s | `OnlineTests#anEngineWithoutGameOrReservationIsIdleAndUsersAreATreeOfClientsAndEngines`, `OnlineControllerTests#answersTheOverviewAsItIsNow`; end-to-end with three Stockfish clients: shown after 732 to 976 ms | pass |
| 2 | Engine without entry or game is **idle** | `OnlineTests#anEngineWithoutGameOrReservationIsIdleAndUsersAreATreeOfClientsAndEngines` | pass |
| 3 | Entry in a running tournament without game is **reserved**, names tournament and what it waits for, counts in "reserved" | `OnlineTests#anEntryWithoutAGameInARunningTournamentIsReservedAndCountsOnItsClient`, `PresenceTests#anEntryWithoutAGameReservesOneGameOnItsClientAndSaysWhatItWaitsFor`, `#entriesBeforeTheStartReserveNothing`; end-to-end: the third engine of a double round robin showed *reserved, waits for the next round* | pass |
| 4 | Assigned game without `ready` is **starting** | `OnlineTests#theEngineWhoseClockRunsIsOnMoveItsOpponentPlayingAndTheySwapWithEveryMove` (before `PlayStarted`) | pass |
| 5 | On move / playing, swapping with every move within 2 s | `OnlineTests#theEngineWhoseClockRunsIsOnMoveItsOpponentPlayingAndTheySwapWithEveryMove`; end-to-end: swaps seen on the page during real games | pass |
| 6 | Two parallel games: **on move**, "on move in 1, playing in 1" | `OnlineTests#anEngineWithTwoGamesIsOnMoveWhenItIsToMoveInOne`; the text from `gameCounts` in `online.ts` (`online.test.ts`); end-to-end with two parallel games per engine | pass |
| 7 | Held game shows both engines **held** | `OnlineTests#theEngineWhoseClockRunsIsOnMoveItsOpponentPlayingAndTheySwapWithEveryMove` (`GameHeld` with its *held since*, `GameResumed`) | pass |
| 8 | Away entry stays in the tree, muted, with tournament, away since and games; gone when back | `OnlineTests#anAwayEntryStaysInTheTreeUnderItsUserWithItsTournament`, `PresenceTests#anEntryWhoseClientIsGoneIsAwayWithTheGamesItPlaysWithoutIt`; end-to-end: client killed, *away* shown after 536 to 824 ms (screenshot `13-real-away-dark.png`) | pass |
| 9 | Admin bars: used, reserved, free of the hard limits, agreeing with the director's `Usage` | "used" is computed by `Tournaments#presence` with the same `Usage` the scheduler uses, "reserved" from the same footprints; `OnlineTests#anEntryWithoutAGameInARunningTournamentIsReservedAndCountsOnItsClient` | pass |
| 10 | Guests: *User n*, clients numbered per user, opponents too, no username in page or stream; numbers stable; signed-in see names, admins guests count | `OnlineTests#guestsSeeUsersAndClientsNumberedAndNoUsernameAnywhere` (the whole view's text searched for every username), `#aUserKeepsTheirNumberWhileAClientOfTheirsIsConnected`, `#signedInViewersSeeWhoHasTheSiteOpenAndAdminsTheGuests`; with guest spectating off a guest gets `401` on `/api/online` and `/api/online/events` (`GuestSpectatingTests#aGuestSeesNothingButTheSiteAndTheSignIn`) | pass |
| 11 | Game in a tournament the viewer may not see: state, "private tournament", no link or opponent | `OnlineTests#aGameInATournamentTheViewerMayNotSeeShowsOnlyItsState` | pass |
| 12 | Signed-in with the page open is "on the site"; not 5 minutes after the last request without a stream | `WebPresenceTests#aSignedInUserIsOnTheSiteForFiveMinutesAfterTheirLastRequest`, `#anOpenStreamKeepsAUserOnTheSiteAndCountsGuestsUntilItCloses`, `#pagesOutsideTheApiAreNotCounted` | pass |
| 13 | At most one `online` event per second; a slow reader holds nothing back | `OnlineTests#manyChangesBuildTheOverviewAtMostOncePerIntervalAndASlowViewerGetsTheNewest` (1000 changes in 3 s build 4 states; a reader of `Online#updates` requesting one at a time gets the newest). The controller's per-viewer cut (`concatMap` with one ask per state) is covered by `OnlineControllerTests#streamsASnapshotFirst`, not under load | pass |
| 14 | Nothing written to the database | No migration and no repository in the pull request | pass |
| 15 | Header link and badge, filters on desktop and phone; only existing palette tokens | Screenshots `01`–`05` (mock) and `10`–`13` (real server) in the project files; `palette.test.ts` unchanged and green | pass |
| 16 | Architecture rules hold, no test disabled | `ArchitectureTests` (23), full `./gradlew build` | pass |
| 17 | Folding per user and client, *Fold all* / *Unfold all*, filter and chips keep parents | `online.test.ts` (`filterTree`); by hand in the browser | pass |
| 18 | Non-admins see no software, protocol, limits, bars or footprints, on the page or in the stream | `OnlineTests#aSignedInUserSeesNamesButNoClientDetails` (the view is the same object the stream serialises) | pass |

## Deviations from the spec

- **Endpoints.** The stream is `GET /api/online/events` and the current state `GET /api/online`, following
  `/api/boards/events` (F26), instead of `/api/live/online`. The events are the same (`snapshot`, then `online`).
- **Parallel games.** A client's row shows "N games at once" from the engines' games; the configured maximum
  (`parallel.max`) is not shown, because the lobby does not carry it per engine.
- **Director flux.** Instead of the director publishing a flux of reservations, `Online` asks the director for its
  `Presence` (one `ask`) each time it rebuilds, at most once per second plus every 30 s. Same data, no second copy of
  the director's state.
- **No game left.** An entry of a running tournament whose games are all played reserves nothing in the
  director's `Usage` (F22), so its engine shows as *idle*, not *reserved, no game left*.
- **Room.** "Waits for room on `user/client`" is written as "room on a client", so that it names no other user.
- **Header badge** is polled every 30 s (`/api/online`) instead of following the stream on every page, so it can be up
  to 30 s behind; the page itself is live.

## Notes for later features

- `bestnode.online.interval` (1 s), `bestnode.online.web-presence` (5 min) and `bestnode.online.refresh` (30 s) are the
  knobs (`OnlineProperties`).
- Web presence counts only `/api/` requests and open `text/event-stream` responses; it is in memory and resets on restart.
- The Users page has an *Online* column linking to `/online`; `?q=` on `/admin/users` preselects the search.

## Follow-up 2026-12-17: filter chips (PR 178)

The chips now look the same (filled when chosen) and the page opens with all but *Idle*. Criteria 1 and 15 were
re-checked under the new default: `online.test.ts` (default chips, `chipStates`, clients still starting their engines
under *Playing*, `hiddenByStates`) and screenshots `bestnode/online-filter/` in the project files (mocked stream, dark
and light). The earlier screenshots show the old chip look.
