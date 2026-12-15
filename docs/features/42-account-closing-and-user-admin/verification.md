# F42: Verification

- **Pull requests:** server #(this PR)
- **Built by:** Claude (project thread "Add account closing and user admin")
- **Reviewed by:** a second Claude agent (see the pull request)

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Closing with the right password: session, client `4001`, token refused, unstarted owned tournament deleted, mail first, e-mail and hash null | `UserManagementTests#aUserClosesTheirAccountWithTheirPassword`; entries, running games, ownerless running tournament and series in `UsersLeaveTests#closingWithdrawsRunningEntriesDeletesUnstartedTournamentsAndLeavesTheRunningOnesWithoutOwner`, `#closingEndsTheSeriesWithoutOwner` | pass |
| 2 | Wrong password keeps the account | `UserManagementTests#aUserClosesTheirAccountWithTheirPassword` (401, still signed in); the throttle (`close:user:`) by review, not asserted | pass, throttle by review |
| 3 | Closed username cannot be registered again | `UserManagementTests#aUserClosesTheirAccountWithTheirPassword` (409); rename uses the same `usernameTaken` | pass |
| 4 | Account without history removed entirely, name free again | `UserManagementTests#anAccountWithoutHistoryGoesEntirelyAndItsNameIsFreeAgain` | pass |
| 5 | Shared book stays without owner | `UserManagementTests#aUserClosesTheirAccountWithTheirPassword`, `#anAdminDeletesAUserWhoIsThenListedAsClosed` | pass |
| 6 | Rankings drop a closed user's setups, their games still count | `RankingsTests#aClosedUserIsNoLongerListedButTheirGamesStillCount`; the fingerprint includes the number of closed accounts, so the next computation runs | pass |
| 7 | Last admin guarded, no self block/delete/demote, configuration admin's flag stays | `UserManagementTests#theLastAdminCannotLeaveAndNobodyBlocksOrDemotesThemselves` | pass |
| 8 | Non-admins get `403`, no menu entry; yolo `404` | `UserManagementTests#onlyAdminsSeeTheUsers`; menu entry only for `account.admin && !account.yolo` (App.tsx); yolo `404` by code review, not tested | pass |
| 9 | List: prefix search, filters, sorts, pages of 50, closed hidden unless filtered | `UserManagementTests#theListFindsFiltersSortsAndPages`, `#anAdminDeletesAUserWhoIsThenListedAsClosed` | pass |
| 10 | Blocking: sessions, clients `4001`, 403/401 at sign-in, unblock restores tokens; entries withdrawn/removed, queue, series paused, dated tournaments wait | `UserManagementTests#blockingEndsSessionsAndClientsUntilUnblocked`, `UsersLeaveTests#blockingKeepsTheTournamentsButTakesThemOutOfTheQueueAndPausesTheSeries`, `UsersLeaveTests#aBlockedOwnersTournamentWaitsAtItsStartTimeUntilTheOwnerIsUnblocked`, `AccountApiTests#everyFailureIsTheSame401…` | pass |
| 11 | Rename refused with unfinished entry; signs in with new name; old name reserved | `UserManagementTests#anAdminRenamesChangesTheAddressConfirmsAndSendsAResetLink`, `UsersLeaveTests#aRenamedOwnerIsShownByTheNewName`; the refusal with an unfinished entry by `Tournaments.involved` (`UsersLeaveTests` checks `involved`), not tested through the API | pass, refusal by review |
| 12 | E-mail change with notice, confirm, reset link, sign out everywhere | `UserManagementTests#anAdminRenamesChangesTheAddressConfirmsAndSendsAResetLink` | pass |
| 13 | Admin deletes: mail, `closed_by`, listed under `closed`, read-only | `UserManagementTests#anAdminDeletesAUserWhoIsThenListedAsClosed` | pass |
| 14 | No game left waiting for a gone client | by design: the account is disabled and its clients are closed before `leave` runs in the director, which withdraws entries and aborts their running games in one step; no race test | by review |
| 15 | Only existing palette tokens | `palette.test.ts` unchanged and green; badges use `success`, `warning`, `info`, `danger`, `muted-foreground`, `border` | pass |

UI: screenshots of the users list and a user's page with the delete confirmation, taken with mocked API data,
are attached to the pull request.

## Deviations from the spec

- A user's connected clients in the list come from the tournament lobby (the clients the server sees now), through
  the `UserTournaments` port, because the account package must not depend on `link`.
- The list has no column for entries in unfinished tournaments, and the user's page shows counts of books, not the
  list, and no engines per client. What closing would do comes inside `GET /api/admin/users/{id}` (`closure`), not
  from a separate `/closure` endpoint. Left for a later change if admins miss them.
- Block and delete confirmations are a browser `confirm` (block) and an inline panel with the typed username
  (delete), not a modal.

## Notes for later features

- Changes that can take an admin away (close, block, delete, demote, an address change that drops a configuration
  admin) run in one transaction under a Postgres advisory lock (`AccountStore.lockAdmins`), so two at the same time
  cannot both pass the last-admin guard.
- `Tournaments` keeps the blocked owners (loaded at start, `unblocked` on unblock): their dated tournaments wait with
  "the owner is blocked" instead of starting.
- A closed user's retired usernames count for history and are dropped from the rankings too.
- An admin's address change deletes the user's pending confirmation and reset links.

- `TournamentRepository` now writes `owner_id` on every save of a tournament or series, so an ownerless tournament
  stays ownerless after a restart.
- `Tournaments` uses a built-in admin account (`ACCOUNTS`) to delete a closing owner's unstarted tournaments; it
  never signs in.
