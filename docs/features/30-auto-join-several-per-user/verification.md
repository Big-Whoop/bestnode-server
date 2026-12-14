# F30: Verification

- **Pull requests:** server only (the client and the protocol do not change), from branch
  `claude/project-thread-08h97d`; the link is in the PR description.
- **Built by:** Claude (the F30 spec thread). Migration `V20__fillers.sql` (F27 took V19).
- **Reviewed by:** a second Claude agent: no blockers. Fixed after the review: a start with an openings book draws
  with the seed of its book plan, since how many engines join can now depend on the draw (several engines of one
  client sharing its limits); the start's log line groups the engines taken by user; an engine that enters by
  another way is no longer listed as filler, and fillers go when the owner sets the open slots to 0; the candidates
  line counts an engine that is both filler and candidate once; in yolo mode Join as filler shows once every open
  slot is taken.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | 10 free open slots, 3 users with enough engines: 4/3/3, who gets 4 follows the seed | `AutoJoinsTests#tenOpenSlotsAreSharedFourThreeThreeAmongThreeUsers` (60 seeds: always 4/3/3, nobody gets a second before everyone has one, the same seed shares the same way, each user gets the 4 for some seed); `AutoJoinTournamentsTests#tenOpenSlotsGoFourThreeThreeToThreeUsers` on the state machine | pass |
| 2 | A user with 1 engine gets 1, the rest shared (1/5/4) | `AutoJoinsTests#aUserWithFewerEnginesLeavesTheRestToTheOthers` | pass |
| 3 | Entries made by hand count | `AutoJoinsTests#entriesMadeByHandCountWhenSharing` (A with 2 entries: 4 slots go 2/2 to B and C, 7 slots give 1/3/3) | pass |
| 4 | Join as filler with an entry and open slots, Ask without open slots, Enter without an entry | `FillersTests#onlyAUserWithAnEntryJoinsAsFillerAndOnlyWhereThereAreOpenSlots` (server refuses a filler without entry, in a tournament without open slots, twice, for an entered engine, for another user's client); UI `tournamentState.test.ts` "finds the way in for a user" (`wayIn`: `filler` with an entry and open slots, `ask` without open slots) | pass, see deviations |
| 5 | A filler takes no open slot before the start | `FillersTests#aFillerTakesNoSlotBeforeTheStart` (carol enters the last open slot after bob's filler; the filler is dropped at the start) | pass |
| 6 | Fillers before auto-join | `AutoJoinsTests#fillersTakeTheOpenSlotsBeforeEnginesThatJoinByThemselves`; `FillersTests#atTheStartFillersComeBeforeEnginesThatJoinByThemselves` (entry order: by hand, fillers in the order offered, then auto) | pass |
| 7 | Fillers left over, away or no longer fitting are dropped and logged; rows gone | `FillersTests#aFillerTakesNoSlotBeforeTheStart`, `#aFillerWhoseClientIsAwayOrNoLongerFitsIsLeftOut`, `#aFillerGoesWhenItsEngineEntersOrTheOpenSlotsGo`, `#atTheStartFillersComeBeforeEnginesThatJoinByThemselves` (`DeleteFiller` writes for every filler at the start); `AutoJoinsTests#fillersAreSharedEvenlyAndThoseLeftOverAreNotTaken`; the start's INFO line names the fillers and candidates left out | pass |
| 8 | Hard limits, share and reservations across all engines of one start | `AutoJoinsTests#aClientGetsOnlyAsManyEnginesAsItCanCarry`; `AutoJoinTournamentsTests#freeOpenSlotsAreSharedAmongTheUsersAtTheStart` (bob's client carries two auto-joined games and gets two, carol's one); `Tournaments.fitsNext` counts the seats drawn before, auto-joined ones against the share, fillers only against the limits; `startAdmission` checks the same | pass |
| 9 | No engine twice; pick mode as in F22 | `AutoJoinsTests` (no duplicates in every draw, an engine taken as filler is not taken again by auto-join; the F22 pick tests unchanged), `AutoJoinTournamentsTests#thePickOfAClientDecidesWhichOfItsMatchingEnginesJoins` | pass |
| 10 | Reproducible from the seed | `AutoJoinsTests#tenOpenSlotsAreSharedFourThreeThreeAmongThreeUsers`, `#theDrawGivesTheOpenSlotsToUsersWithoutEntriesFirstAndIsReproducibleFromItsSeed` | pass |
| 11 | F05, F21, F22 tests still pass, changed where they assumed one open slot per user | `./gradlew build`; changed: `AutoJoinTournamentsTests#freeOpenSlotsAreSharedAmongTheUsersAtTheStart` (was "one engine each by distinct users"), `OwnersAndSlotsTests#openSlotsTakeOneEngineOfEachUserFirstComeFirstServed` (the refusal now points to Join as filler), `autoJoin.test.ts` (the preview counts every engine for the open slots) | pass |
| 12 | Screenshots | below | pass |

### Screenshots

Taken with Playwright against the built web UI, the API mocked (registering and running views as the server sends
them).

- Join as filler and the fillers list, light: [`01-join-as-filler-light.png`](screenshots/01-join-as-filler-light.png)
- The same, dark: [`02-join-as-filler-dark.png`](screenshots/02-join-as-filler-dark.png)
- A started tournament with several entries per user (two fillers, three auto-joined engines of one user):
  [`03-started-several-per-user-light.png`](screenshots/03-started-several-per-user-light.png)

The fillers list and the button use only existing palette names (`muted-foreground`, `border`, the outline and ghost
buttons); no colour was added.

## Deviations from the spec

- **Taking back a filler** is `DELETE /api/tournaments/{id}/fillers/{fillerId}` with the filler's id, like taking back
  a request (F05), instead of `{entrant}`: an entrant has slashes in it, and the id is what the list carries.
- **Enter for a free open slot** stays as in F05 for a user whose only entries are in invited user slots: they have
  not taken an open slot yet, so they get Enter, not Join as filler. Join as filler shows once they have an open slot
  (or when none is free) and the tournament has open slots.
- **The candidates line** counts approximately, as before: the free open slots after the fillers, filled from every
  matching engine; the limits of each client are only checked at the start.

## Notes for later features

- Fillers have no unique constraint in the database, like requests: the state machine refuses a second filler for
  the same engine.
- A filler stays when its user withdraws their entry before the start; it still needs its client connected and
  within its limits at the start. A rule "fillers go with the last entry" can follow if wanted.
- Fillers are kept in their own table `tournament_filler` and deleted at the start, like requests.
