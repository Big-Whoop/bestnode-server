# F41: Keep one's own engines out of one's own tournaments — verification

Built on branch `claude/project-thread-sngp9p` (2026-12-15) in two steps: PR 147, then the rework after Peter's
correction of 09:35 ("Das ist nur gegen Autojoin"): the choice binds only auto-join; engine slots, entries by hand,
requests and fillers are never refused or warned about. Tournament tests, architecture tests and the frontend tests
(`tsc --noEmit`, `vitest run`) green locally (JDK 25); `./gradlew build` on CI.

| # | Criterion | How it was checked |
|---|---|---|
| 1 | New tournament stores `["other-users"]`; stored before F41 reads all three; `PUT` without it keeps it; empty refused; clone and series keep it | `EngineJoinTournamentsTests.aNewTournamentLetsInOnlyOtherUsersAndOneStoredBeforeLetsInEveryone`, `aChangeIsNeverRefusedForTheEntriesAndAChangeWithoutTheChoiceKeepsIt`; `SeriesTests.aNewSeriesGivesItsOccurrencesTheDefaultChoiceAndAChangeWithoutItKeepsIt`; clone: the form copies `engineJoin` (`formOf`), `tournamentForm.test.ts`. |
| 2 | Default: owner's engine slot, open slot by hand and filler accepted; auto-join leaves the owner's engines out; other users as before | `byDefaultAutoJoinLeavesTheOwnersEnginesOutButTheOwnerAddsThemByHand` (engine slot, Enter and filler on two clients accepted; candidates only bob and carol; all six enter at the start). F05/F21/F30 tests green without any F41 setting (the helpers PR 147 added to them are gone again). |
| 3 | `same-client`: more of a client already in, none of a further client | `sameClientLetsAutoJoinAddTheOwnersEnginesOnlyFromTheClientAlreadyIn` (candidates alice/pc and bob; the draw adds lc0 and komodo of alice/pc, not the laptop); `sameClientKeepsTheDrawOnTheClientOfTheOwnersFirstDrawnEngine` (no owner engine before the draw: both drawn engines share one client). |
| 4 | `other-clients`: one per further client; a second engine of a client by hand accepted | `otherClientsLetsAutoJoinAddOneOfTheOwnersEnginesPerFurtherClient` (filler alice/pc/lc0 accepted; the draw takes one of alice/pi's two engines and leaves the last open slot free). |
| 5 | Fillers always enter, and count as already in | `theOwnersFillersAllEnterWhateverTheChoice` (default setting, fillers on two further clients); `theOwnersFillerCountsAsAlreadyInForAutoJoin` (only My other clients: a filler on alice/pi keeps alice/pi/lc0 out of auto-join). |
| 6 | Without `other-users`: open and user slots accepted, others enter by hand, auto-join adds only the owner's | `withoutOtherUsersAutoJoinTakesOnlyTheOwnersEnginesAndOthersStillEnterByHand`. |
| 7 | A change is never refused for the entries | `aChangeIsNeverRefusedForTheEntries…`. |
| 8 | Series: default leaves the owner's engines out of auto-join; owner's engine slot accepted | `SeriesTests.aNewSeriesGives…` (occurrence stored with `["other-users"]`, engine slot of the owner accepted, only-mine with open slots accepted). |
| 9 | Form: checkboxes under the auto-join switch, dimmed while auto-join fills nothing, only an empty choice blocked, slots never warned about; page; palette | `tournamentForm.test.ts` (only the empty check; own engines on two clients and invitations without other users give no problem), `formSections.test.ts` (summary and page words), `palette.test.ts` green; screenshots below (mocked API). |

Screenshots (three own engines on two clients, no warning): auto-join on with open slots
[light](verification/on-light.png) / [dark](verification/on-dark.png); no open slots, checkboxes dimmed
[light](verification/off-light.png) / [dark](verification/off-dark.png). Only existing palette names; the checkboxes
are native, as elsewhere in the form.

Deviations and notes:

- The owner's engines "already in" are the owner's active entries, fillers and engine slots plus those drawn earlier
  at the start. Fillers count before they are drawn because the draw fills invited user slots before fillers
  (review finding).
- An empty choice blocks saving only while the checkboxes can be used; otherwise the form sends the default.
- In yolo mode the form hides the checkboxes and sends all three; the server ignores the choice without an owner.
- The tournament page shows "Auto-join adds: …" only when auto-join is on; the summary line adds its words only when
  auto-join can fill something.
- `RestartTests` and `TournamentApiTests` failed in a full local run of the tournament package as root and passed
  alone; `RestartTests` fails the same way on `main` locally.
