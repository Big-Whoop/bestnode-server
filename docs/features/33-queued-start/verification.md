# F33: Verification

- **Pull requests:** server #126 (the client and the protocol do not change)
- **Built by:** Claude (project thread "Specify queued tournament start")
- **Reviewed by:** a second Claude agent, see the pull request

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Start still `409` for a non-admin owner who runs one; `POST …/queue`; the page shows Queue with the running one's name | `QueuedStartTests#aQueuedTournamentStartsByItselfWhenTheRunningOneFinishes`, `queue.test.ts` (`startAction`, `queueLine`); screenshot `queue-button-*.png` | pass |
| 2 | When the running one finishes, the first queued starts at once with entries drawn then; the next waits for it | `QueuedStartTests#aQueuedTournamentStartsByItselfWhenTheRunningOneFinishes` (finish asks for the first queued, `startQueued` starts it, the third then waits for the second) | pass |
| 3 | Cancelling starts the first queued one too | `QueuedStartTests#cancellingTheRunningOneStartsTheFirstQueued` | pass |
| 4 | Entries, settings changes while queued; `DELETE …/queue` and deletion take it out; positions move up | `QueuedStartTests#aQueuedTournamentStaysOpenAndLeavesTheQueueOnRequestOrDeletion` | pass |
| 5 | A refused queued start leaves the queue with the reason; the next one is tried | `QueuedStartTests#aRefusedStartFromTheQueueLeavesItWithTheReasonAndTheNextOneIsTried`; screenshot `refused-*.png` | pass |
| 6 | Admins run several; an admin starts another user's second tournament; yolo never queues | `QueuedStartTests#adminsRunSeveralTournamentsAndStartOthersTournamentsBesideTheirRunningOne`; yolo accounts are admins (`Account.YOLO`), and the rule is skipped for every admin start | pass |
| 7 | The queue outlasts a restart; an owner with queued ones and none running gets the first started | `TournamentRepositoryTests#theQueueAndARefusedStartFromItAreStored`, `QueuedStartTests#afterARestartAnOwnerWhoRunsNoneGetsTheirFirstQueuedOneStarted` | pass |
| 8 | A paused tournament keeps the queue waiting; a site pause or scheduled update does not stop a queued start | By construction: a paused tournament keeps status `running`, which `runningOf` counts; a queued start goes through the same start as a manual one, which F24 and F27 already let through while their games wait (`PauseTournamentsTests`, `ScheduledUpdateTournamentsTests`) | pass |
| 9 | Screenshots light and dark: Queue button, queued tournament in the list, refused start | `/mnt/project-files/bestnode/f33/` (project files): `queue-button-{light,dark}.png`, `queued-{light,dark}.png`, `list-{light,dark}.png`, `refused-{light,dark}.png`, rendered from the built web UI with the API answers mocked | pass |

`./gradlew build` passes (all server tests, ArchUnit rules, web UI tests including `palette.test.ts`).

## Deviations from the spec

- The view carries one object `queue: {since, position, running: {id, name}, refusal: {at, reason}}` instead of
  `queued: {since, position, after}`: the page needs the owner's running tournament also before queueing (to offer
  Queue) and the refusal after it, so one object holds all three. `running.name` is set only when that tournament is
  at least as open as the queued one (public, or signed-in users for a tournament that is not public), so that a
  private tournament's name does not reach spectators who may not see it. The list's summary has
  `queuePosition`.
- The open questions were open when Peter merged the spec; the build takes each proposed answer (leave the queue on
  a refused start, no reordering, settings stay editable, admins only Start, start at once, no e-mail).
- After a server restart the queued starts it finds wait one minute (`RESTART_GRACE`), so that the clients are back
  before auto-join and fillers are drawn; the spec said "does the same" without a wait.
- A queued start whose settings or entries changed while its book was read (a client came or went) is tried again
  instead of leaving the queue; only real refusals leave it.
- Deleting the due tournament or taking it out of the queue while it is being started asks for the next one at once.
  Within the minute after a restart, an owner's delete, unqueue or cancel also asks at once, without the wait.
- The running tournament's name goes by the queued tournament's visibility, not by the viewer: its owner looking at a
  public queued tournament reads "the owner's running tournament" when the running one is not public.
- The rule's exception is decided by who starts: an admin's start (also an admin owner's own) skips it. An admin can
  still queue another user's tournament for them.

## Notes for later features

- F34 (recurring tournaments) can queue a due occurrence with `Tournaments.queue` semantics: set `queuedAt` while the
  owner runs one; `TournamentStarts` starts queued tournaments from `TournamentDirector.queuedStarts()`.
- A queued start that is refused because the clients are still busy elsewhere (F22) leaves the queue; if that turns
  out to happen often, retrying at the next end of a tournament is the next step.
