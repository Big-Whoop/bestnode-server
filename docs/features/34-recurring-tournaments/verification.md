# F34: Verification

- **Pull requests:** server (this one; the client and the protocol do not change)
- **Built by:** Claude (project thread "Specify recurring tournaments")
- **Reviewed by:** a second Claude agent, see the pull request

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | `startsAt` starts the tournament as its owner with auto-join and fillers; starting earlier clears it | `SeriesTests#aTournamentStartsByItselfAtItsStartTime`, `#startingEarlierClearsTheStartTime`, `#anEditThatLeavesOutTheStartTimeKeepsItAndOnlyItsOwnCallTakesItAway`; the scheduler calls the same `TournamentStarts.start` as the Start button | pass |
| 2 | An admin makes a tournament recurring; the template has its settings; the preview gives 5 starts | `SeriesTests#anOccurrenceOpensBeforeItsStartAndStartsAtIt`, `series.test.ts` (`templateOf`: no "(copy)", no start time, slot ids dropped, only the owner's engines); `POST /api/series/preview` | pass |
| 3 | A user gets 403 while "Users may create series" is off; with it on at most `max-per-user` | `SeriesTests#onlyAdminsCreateSeriesUnlessUsersMay` | pass |
| 4 | An occurrence opens `opensBefore` ahead with the generated name, registering, invitations | `SeriesTests#anOccurrenceOpensBeforeItsStartAndStartsAtIt` (name "… 2026-12-15", with the time when several per day; user slots are copied, so the invited see it under Invitations as every tournament) | pass |
| 5 | At most one open occurrence per series | `SeriesTests#anOccurrenceOpensBeforeItsStartAndStartsAtIt`, `#anOccurrenceWaitsForThePreviousOneOfItsSeries` | pass |
| 6 | 20:00 Zurich is 19:00 UTC in winter, 18:00 in summer; spring gap and autumn overlap | `SeriesRuleTests` (8 tests, fixed instants, including a moved time that passes a later one of the same day) | pass |
| 7 | Too few entries: retried every minute, started when a second engine joins, else cancelled "not enough entries"; the next still opens | `SeriesTests#aStartWithTooFewEntriesIsRetriedAndThenCancelled` | pass |
| 8 | Wait for the previous one (admins), off starts next to it, users through F33's queue; never two waiting | `SeriesTests#anOccurrenceWaitsForThePreviousOneOfItsSeries`, `#withoutWaitingAnAdminsOccurrenceStartsNextToThePreviousOne`, `#anOwnerWhoRunsAnotherGetsTheDueOneQueued` | pass |
| 9 | Pause opens nothing; resume takes the next start ahead, none of the passed | `SeriesTests#aPausedSeriesOpensNothingAndResumesWithTheNextStartAhead` | pass |
| 10 | Skip, unskip before the opening time, skipping an open one cancels it (after a confirmation in the page) | `SeriesTests#aSkippedStartOpensNothingUntilTheSkipIsTakenBack`, `#skippingAnOpenOccurrenceCancelsIt`; the page asks `window.confirm` | pass |
| 11 | A change applies to occurrences not yet opened | `SeriesTests#aChangeAppliesToOccurrencesNotYetOpen` | pass |
| 12 | End; Delete 409 with occurrences | `SeriesTests#anEndedSeriesOpensNothingAndOnlyOneWithoutOccurrencesIsDeleted` | pass |
| 13 | A restart never opens one twice; catch-up after a downtime | `SeriesTests#afterADowntimeOldStartsAreMissedAndARestartNeverOpensOneTwice`, `TournamentRepositoryTests#aSeriesItsDueTimesAndItsTournamentsAreStored` | pass |
| 14 | While the site is paused an occurrence starts and its games wait; the pause offers to pause series with a start in 24 h | By construction: the scheduler starts through `TournamentStarts.start`, which F24 lets through while games wait (`PauseTournamentsTests`); site settings list active series with `nextStart` within 24 h and offer "Also pause these series"; screenshot `site-settings-*.png` | pass |
| 15 | The update card lists occurrences before T + 30 min; their games respect the cutoff | `GET /api/series/occurrences?until=T` (admins); the card lists those not yet open (open ones are among the cutoffs already); an occurrence is an ordinary tournament, so F27's cutoff applies (`ScheduledUpdateTournamentsTests`) | pass |
| 16 | Only existing named colour tokens | `palette.test.ts` unchanged and green; badges `text-info` / `text-warning` / `text-muted-foreground`, note `text-danger` (`series.test.ts#stateClass`) | pass |
| 17 | Timers `Mono.delay` / `Flux.interval`; ArchUnit unchanged | `SeriesScheduler` uses `Flux.interval` in a `SmartLifecycle.start`; the ArchUnit rules pass unchanged | pass |

`./gradlew build` passes (all server tests, ArchUnit rules, web UI tests including `palette.test.ts`).

Screenshots, light and dark, rendered from the built web UI with the API answers mocked:
`/mnt/project-files/bestnode/f34/` (project files): `series-page-*.png`, `make-recurring-*.png`, `tournament-*.png`,
`list-*.png`, `site-settings-*.png`.

## Deviations from the spec

- **An offline template engine is not entered as away.** An occurrence enters the template's engine slots through the
  same fill as any tournament, which enters only connected engines (F05 `whyNot`: "not connected"); an engine that is
  offline when the occurrence opens is tried again while the occurrence registers (auto-join and the fillers refresh
  it), and a slot still empty at the start is dropped as at every start. The spec's answer (8) said "entered and away
  (F12)"; that would have needed a second way into a tournament for one case.
- **The scheduler ticks every 5 s** (`bestnode.series.tick`, 1 s to 1 min) with `Flux.interval` instead of a
  `Mono.delay` planned to the next due time: it stays correct across clock changes, restarts and changes of a series
  without replanning, and a start is at most one tick late.
- **No `GET /api/series/{id}/stream`.** The series page polls every 30 s and after every button; occurrences are
  tournaments, whose own pages stream as before.
- **The F27 update card reads a separate endpoint**, `GET /api/series/occurrences?until=`, instead of new rows in
  `/api/site/update/preview`, so the update's own preview stays unchanged.
- **`startsAt` is a setting but not in the tournament form** (left to the form's redesign, Peter 2026-12-14); it is
  set through the API, and every occurrence has it. The recurrence settings have a small provisional page of their own
  (Make recurring, Change) with only the recurrence fields; the template is the tournament's settings.
- **A due time whose occurrence cannot open** (the template no longer passes the settings check, its opening book is
  gone, its owner was removed) is recorded as missed, so the series goes on with the next one.
- **An edit that leaves out `startsAt` keeps it** (as one that leaves out `maxParallel` or `autoJoin`), since the
  form does not show it; `DELETE /api/tournaments/{id}/starts-at` takes it away, except from an occurrence, which is
  skipped in its series instead. Found in review: otherwise every edit from the form would have cleared an
  occurrence's start time and stalled its series.
- The site's switch "Users may create series" is also in `GET /api/site` (`usersMayCreateSeries`), so the tournament
  page knows whether to show Make recurring to a user who is no admin.

## Later changes

- **Series page redesign** (2026-12-15, Peter picked the mockups): a banner with the rule, the settings as chips and
  a countdown to the next start with Enter once its tournament is open; "Coming up" with Skip/Unskip; "Winners", the
  tournaments won by shown name (from `winner`, so two setups with the same shown name count together); the
  tournaments as a list with badges (missed red, as the server was down). The provisional page is gone.
- **Cron expressions** (2026-12-15, Peter asked for them): a rule may give `cron` instead of `days` and `times`,
  `{cron: "0 20 * * 1-5", zone: "Europe/Zurich", first, last}`: five fields (minute, hour, day of month, month, day of
  week) or a macro such as `@daily`, read by Spring's `CronExpression` (so day of month and day of week must both
  match, unlike classic cron, which takes either). It is matched against local times in the zone exactly like days and
  times: a time in the spring gap moves forward by the gap, one that exists twice in autumn is due once. The shortest
  gap (for `opensBeforeMinutes`, which must be shorter) is measured by the local clock over its first 9,000 starts
  within a year of the first date (cron fields combine, so the shortest gap of a day repeats every day); there is no other lower bound, so `*/5 * * * *` starts every five minutes (Peter 2026-12-17; it
  was at least 60 minutes before), and an expression
  that never matches between the first and last date is a 400 on `rule.cron`. An occurrence's name carries its time when the
  expression can start twice a day. Stored in the rule's JSON, no migration. The form has a choice "Days and times" or
  "Cron expression".
