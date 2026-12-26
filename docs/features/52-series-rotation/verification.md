# F52: Verification

- **Pull requests:** server (this one; the client and the protocol do not change)
- **Built by:** Claude (project thread "Rotate several series back to back")
- **Reviewed by:** a second Claude agent, see the pull request

## Acceptance criteria

`RotationTests` drives the scheduler with a fixed clock, one tick every 5 s.

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Members play in the given order and start again, each with its own name and numbers | `RotationTests#theMembersTakeTurnsWithTheirOwnNamesAndNumbers`; local run with two clients and Stockfish: 960 #1, Unbalanced #1, Swiss #1, Book 8 Moves #1, 960 #2, ... | pass |
| 2 | The next opens when one starts; it starts at the first tick after the end, cancel or delete, and after the break | `#theNextOpensWhenOneStartsAndStartsAfterItsEndAndTheBreak`, `#aDeletedRunningTournamentLetsTheNextStart` | pass |
| 3 | Never two at once | every test asserts at most one start per tick; `#anActiveSeriesWithARunningAndAnOpenTournamentJoins` | pass |
| 4 | Without the tick a member is left out and comes back at its place | `#aMemberWithoutTheTickIsLeftOutAndComesBackAtItsPlace` | pass |
| 5 | A change or "Play next" replaces an open one without entries; one with entries is played first; a running one is not touched | `#aChangeReplacesAnOpenOneWithoutEntriesButPlaysOneWithEntriesFirst`, `#playNextPutsAMemberForwardAndTheOrderGoesOnFromThere`, `#aChangeOfOtherSettingsKeepsTheOpenOne`; local run in the web UI | pass |
| 6 | One that cannot start is passed over, stays open and is tried first afterwards; no member has two open, none is cancelled | `#oneThatCannotStartIsPassedOverAndTriedFirstAfterwards`, `#withoutEnginesEachMemberWaitsWithOneOpenTournamentAndNoneIsCancelled`, `#withoutALimitOneThatCannotStartHoldsUpTheOthers`, `#waitingForARunningOneDoesNotCountTowardsPassingOver` | pass |
| 7 | Created from an active series with a running and an open tournament, as in the example | `#anActiveSeriesWithARunningAndAnOpenTournamentJoins`, `#theFirstCanFollowARunningTournament`, `#aFirstStartHoldsTheFirstOneAlsoWhileAMemberRuns` | pass |
| 8 | A leaving series, and all after End, are paused; a member cannot be resumed by itself | `#aSeriesInARotationKeepsItsScheduleAndLeavesPaused`, `#endFreesTheSeriesAndTheOpenOneStillStarts`, `#anEndedOrDeletedMemberLeavesTheRotation`; `RotationApiTests` | pass |
| 9 | Pause, resume and a restart keep the turn and open nothing twice | `#pauseKeepsTheTurn`, `#aRestartKeepsTheTurnAndOpensNothingTwice`; `TournamentRepositoryTests#aRotationKeepsItsMembersAndTurn` (migration V34); a restart in the local run | pass |
| 10 | An admin pause or the update cutoff holds up the next one | `#aPausedRunningTournamentHoldsUpTheNext`; for the cutoff by construction, since a cut-off tournament stays `running` (`ScheduledUpdateTournamentsTests`) | pass |
| 11 | Series outside a rotation behave as before | `SeriesTests`, `SeriesRuleTests`, `BackToBackSeriesTests` unchanged and green | pass |
| 12 | All texts in every language; palette and ArchUnit unchanged | `i18n.test.ts`, `palette.test.ts` and the ArchUnit rules, all unchanged | pass |

Also: `#aRequestIsChecked`, `#aUsersRotationGoesOnToo`, `#aBlockedOwnersRotationIsPausedAndAClosedOnesEnds`,
`#whoMayNotSeeASeriesDoesNotLearnItsName`, `RotationApiTests` (who may do what), `rotation.test.ts` (the web UI's logic).

The review found that an open tournament kept its own start time when it was taken in or the first start moved, that a
series put forward was forgotten by a later change, and that the owner's queue could cut a break short. All fixed, with
a test each: `#aMovedFirstStartMovesTheOpenOne`, `#anOpenTournamentTakenInStartsWhenTheRotationSays`,
`#aTournamentTakenInWithAFarStartDoesNotHoldUpTheRotation`, `#aSeriesPutForwardStaysNextAfterAnotherChange`,
`#theOrderGoesOnAfterASeriesThatStopsTakingPartNotBackToOnePassedOver`,
`#anotherTournamentOfTheOwnerDoesNotPassMembersOver`, `#theQueueOfItsOwnerDoesNotCutTheBreakShort`.

Screenshots from the local run, dark theme: `/mnt/project-files/bestnode/f52/` (project files).

## Deviations from the spec

- **The first start's default is "As soon as possible"**, also when a member has a tournament running: that one becomes
  the rotation's, so the first turn waits for its end by itself. "When a running one ends" is offered for the viewer's
  other running tournaments.
- **Members without a "last tournament" in the API**: they carry `lastWinner` and `problem`; the rotation's
  `occurrences` hold its last 100 tournaments.
- **The turn's next tournament opens at the scheduler's next tick** after a start, up to 5 s later, as in F45.
- **A closed account's rotation ends, a blocked owner's is paused**, as F42 does with series.
- **The note of a replaced tournament** is stored in English like the other notes; the web UI translates it.
- **Waiting for another tournament of the same owner** (F33's queue) does not count towards "pass over": no other member
  could start either.
- **Open tournaments get the rotation's start time** when they are taken in or the first start moves; an earlier one of
  their own is kept unless a first start is set.
- **A rotation that has shrunk to one member**, because the series of the others ended, can still be changed.

## Notes for later features

- Several tournaments per turn (open question 2) would be a number per member; `rotation_member` can take the column.
- The other notes on cancelled tournaments ("not enough entries") are still shown in English in every language.
- A series with slots for its owner's engines has entries as soon as its tournament opens, so a change or "Play next"
  never replaces that one; it is played first.
