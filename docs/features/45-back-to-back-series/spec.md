# F45: Back-to-back series

- **Status:** draft (questions answered, waiting for the merge)
- **Repositories:** server (the client and the protocol do not change)
- **Builds on:** F34 (series, occurrences, `startsAt`, the scheduler, the series page; cron in PR 150), F33 (queued
  start for owners who are not admins), F05 (one running tournament per owner), F21 and F30 (auto-join and fillers
  at the start). Interacts with F24 (admin pause), F27 (scheduled update) and F06 (games resumed after a restart).
- **Decision record:** [ADR 0061](../../decisions/0061-back-to-back-series.md) (proposed), which amends
  [ADR 0052](../../decisions/0052-recurring-tournaments-as-series.md): an occurrence may start when the previous one
  ends instead of at a due time.

## Goal

F34's series start at set times ("every day at 20:00", or a cron expression). Afterwards a series can also run
**back to back** (Peter, 2026-12-16): its owner sets only the **first start** by hand; from then on the next
tournament of the series **takes entries while the previous one runs** and **starts as soon as the previous one
ends**. A site can thus run "Nonstop Blitz" around the clock: there is always one tournament running and one open to
enter, and auto-join (F21, F30) fills each one with the engines that are online at its start.

## Scope

In:

- A second kind of series rule, **back to back**: a first start (an instant), the series' time zone (for names and
  the last date) and an optional last date, instead of days and times or a cron expression.
- When a back-to-back occurrence opens, when it starts, and what happens when it cannot start, is cancelled or the
  series is paused, changed or ended.
- Making a running tournament recurring back to back, so that the first occurrence follows it.
- API, tournament and series views, and the series and tournament pages, as far as they show the new kind. Not the
  tournament form or a series form: the form is redesigned as a whole (Peter, 2026-12-14); this spec names settings
  and behaviour only.

Not in:

- **Several running at once** in one series: back to back means one after the other. Two parallel streams are two
  series.
- **Mixing** times and back to back in one rule ("back to back, but not before 18:00"): a later extension of the
  rule's JSON, without a migration.
- Standings across a series, notifications: as in F34, not here.

## Behaviour

### Words

- **Back-to-back series:** a series (F34) whose rule is `backToBack` instead of days and times or cron.
- **Previous occurrence:** the occurrence of the same series that runs now, if any.
- **Open occurrence:** the occurrence of the series that is `registering`. As in F34 there is at most one.

### The rule

- A rule is one of three kinds: days and times, cron (F34), or **back to back**:
  `{backToBack: true, firstStart: "2026-12-16T19:00:00Z", breakMinutes: 0, zone: "Europe/Zurich", last: null}`.
  `days`, `times` and `cron` are then empty.
- `firstStart` is an instant at least 1 minute and at most 90 days ahead when the series is created (as `startsAt`).
  Pages show it in the viewer's zone and in the series' zone. When the series is created from a running tournament
  it may instead be `firstAfter: "<tournament id>"` (see "From a running tournament").
- `zone` names the zone in which the last date is read and an occurrence's date is shown.
- `breakMinutes` is the **break between tournaments**, 0 to 30 minutes, default 0 (Peter, 2026-12-16): how long
  after the previous occurrence ended the next one starts, for example so that spectators see the final standings
  first. With 0 it starts at once.
- `last` is an optional date: no occurrence **opens** after the end of that day in the zone. The one open then still
  starts.
- Of the recurrence settings of F34, these apply: **Registration opens** (`opensBeforeMinutes`, 0 min to 7 days,
  default 60 min), but only for an occurrence that opens while no occurrence of the series runs (the first one, and
  after a pause or a cancel, below); **Name of each tournament** (below). **Late start allowed** and **Wait for the
  previous one** do not apply: an occurrence always waits for the previous one, and it is not cancelled for being
  late (see "When it cannot start"). The API takes and returns them unchanged but ignores them for this kind.
- The preview (`POST /api/series/preview`) answers for this kind with the first start and its opening time only; the
  starts after it depend on how long each tournament runs.

### When an occurrence opens

Each tick of F34's scheduler, for each `active` back-to-back series without an open occurrence:

| Situation | The next occurrence |
|---|---|
| Before the first start | opens `opensBefore` before `firstStart`, with `startsAt = firstStart` |
| The previous occurrence runs | opens **at once**, without `startsAt`; it starts when the previous one ends |
| Nothing of the series runs (after the first start: after a pause, a cancel of the open one, a previous one deleted) | opens at once with `startsAt = now + opensBefore` |
| `last` has passed | none; the series ends by itself, as in F34 |

So the next tournament takes entries for as long as the previous one runs: users enter, fillers offer (F30), the
auto-join candidates preview (F21) shows who would join. "The previous occurrence runs" is checked as F34's
`previousRunning` does, by the series, not by the owner.

### When an occurrence starts

An open back-to-back occurrence is started by the scheduler, as its owner (the same start as the Start button, F34),
at the first tick at which:

- its `startsAt`, if it has one, has come, and
- **no occurrence of its series runs**, and
- the last occurrence that ran ended at least `breakMinutes` ago.

So it starts at most one tick (5 s, `bestnode.series.tick`) after the previous one **ends**, or after the break: finished, cancelled or
deleted (F04, ADR 0056). A previous occurrence that is held by an admin pause (F24) or whose games wait for a scheduled
update (F27) has not ended, so the next one waits too. Games stopped by a server restart are resumed as replacement
games (F06); the tournament still runs, and the next one still waits.

When it starts, the auto-join and filler fill of F21/F30 runs as at every start, so engines that played the previous
tournament are free again and may join (F21's `maxTournaments` counts only tournaments that still run).

The owner may press Start earlier, as on every tournament: an admin's occurrence then runs next to the previous one
(F33), a user's joins F33's queue behind it, which starts it when the previous one ends. The next occurrence opens
once this one runs.

During a break the tournament page shows "Starts at 20:45, after a break of 5 min" with a countdown, and the
tournament list shows that time in the column "Starts". A break is counted from the end the server recorded, so a
server restart during a break does not prolong it.

### When it cannot start

| Reason | What happens |
|---|---|
| Fewer than 2 entries (after auto-join and fillers) | Retried every minute, **without a time limit**; the page says "Waiting for a second entry"; it starts as soon as auto-join or a user brings the second one. Not cancelled (see the open questions). |
| The owner, a user, runs another tournament (F05) | It joins the owner's start queue (F33) as in F34, and stays there until F33 starts it; a refused start leaves the queue and goes back to the retries. |
| The owner is blocked or closed (F42) | Retried every minute as in F34; the series page warns. |
| Book openings could not be read, the settings changed while starting | Retried every minute. |

There is no late start allowance: since only one occurrence is open, waiting does not pile up, and a series that
waits for engines starts again as soon as they are online. The owner (or an admin) may cancel the waiting one, after
which the next one opens with `startsAt = now + opensBefore`.

### From a running tournament

**Make recurring** (F34) on a tournament that runs offers, besides a first start time, **"first start when this
tournament ends"** (`firstAfter`): the first occurrence opens at once and starts when that tournament ends, as if it
were its previous occurrence. The running tournament itself does not become part of the series.

### Names

- An occurrence of a back-to-back series is named with the series name and its **number** in the series, counted
  from 1: "Nonstop Blitz #1", "Nonstop Blitz #2". Cancelled occurrences keep their number; the next number is one
  more than the highest so far. A name that is taken gets " (2)" as in F34.

### Pausing, skipping, changing, ending

- **Pause:** no occurrence opens. An open one stays and starts when the previous one ends (its owner may cancel it).
  **Resume:** the next one opens at the next tick, as the table above says (at once with `startsAt = now +
  opensBefore` when nothing runs).
- **Skip** does not exist for this kind (there are no due times to skip); cancelling the open occurrence has the same
  effect. The "Coming up" list of the series page shows the open occurrence with "starts when #17 ends" and the line
  "then one after the other".
- **Change:** as in F34, a change applies to occurrences not yet opened. The kind of rule may change in both
  directions: from back to back to times, the next occurrence opens by the new rule once the open one has started;
  from times to back to back, the next opens by the table above.
- **End** and the **last** date: as in F34.

### Admin pause (F24), scheduled update (F27), restarts

- F24: occurrences open and start as every tournament; a paused previous one simply does not end, so the series
  waits. The site's pause dialog lists back-to-back series (they always have an occurrence "within 24 h") with "Also
  pause these series".
- F27: an occurrence may start before T; its games wait as every tournament's after the cutoff. The update card lists
  back-to-back series with an open occurrence ("Nonstop Blitz #18 may start before the update").
- A server restart opens nothing twice: the open occurrence is in the database, and the next number comes from the
  stored occurrences. While the server is down nothing ends, opens or starts; after the start-up it goes on. There are
  no **missed** occurrences in this kind.

### Who may

As in F34: admins create series; users only when "Users may create series" is on, at most `max-per-user` series. A
user's back-to-back series keeps its owner busy continuously (F05: one running tournament per user), so other
tournaments of that user go through F33's queue between two occurrences.

### HTTP API

No new endpoint. Changes:

- `POST /api/series`, `PUT /api/series/{id}`: `rule` may be the back-to-back kind; problems are a 400 naming the
  field: `rule.firstStart` (missing, not 1 min to 90 days ahead), `rule.firstAfter` (not a running tournament the
  caller owns or, for admins, any running tournament), `rule.breakMinutes` (not 0 to 30), `rule` (both `backToBack` and days, times or cron).
- `GET /api/series/{id}`: `upcoming` holds the open occurrence (with `tournamentId`, `startsAt` or `startsAfter`),
  or the next opening; `skippable` is false.
- Tournament views gain `startsAfter: {id, name}` while an open occurrence waits for the previous one to end, and
  `series: {id, name, number}`; `waitingToStart` carries the reasons above.

### Storage

- The rule's JSON gains `backToBack`, `firstStart`, `firstAfter` and `breakMinutes`: no migration for them.
- `series_due` keeps one row per occurrence (for back to back: the instant it opened as `due`, unique per series),
  and gains a column `number` (null for the other kinds), written in the same transaction as the occurrence. Next
  free migration number.

### Web UI (server)

- **Series page:** the rule in words, "Back to back, first start 16 Dec 20:00 (Europe/Zurich)", and while it runs
  "Back to back: #17 running, #18 open, starts when #17 ends". The countdown of F34's banner becomes "starts when #17
  ends" while the previous one runs. The list of tournaments shows the numbers.
- **Tournament page:** "Starts when Nonstop Blitz #17 ends" linking to it, instead of a start time; while waiting,
  the reason.
- **Tournament list:** an open occurrence without `startsAt` sorts after those with a start time, with "after #17" in
  the column "Starts".
- **Colours:** only existing named tokens, as in F34 (running blue `--color-info`, waiting `--color-warning`,
  a cancel note `--color-danger`). No new token.

### Client

No change.

## Acceptance criteria

1. A back-to-back series with a first start opens its first occurrence `opensBefore` before it, named "<name> #1",
   and starts it at the first start (unit tests with a fixed clock).
2. When an occurrence starts, the next one opens at once without `startsAt`, takes entries and fillers, and shows
   "Starts when <name> #n ends".
3. The open occurrence starts at the first tick after the previous one finished, was cancelled or was deleted, with
   auto-join and fillers; engines that played the previous one may join it.
4. With a break of n minutes the open occurrence starts n minutes after the previous one ended (fixed clock), and its
   page shows the start time during the break.
5. While the previous occurrence is held by an admin pause or the update cutoff, the next one does not start.
6. With fewer than 2 entries the occurrence is retried every minute and is not cancelled; it starts when a second
   engine comes.
7. After a cancel of the open occurrence while nothing runs, or after a resume, the next opens with
   `startsAt = now + opensBefore`.
8. "First start when this tournament ends": the first occurrence opens at once and starts when that tournament ends.
9. A user's occurrence whose owner runs another tournament goes through F33's queue.
10. Pause opens nothing; End and the last date stop new occurrences; a change applies from the next one to open,
   including a change of the kind of rule.
11. A server restart never opens an occurrence twice and keeps the numbering.
12. Days-and-times and cron series behave as before (F34's tests pass unchanged).
13. Only existing named colour tokens (`palette.test.ts` unchanged); the ArchUnit rules pass without a change.

## Decisions

- **A third kind of rule, not a new object.** Back to back is a series like the others: same template, owner, pause,
  end, page and permissions. Only when an occurrence opens and starts differs. ADR 0061.
- **Opens when the previous one starts, starts when it ends** (after an optional break, default none). That gives
  the longest window for entries and no gap between tournaments, which is what was asked.
- **No late start allowance, no missed occurrences.** One open occurrence at a time can wait without piling up, and a
  stream of cancelled tournaments every 30 minutes on a quiet night would fill the list for nothing.
- **Numbers instead of dates in the names**, since several may run on one day and the start time is not known when
  an occurrence opens.

## Answers

Peter, 2026-12-16: (1) too few entries: the open occurrence waits without a limit and is retried every minute; (2)
names with a running number, "Nonstop Blitz #17"; (3) a setting **break between tournaments** (0 to 30 min, default 0)
is added; (4) Make recurring on a running tournament offers "first start when this tournament ends"; (5) never several
occurrences of one series at once.

## Open questions

None.
