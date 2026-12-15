# F41: Keep one's own engines out of one's own tournaments — verification

Built on branch `claude/project-thread-sngp9p` (2026-12-15). Tournament tests, architecture tests and the frontend
tests (`tsc --noEmit`, `vitest run`) green locally (JDK 25); `./gradlew build` on CI.

| # | Criterion | How it was checked |
|---|---|---|
| 1 | New tournament stores `["other-users"]`; stored before F41 reads all three; `PUT` without it keeps it; empty refused; clone and series keep it | `EngineJoinTournamentsTests.aNewTournamentLetsInOnlyOtherUsersAndOneStoredBeforeLetsInEveryone`, `aChangeTheEntriesBreakIsRefusedAndAChangeWithoutTheChoiceKeepsIt`; `SeriesTests.aNewSeriesKeepsItsOwnersEnginesOutOfItsOccurrencesUnlessItSaysOtherwise`; clone: the form copies `engineJoin` (`formOf`), `tournamentForm.test.ts`. |
| 2 | Default: owner's engine slot, open slot by hand, request, filler refused; auto-join leaves them out; other users as before | `EngineJoinTournamentsTests.byDefaultTheOwnersEnginesStayOutAndOtherUsersJoinAsBefore` (engine slot 422 `engineJoin`, Enter 422, candidates and draw only bob and carol, bob still brings a filler); requests and fillers go through the same check (`whyNot`). All F21/F30 tests green; tests whose owner plays their own engines say so with all three choices. |
| 3 | `same-client`: two engines of one owner client; second client refused | `sameClientLetsInSeveralOfTheOwnersEnginesFromOneClientOnly` (create with two clients 422, laptop Enter 422, auto-join adds the third pc engine, not the laptop's). |
| 4 | `other-clients`: one per owner client | `otherClientsLetsInOneOfTheOwnersEnginesPerClient` (two slots on one client 422 naming both, filler on the same client 422, the draw takes one of alice/pi's two engines); `theOwnersFillersOnSeveralClientsAllEnterWithOneEnginePerClient` (a drawn filler counts once). |
| 5 | Both owner choices: any owner engines | `bothOwnerChoicesLetInAnyOfTheOwnersEngines`. |
| 6 | Without `other-users`: open and user slots refused, others' entries refused | `withoutOtherUsersOnlyTheOwnersEnginesPlay` (400 `openSlots`, 400 `slots`); `aChangeTheEntriesBreak…` (422 naming bob's entry). |
| 7 | A change the entries break is refused, naming them | `aChangeTheEntriesBreakIsRefusedAndAChangeWithoutTheChoiceKeepsIt`. |
| 8 | Series with the default: occurrences leave the owner's engines out | `SeriesTests.aNewSeriesKeeps…` (occurrence stored with `["other-users"]`; a series is checked as it will be stored: an engine slot of the owner's under the default 422 `engineJoin`, a change to only the owner's engines with open slots 400); series stored before F41 open occurrences with all three (code in `openOccurrence`). |
| 9 | Form: three checkboxes, sent, empty blocked, open/invited disabled without Other users, summary words; tournament page; palette | `tournamentForm.test.ts` (engine slot checks, defaults, stored-before), `formSections.test.ts` (summary and page words), `palette.test.ts` green; screenshots below (mocked API). |

Screenshots: default [light](verification/default-light.png) / [dark](verification/default-dark.png); Same client
with engines of two clients, the problem shown at once [light](verification/same-client-problem-light.png) /
[dark](verification/same-client-problem-dark.png); only the owner's engines, open slots and invitations disabled
[light](verification/only-mine-light.png) / [dark](verification/only-mine-dark.png). Only existing palette names
(`text-danger`, `text-muted-foreground`); the checkboxes are native, as elsewhere in the form.

Deviations and notes:

- Second-agent review: fixed a filler counted twice in the start draw, series checked against the stored choice
  and the owner's engine slots, a misplaced doc comment. Without Other users a user slot for the owner is refused
  too, as the spec says for user slots.

- The form also checks the engine slots against the choice, so the problem shows before Create; the server checks
  the same.
- Refusals of an entry use the reasons "this tournament takes no engines of its owner", "this tournament takes the
  owner's engines from only one client", "this tournament takes one engine per client of the owner" and "this
  tournament takes only its owner's engines" (the spec's wording, made into sentences).
- With only the owner's choices, a change that would leave other users' entries is refused naming them before the
  open-slots check, so it answers 422 `engineJoin` rather than 400 `openSlots`.
- In yolo mode the form hides the checkboxes and sends all three; the server ignores the choice without an owner.
- `RestartTests` failed twice in a full local run of the tournament package as root and passed alone; it fails the
  same way on `main` locally, so it is not caused by this change.
