# F34: Recurring tournaments

- **Status:** draft
- **Repositories:** server (the client and the protocol do not change)
- **Builds on:** F04 (tournaments, Start), F05 (owners, slots, invitations, admins, one running tournament per owner),
  F21 (auto-join at the start), F30 (fillers), the Clone button. Interacts with F24 (admin pause), F27 (scheduled
  update) and F33 (queued tournament start, [spec PR 123](https://github.com/Big-Whoop/bestnode-server/pull/123):
  per-owner start queue for users, admins run several at once).
- **Decision record:** [ADR 0052](../../decisions/0052-recurring-tournaments-as-series.md) (proposed): the server
  creates and starts tournaments by itself, from a series.

## Goal

BestNode is for fun: setups of engine and machine compete, and the fun grows when there are regular events to come
back to, "Daily Blitz at 20:00", "Sunday Rapid", "Chess960 every evening". Today every tournament is created by hand
and starts only when its owner presses Start; F21 left "a scheduled start" for its own feature. Afterwards an admin
makes a tournament **recurring**: from a tournament (like Clone) they create a **series** with days, times and a time
zone, and the server creates each **occurrence** as an ordinary tournament some time before, lets users enter and
fillers offer, and **starts it by itself at its time**, when auto-join (F21, F30) fills its free slots with the
engines that are online. Nobody has to be at the site, neither the owner nor the players.

A single tournament can get a start time too ("starts Friday 20:00"), which is the same mechanism with one occurrence.

## Scope

In:

- A **start time** for any tournament (`startsAt`): the server starts it at that time as if its owner pressed Start.
- **Series**: a template (the settings of a tournament) and a rule (weekdays, local times, time zone, how long before
  registration opens, first and last date). Creating, changing, pausing, skipping single occurrences, ending.
- The server creates occurrences ahead and starts them; what happens when a start fails (too few entries, the owner
  still runs one, a pause, an update, a server that was down).
- API, stream events and web UI: a series page, "Make recurring" beside Clone, start times on the tournament list and
  page. Not the tournament form or a series form: the form is redesigned as a whole once the option specs stand
  (Peter, 2026-12-14).

Not in:

- **Standings across a series** (who won most Daily Blitzes): F18's rankings already count every rated game; a series
  table is a later feature if wanted.
- **Monthly or "every 2nd week" rules**: weekdays and times cover daily, weekdays only, weekly and several times a
  day. Other rules can be added to the rule later without a migration (JSON).
- **Recurring maintenance** (F27 keeps one scheduled update at a time).
- **Notifications** by mail or in the client that an occurrence opens or starts. Invited users see it under
  "Invitations" (F05) as today.
- **Several tournaments of one owner running at once**: that is F33's business; this spec only says how an occurrence
  uses F33's queue.

## Behaviour

### Words

- **Series:** a template, a rule, an owner and a state (`active`, `paused`, `ended`).
- **Occurrence:** one tournament the series created, for one **due time** (a date and a local time of the rule).
  It is an ordinary tournament with a link to its series.
- **Opens:** when the server creates an occurrence, `opensBefore` before its due time. From then on it is
  `registering` and users can enter, ask and offer fillers as in F05 and F30.
- **Start time** (`startsAt`): the instant at which the server starts a tournament by itself. An occurrence's start
  time is its due time; any other tournament may have one set by its owner.

### Start time for any tournament

- Settings gain an optional `startsAt` (an ISO instant, at least 1 minute ahead, at most 90 days ahead, or missing).
  A clone does not copy it. Where the form shows it is left to the form's redesign (Peter, 2026-12-14: specs that
  touch tournament options do not design the tournament form).
- At `startsAt` the server starts the tournament **as the owner**: the same checks and the same start as
  `POST /api/tournaments/{id}/start` (auto-join, fillers, book openings, admission, at least 2 entries).
- The owner may still press Start before; then `startsAt` is cleared. Changing the settings may change or clear it.
- When the start fails, see "When a start cannot happen". The tournament stays `registering` while it retries.
- The tournament page shows "Starts automatically at 20:00 (in 1 h 12 min)" in the viewer's time zone; the list
  shows the start time in a column "Starts" for registering tournaments, sorted by it.

### Who may create series

- **Admins** create series (Peter decides, see the open questions). A site setting **Users may create series**
  (default off, on the site settings page of F05) lets every confirmed user create up to
  `bestnode.series.max-per-user` (default 1) active or paused series. Admins have no limit.
- The owner of a series is the user who created it. Its occurrences have the same owner: they appear as the owner's
  tournaments, and the owner (or an admin) may change, start, cancel or delete an occurrence like any tournament.
- Changing, pausing, skipping and ending a series: its owner or an admin.

### Creating a series

- On a tournament's page, **Make recurring** (beside Clone, shown to whoever may create series) starts a series with
  the tournament's settings as its template, as Clone does: the name without "(copy)", the slots of the owner's own
  engines, user slots (invitations), open slots, auto-join and all game settings. `startsAt` is not copied.
- A series has the template (tournament settings) and these **recurrence settings**. How the form shows them, and the
  template's settings, is left to the redesign of the tournament form (Peter, 2026-12-14):

  | Setting | Values | Default |
  |---|---|---|
  | Days | Mon to Sun, any non-empty set | all seven |
  | Times | 1 to 24 local times `HH:MM` per day | the next full hour |
  | Time zone | an IANA zone (`Europe/Zurich`) | the browser's zone |
  | Registration opens | 0 min to 7 days before each start, and less than the shortest gap between two starts | 60 min |
  | First start | a date | today (or tomorrow if today's times are past) |
  | Last start | a date, or none | none |
  | Name of each tournament | the series name with the local date, and the time when there is more than one per day | "Daily Blitz 2026-12-15", "Daily Blitz 2026-12-15 20:00" |
  | Late start allowed | 0 to 240 min | 30 min |
  | Wait for the previous one | on, off (matters only for admins, see below) | on |

- A **preview** (`POST /api/series/preview`) gives the next 5 start times with when each opens.
- Creating the series `active`. If the first occurrence would already be open, it is created at once.

### Time zones and daylight saving

- Due times are **local times in the series' zone**: "20:00 Europe/Zurich" stays 20:00 in Zurich in summer and winter,
  so the UTC instant moves by an hour twice a year. Everything else stores instants.
- A local time that does not exist on a day (spring forward, 02:30) is moved forward by the gap (03:30); a local time
  that exists twice (fall back) takes the earlier one. This is what `ZonedDateTime.of` does, and it is tested.
- The zone rules come from the JVM's time-zone data; a JVM update that changes a zone's rules applies to
  occurrences not yet opened.
- Pages show times in the viewer's browser zone, and on the series page also in the series' zone with its name.

### Occurrences

- The server opens each occurrence at `due − opensBefore`: a new tournament with the template's settings, the
  generated name, `startsAt` = due, and the link to the series and the due time. It sends the usual events; invited
  users see it under "Invitations".
- At most **one occurrence per series is open at a time**: the next one opens only when the one before has started
  (or is cancelled, or was skipped). With "opens 60 min before" and starts every hour, the next opens as the previous
  starts.
- An occurrence that opened is an ordinary tournament from then on: the owner may change its settings (that one only),
  users enter, fillers offer, auto-join candidates show (F21). At its start time the server starts it.
- The engine slots of the template name the owner's engines. If one of them is not connected when the occurrence
  starts, its entry is away as in F12 (its games start when the engine is back or when nothing else is left). The
  series page warns when an engine of the template no longer exists; such a slot is left out of the occurrence.
- Each occurrence is created and started **once**: the series stores, per due time, the occurrence it made, so a
  server restart never makes a second one.

### When a start cannot happen

A start at `startsAt` (of an occurrence or of a single tournament) can be refused for the reasons of
`POST .../start`. The server reacts per reason:

| Reason | What happens |
|---|---|
| Fewer than 2 entries (after auto-join and fillers) | It retries every minute until the late start allowance has passed (default 30 min: engines coming online count), then the tournament is **cancelled** with the note "not enough entries" |
| The owner already runs a tournament (F05), or the previous occurrence still runs | See "The previous occurrence still runs": wait or F33's start queue, within the late start allowance; then cancelled "the previous tournament was still running" |
| Book openings could not be read, the settings or entries changed while starting | Retried every minute within the allowance, then cancelled with the reason |
| Admission (F22 limits) | Not a refusal: admission only leaves engines out |

- A cancelled occurrence does not stop the series: the next one opens as planned.
- The late start allowance is a property of the series (`lateStartMinutes`, 0 to 240); a single tournament with
  `startsAt` uses 30 min.
- While a tournament waits to start, its page says why ("Waiting to start: 1 entry so far, cancelled at 20:30 if no
  second one comes"). The cancel note is shown on the tournament page and the series page.

### The previous occurrence still runs

Two rules meet here: F05's "an owner runs one tournament at a time", which F33 turns into a start queue for owners
who are not admins (admins are not bound by it), and the series' own setting **Wait for the previous one**
(`waitForPrevious`, default on).

| Owner | `waitForPrevious` | Previous occurrence (or another tournament of the owner) still runs |
|---|---|---|
| admin | on | The occurrence waits until the previous **occurrence of this series** has ended, within the late start allowance; then it starts, or it is cancelled "the previous tournament was still running". Other tournaments of the admin do not hold it (F33). |
| admin | off | It starts on time, next to the previous one (F33: admins run several at once). |
| user | either | It joins the owner's **start queue** (F33) at its start time, like a manual start, and starts when F33 starts it, within the late start allowance; when the allowance has passed it leaves the queue and is cancelled with the note. Before F33 is built: retried every minute within the allowance. |

- F33 starts a queued tournament once, when the owner's running one ends, and drops it from the queue when that
  start is refused. For an occurrence the series then goes on with its own retries (too few entries) until the
  allowance has passed.
- Because only one occurrence per series is open at a time, a series never has more than one waiting occurrence. A
  slow series loses occurrences (cancelled with the note), it never runs a day late.

### Pausing, skipping, ending

- **Pause** a series: no occurrence opens until it is resumed. An occurrence already open stays and starts as planned
  (its owner may cancel it). Resume opens the next due time that is still ahead; due times passed while paused are
  not made up.
- **Skip** a single due time: from the preview list on the series page ("Skip" beside each of the next 10). A skipped
  due time opens no occurrence; skipping can be undone until it would have opened. Skipping a due time whose
  occurrence is already open cancels that occurrence (with a confirmation).
- **End** a series: no more occurrences; an open one stays (its owner may cancel it). The series and its past
  tournaments stay visible. **Delete** is allowed only for a series without any occurrence.
- **Change** a series (template, rule): applies to occurrences that have not opened yet. The open one keeps its
  settings.
- A **last start** date ends the series by itself after its last occurrence opened.

### Admin pause (F24)

- F24 decided that tournaments still start and fill while the site or a tournament is paused; their games wait. Series
  follow that: occurrences open and start on time, and their games start when the pause ends.
- Because an owner runs one tournament at a time, a paused occurrence holds up the next one, which then waits within
  its late start allowance and is cancelled after it. A long pause therefore costs occurrences, not a pile of them.
- An admin who pauses the site for longer can pause series too; the site's pause dialog lists the series with an
  occurrence due during the next 24 h and offers "Also pause these series".

### Scheduled update (F27) and server restarts

- F27's cutoff applies to an occurrence's games like any tournament's: an occurrence may start before T; its games wait
  until after the update when the cutoff has passed. F27's preview on the update card also lists the occurrences that
  start between now and T + 30 min ("Daily Blitz 2026-12-15 starts 20:00; games after the update").
- While the server is down nothing opens or starts. At start-up the server catches up: occurrences whose opening time
  passed open at once if their start time is still ahead or within its late start allowance; start times that passed
  within the allowance start at once (with the retries above); older ones are cancelled with the note "the server was
  down at the start time", or, for due times that never opened, recorded as **missed** on the series page.
- Timers are `Mono.delay` to the next event (open or start), re-planned whenever a series or a start time changes, and
  never more than 1 minute apart while a start is retried (ADR 0052, working rules).

### Auto-join and fillers (F21, F30)

- Occurrences are filled like any tournament at its start: invited users' slots, then fillers, then auto-join, shared
  evenly among users (ADR 0048). The template's `autoJoin` defaults to on. Creating or changing a series
  whose template has neither open slots nor auto-join answers with a warning ("Nobody can join this series by
  themselves").
- An engine's `maxTournaments` (F21) counts occurrences like any auto-joined tournament, so an engine in yesterday's
  Daily Blitz that still runs does not join today's if its limit is 1.
- The F21 candidates preview works on an open occurrence: "4 engines would join now".

### HTTP API

| Request | Who | Answer |
|---|---|---|
| `GET /api/series` | everyone who may see them (a series is visible like its template's `visibility`) | the series with state, rule, next start |
| `POST /api/series` `{name, settings, rule, opensBeforeMinutes, lateStartMinutes, waitForPrevious}` | admins, or users when allowed | 201 with the series |
| `GET /api/series/{id}` | as the list | the series, its next 10 due times with skip marks, its occurrences (newest first, paged) with status and note |
| `PUT /api/series/{id}` | owner or admin | the changed series |
| `DELETE /api/series/{id}` | owner or admin, only without occurrences | 204, else 409 |
| `PUT /api/series/{id}/pause`, `DELETE .../pause` | owner or admin | the series |
| `POST /api/series/{id}/end` | owner or admin | the series |
| `PUT /api/series/{id}/skips/{dueTime}`, `DELETE ...` | owner or admin | the series |
| `POST /api/series/preview` `{rule, opensBeforeMinutes}` | signed-in | the next 5 due times as instants, with their opening times |

- `rule`: `{days: ["mon", …], times: ["20:00"], zone: "Europe/Zurich", first: "2026-12-15", last: null}`. Problems are a
  400 naming the field (`rule.zone`: unknown zone; `opensBeforeMinutes`: not less than the shortest gap; …).
- Tournament views gain `startsAt`, `series: {id, name}` when it is an occurrence, `waitingToStart: {reason, until}`
  while a start is retried, and `note` for the cancel reason.
- The tournaments stream (F04) sends the existing `status` events; a series event `series` carries a changed series on
  `GET /api/series/{id}/stream` for its page.

### Storage

- A table `series` (id, owner, name, settings JSON as the template, rule JSON, opens_before, late_start, wait_for_previous, state,
  created, changed) and `series_due` (series, due instant, local due time, state `skipped` | `opened` | `missed`,
  tournament id). The `series_due` row is written in the same transaction as the occurrence, which keeps an occurrence
  from being made twice.
- The tournament table gains `starts_at`, `series_id`, `note`. The next free migration number (V23 unless F31 or F33
  take it first).

### Web UI (server)

- **Navigation:** "Series" in the main menu beside Tournaments, listing active series with their next start; "New
  series" for whoever may create them.
- **Series page** `/series/{id}`: name, rule in words ("Every day at 20:00, Europe/Zurich; opens 1 h before"), state
  badge, the next 10 starts with Skip/Unskip, the occurrences as a table (date, status, entries, winner, note) linking
  to their tournaments, buttons Change, Pause/Resume, End, Delete (owner and admins).
- **Tournament page:** a line "Part of the series Daily Blitz" linking to it; the start time with a countdown; while
  waiting to start, the reason.
- **Tournament list:** registering tournaments sorted by start time with the column "Starts"; occurrences show a small
  "series" badge.
- **Colours:** only existing named tokens: `active` badge `--color-info` (running is blue), `paused` `--color-warning`,
  `ended` `--color-muted-foreground`, a cancel note `--color-danger`, skipped rows `--color-muted-foreground`. No new
  token.

### Client

No change. Occurrences reach the client's engines through auto-join and assignments as every tournament does.

## Acceptance criteria

1. A tournament with `startsAt` starts at that time without anyone pressing Start, with auto-join and fillers, and its
   `startsAt` is cleared when its owner starts it earlier.
2. An admin creates a series from a tournament with "Make recurring"; its template has the tournament's settings and
   the preview gives the next 5 start times.
3. A user cannot create a series (403) while "Users may create series" is off; with it on, a user can create at most
   `max-per-user` active or paused series.
4. An occurrence opens `opensBefore` before its due time with the generated name, is `registering`, and invited users
   see it under Invitations.
5. At most one occurrence per series is open at a time; the next opens only after the previous started, was cancelled
   or skipped.
6. "Every day at 20:00 Europe/Zurich" starts at 19:00 UTC in winter and at 18:00 UTC in summer; a 02:30 due time on the
   spring-forward day starts at 03:30 local; on the fall-back day it starts once, at the earlier 02:30 (unit tests with
   a fixed clock).
7. An occurrence with fewer than 2 entries at its start retries every minute and starts when a second engine joins
   within the late start allowance; after it, it is cancelled with "not enough entries", and the next occurrence
   still opens.
8. With the previous occurrence still running: an admin's series with "Wait for the previous one" waits and starts when
   it ends within the allowance, otherwise it is cancelled with the note; with the setting off it starts next to it; a
   user's occurrence goes through F33's queue within the allowance. A series never has two waiting occurrences.
9. Pause: no occurrence opens while paused; resume opens the next due time ahead, none of the passed ones.
10. Skip: a skipped due time opens no occurrence; unskip before its opening time restores it; skipping an open
    occurrence cancels it after a confirmation.
11. Changing a series changes occurrences not yet opened and leaves the open one as it is.
12. End: no further occurrence; past tournaments stay. Delete answers 409 for a series with occurrences.
13. A server restart never creates an occurrence twice; after a downtime the server catches up as described (opens,
    starts within the allowance, cancels or records "missed" otherwise).
14. While the site is paused (F24), an occurrence starts on time and its games wait; the pause dialog offers to pause
    series with an occurrence in the next 24 h.
15. With an update scheduled (F27), the update card lists occurrences starting before T + 30 min, and an occurrence's
    games respect the cutoff.
16. The series page and tournament pages use only existing named colour tokens (`palette.test.ts` unchanged).
17. All timers are `Mono.delay`/`Flux.interval`; the ArchUnit rules pass without a change.

## Decisions

- **A series makes ordinary tournaments.** Everything a tournament has (entries, pages, PGN, rankings, auto-join,
  pause, update) works on an occurrence without a second implementation. The series only adds a template, a rule and
  the start time. ADR 0052.
- **The server starts tournaments by itself.** Until now only a person pressed Start; now `startsAt` does it as the
  owner, with the same checks. A single tournament can use it too, which is the "scheduled start" F21 left out.
- **Local times in a named zone**, not UTC: an event at 20:00 should stay at 20:00 for its players.
- **One open occurrence per series**, and a late start allowance instead of a backlog: a busy or paused site loses
  occurrences rather than running a queue of yesterday's events.
- **Admins create series, users only when an admin allows it**: a series runs forever without anyone looking, and on
  a public site a forgotten series of a user who left keeps creating tournaments. The site setting makes it a choice
  of the operator.
- **No client or protocol change.**

## Open questions

1. **Who may create series?** Recommendation: admins, and users only when the site setting "Users may create series"
   is on (default off), at most 1 series per user. Alternative: every confirmed user from the start, or admins only
   without a setting.
2. **Too few entries at the start time:** retry within the late start allowance (default 30 min), then cancel.
   Alternative: cancel at once, or start anyway as soon as 2 engines are there without a time limit.
3. **Previous occurrence still running:** wait within the late start allowance, then cancel (recommended; users' series
   through F33's queue, admins' with the setting "Wait for the previous one", default on). Alternative: always skip at
   once, or wait without a limit (risks a series running hours late).
4. **When does registration open?** Default 60 min before each start, at most one open occurrence. Alternative: open
   right after the previous occurrence started (as long as possible), or 24 h before.
5. **Names:** "Daily Blitz 2026-12-15" (with the time when several per day). Alternative: a running number
   "Daily Blitz #12".
6. **Site pause (F24):** occurrences start on time and their games wait, as F24 decided for every tournament
   (recommended). Alternative: occurrences due while the site is paused are skipped.
7. **Cancelled occurrences in the list:** occurrences cancelled for too few entries stay as cancelled tournaments
   (visible on the series page, hidden from the tournament list's default filter). Alternative: delete them.
8. **Engine slots of the template:** an owner's engine that is offline at the start is entered and away (F12).
   Alternative: leave offline engines of the template out at the start.
