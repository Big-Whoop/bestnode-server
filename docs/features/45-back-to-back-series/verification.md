# F45: Verification

- **Pull requests:** server (this one; the client and the protocol do not change)
- **Built by:** Claude (project thread "Add back-to-back mode for recurring tournaments")
- **Reviewed by:** a second Claude agent, see the pull request

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | The first occurrence opens `opensBefore` ahead, is named "<name> #1" and starts at the first start | `BackToBackSeriesTests#theFirstOpensBeforeItsFirstStartAndTheNextOpensWhenItStartsAndStartsWhenItEnds` | pass |
| 2 | When one starts the next opens at once without `startsAt`, takes entries and shows "Starts when <name> #n ends" | same test (`start.afterId`, `afterName`, series page `upcoming.after`); `series.test.ts` (`startLine`) | pass |
| 3 | The open one starts at the first tick after the previous one ended (cancelled here), with auto-join and fillers | same test; the scheduler starts it through `TournamentStarts.start` like every start | pass |
| 4 | With a break of n minutes it starts n minutes after the end; the page shows the start time during the break | `BackToBackSeriesTests#aBreakDelaysTheNextStartAfterTheEnd` | pass |
| 5 | A previous one held by an admin pause or the update cutoff holds the next one | By construction: the next starts only when no occurrence of the series is `running`, and a paused or cut-off tournament stays `running` (`PauseTournamentsTests`, `ScheduledUpdateTournamentsTests`) | pass |
| 6 | Too few entries: retried every minute, never cancelled | `BackToBackSeriesTests#withTooFewEntriesItWaitsWithoutALimit` (still registering 5 h later, `until` empty) | pass |
| 7 | After a cancel while nothing runs, or a resume, the next opens with `startsAt = now + opensBefore` | `BackToBackSeriesTests#whenNothingRunsTheNextOpensWithItsRegistrationTime` | pass |
| 8 | "First start when this tournament ends" | `BackToBackSeriesTests#theFirstCanFollowARunningTournament` (also: another user's or an unknown tournament is a 400) | pass |
| 9 | A user's occurrence whose owner runs another goes through F33's queue | By construction: a refused start goes through `startRefused`, which queues it as in F34 (`SeriesTests#anOwnerWhoRunsAnotherGetsTheDueOneQueued`); a queued one is left to F33 | pass |
| 10 | Pause, End and the last date; a change applies from the next one to open, also of the kind of rule | `#whenNothingRunsTheNextOpensWithItsRegistrationTime` (pause/resume), `#aFirstStartThatPassedWhilePausedIsNotUsed`, `#theLastDateEndsTheSeries`, `#theRuleIsChecked`, `#aChangeOfKindGoesOnInBothDirections` (to times: the open one still starts when the one before ends; back: the new first start counts) | pass |
| 11 | A restart never opens one twice and keeps the numbering | `BackToBackSeriesTests#aRestartKeepsTheNumbers`; `TournamentRepositoryTests#aBackToBackSeriesKeepsItsRuleAndNumbers` (rule JSON and `series_due.number`, migration V28) | pass |
| 12 | Days-and-times and cron series as before | `SeriesTests`, `SeriesRuleTests` unchanged and green | pass |
| 13 | Only existing named colour tokens; ArchUnit unchanged | `palette.test.ts` unchanged and green; no new class names of colours; the ArchUnit rules pass unchanged | pass |

`./gradlew build` passes (all server tests, ArchUnit rules, web UI tests including `palette.test.ts`).

Screenshots of the series page, light and dark, rendered from the built web UI with the API answers mocked:
`/mnt/project-files/bestnode/f45/` (project files): `series-page-*.png`.

## Deviations from the spec

- **A back-to-back series whose next tournament cannot open** (its owner is gone, the template no longer passes the
  settings check) records nothing as missed: it tries again at every tick and logs at debug level, since recording
  a missed opening every 5 s would fill the table. Timed series keep F34's missed record.
- **The rule's JSON gains `backToBack`, `firstStart`, `firstAfter` and `breakMinutes`**; `first` is `null` for this
  kind. The form (F40) gets a third schedule choice "Back to back" with First start (date and time in the browser's
  zone), Break and, on Make recurring from a running tournament, "First start when … ends". Late start and Wait for
  the previous one are hidden for this kind.
- **The tournament's stream** is told when the tournament an open occurrence waits for ends, or its start time
  changes, by the scheduler's tick, so that its page switches from "Starts when … ends" to the countdown.
- **The first start counts only while it is ahead**: when it passed while the series was paused or the server was
  down, the first one opens with `now + opensBefore` like any start when nothing runs. When the tournament the first
  one follows has already ended at the next tick, it starts at once (after the break).
- **While a start waits for entries**, the view's `startsAt` is empty (the list sorts it after those with a start
  time) and the page shows the reason.
- **The series page** shows "Back to back: #17 running, #18 open, starts when #17 ends" under the rule, built from its
  tournaments.
- **A deleted previous occurrence** counts as ended, but no break follows it (a deleted tournament has no end time).
