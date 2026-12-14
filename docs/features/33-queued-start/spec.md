# F33: Queued start

- **Status:** built
- **Repositories:** server (the client and the protocol do not change)
- **Builds on:** F05 (owners, admins, "one running at a time"), F13 (admin flag), F21/F30 (auto-join and fillers at
  the start), F22 (start admission), F24 (admin pause), F27 (scheduled update).
- **Decision record:** [ADR 0051](../../decisions/0051-queued-start-and-admins-run-several.md), which changes F05's
  "one running at a time".

## Goal

Today an owner who already runs a tournament gets `409` "… already runs …; an owner runs one tournament at a time"
when they start another (`Tournaments.start`). Afterwards they can **queue** it instead: it starts by itself as soon
as their running tournament ends. **Admins** may run several tournaments at once (Peter, 2026-12-14).

## Scope

In:

- **Queue** instead of Start for an owner who already runs a tournament; leaving the queue; the automatic start when
  the running tournament ends; the queue outlasts a server restart.
- **Admins** are no longer bound by "one running at a time".

Not in:

- Starting at a set time (a scheduled start) and recurring tournaments: F34 (recurring), which puts a due
  occurrence into this queue when its owner already runs one.
- Changing the order of a queue other than by leaving and queueing again (open question 2).
- A limit on how many tournaments a user may run at once other than one or, for admins, unlimited.

## Behaviour

### Who runs how many

- A tournament's owner who is **not an admin** runs one tournament at a time, as before. Running means status
  `running`, also while paused (F24).
- When the **owner is an admin** or an **admin starts** the tournament (F05: admins may manage every tournament),
  the rule does not apply: the start goes ahead next to any number of running tournaments. In yolo mode everyone is
  the admin, so nothing is ever queued there.
- Every other start check stays as it is: at least 2 entries, gauntlet and game count (F17), the book (F19), the
  clients' limits and reservations (F22).

### Queueing

- On the tournament page of a registering tournament whose owner already runs one, the owner sees **Queue** instead
  of Start, with the line "Starts by itself when *Name of the running one* ends." An admin sees Start (open
  question 4).
- `POST /api/tournaments/{id}/queue` (owner or admin) marks the tournament as queued; `409` if it is not
  registering, already queued, or its owner runs nothing (then it is started instead; the page shows Start).
  `DELETE /api/tournaments/{id}/queue` takes it out of the queue.
- A queued tournament **stays registering**: entries, invitations, requests, fillers and auto-join candidates work
  as before, because entries close only at the real start. Its settings can still be changed (open question 3).
  Deleting it takes it out of the queue.
- Each owner has **one queue**, in the order of queueing: first queued, first started.
- The view (`GET /api/tournaments/{id}` and the list) carries `queued: {since, position, after}`, `after` being the
  name and id of the running tournament it waits for; the tournament stream sends it with `status`. The lists show
  the tournament as "Queued (2nd)" with the colour of registering tournaments: no new palette token.
- Stored: `queued_at` on the tournament (a migration that only adds a column), so the queue outlasts a restart.

### The automatic start

- When an owner's running tournament **ends** (finished or cancelled), the server starts the first tournament of
  that owner's queue at once, as if the owner had pressed Start at that moment: the book is read, auto-join and
  fillers are drawn then (F21, F30), with the candidates connected at that moment.
- If that start is **refused** (too few entries, a deleted book, the clients' limits of F22, …), the tournament leaves
  the queue, stays registering, and its page shows "Could not start by itself at 14:32: *reason*. Start it or queue
  it again." The server then tries the next one of the queue, so a queue never stalls on one tournament (open
  question 1).
- After a **server restart**, the server does the same for every owner who has queued tournaments and none running.
- The start is logged at INFO with "queued" and the tournament it waited for.

### With a pause or a scheduled update

- **Pause (F24):** a paused tournament is still running, so the queue waits for it to end. A site pause does not stop
  a queued start, exactly as it does not stop a manual one: the tournament starts and its games wait.
- **Scheduled update (F27):** a queued start in the update window starts the tournament; its games wait for the
  cutoff rules of F27 and are played after the update.

## Acceptance criteria

1. A non-admin owner with a running tournament gets `409` on Start as before, and can `POST …/queue` the other one;
   the page shows Queue with the name of the running one.
2. When the running tournament finishes, the first queued one of that owner starts at once, with its entries,
   fillers and auto-join engines drawn at that moment; then the next one waits for it.
3. Cancelling the running tournament starts the first queued one too.
4. A queued tournament accepts entries, requests and fillers; `DELETE …/queue` and deleting it take it out of the
   queue; positions of the others move up.
5. A queued start that is refused takes the tournament out of the queue with the reason shown on its page, and the
   next queued one is tried.
6. An admin owner starts a second and third tournament while one runs; an admin starts another user's tournament
   while that user runs one. Yolo mode never queues.
7. The queue outlasts a server restart; after the restart an owner with queued tournaments and none running gets the
   first one started.
8. While a tournament is paused (F24) its owner's queue waits; with a site pause or a scheduled update (F27) a queued
   start still starts the tournament and its games wait.
9. `verification.md` has screenshots, light and dark: the Queue button with its line, a queued tournament in the
   list, and the message of a refused queued start.

## Decisions

- Queued is a mark on a registering tournament, not a new status, so that everything a registering tournament allows
  (entries, auto-join candidates, edits) keeps working without new cases.
- The queue is per owner and strictly in order; a refused start leaves the queue instead of blocking it.
- The rule's exception is by role (admin), as Peter asked; ADR 0051 records the change to F05.

## Open questions

Peter merged the spec with these open on 2026-12-14; the build takes each proposed answer.

1. A refused queued start: leave the queue (proposed), or stay first and try again at the next end of a tournament
   or every few minutes? The likeliest refusal is F22's limits, when the clients are still busy elsewhere.
2. Should the owner be able to reorder their queue (drag or up/down), or is leaving and queueing again enough
   (proposed)?
3. May a queued tournament's settings still be changed (proposed yes, as for any registering tournament), or only
   after leaving the queue?
4. Should an admin also be able to queue (to run their tournaments one after another), next to Start? Proposed: no,
   admins only start.
5. Start immediately when the other ends (proposed), or after a short pause, for example 1 minute, so that spectators
   see the final standings and clients free their engines first?
6. Should the owner be told by e-mail when a queued tournament starts or could not start? Proposed: no, only on the
   page.
