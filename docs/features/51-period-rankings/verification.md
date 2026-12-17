# F51: Verification

- **Pull requests:** server (this pull request). The protocol and the client do not change.
- **Built by:** Claude (project thread "Add monthly, seasonal and yearly rankings")
- **Reviewed by:** a second Claude agent; no must-fix findings. Fixed from its should-fix and nits: freezing is
  idempotent (`on conflict do nothing`, rows only with a new period), a two-minute grace before freezing, fewer queries
  per request, games on the winner tile, `isFinal` pinned out of the JSON.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | A game at 2026-12-31 23:59 UTC counts in December, Winter 2026/27 and 2026; one at 2027-01-01 00:01 UTC in January, Winter 2026/27 and 2027; both in all time | `PeriodTests#aGameJustBeforeMidnightUtcOnNewYearsEve…`, `RankingsLifecycleTests#freezesEveryEndedPeriodOnceFromItsOwnGames` (one game each side of New Year) | pass |
| 2 | A period's ranking is the all-time fit over only its games | `RankingsLifecycleTests#fitsTheCurrentMonthSeasonAndYearOverTheirOwnGamesOnly` (the same `Rankings.of` over the filtered games) | pass |
| 3 | 25 games in all, 12 in the month: listed in all time, provisional in the month | same `LISTED_GAMES` rule per fit; `fitsTheCurrentMonth…` (5 games in the month: provisional) | pass |
| 4 | A month is frozen by the next run after its end and does not change afterwards | `freezesEveryEndedPeriodOnceFromItsOwnGames` (second run writes nothing), `PeriodStoreTests#keepsAFrozenPeriodWithItsRowsAsTheyWere…`; nothing ever updates or deletes the frozen tables | pass |
| 5 | After a downtime across a month's end the first run freezes it from its own games | `freezesEveryEndedPeriodOnceFromItsOwnGames` (run on 3 February freezes October to January) | pass |
| 6 | On first deployment every finished period since the first rated game is frozen | same test (a run with no frozen periods), `RankingsLifecycleTests#listsTheEndedPeriodsSinceTheFirstGame` | pass |
| 7 | `?period=month&at=…`, current month without `at`, all time without `period`; future key 404, invalid key 400 | `AccountApiTests` (404, 400 cases), `RankingController#ranking`; JSON of `period` in `RankingStoreTests#writesRankingsAndSetupPagesAsTheWebUiReadsThem` | pass |
| 8 | `/periods?kind=month` lists finished months newest first with podiums | `PeriodStoreTests` (order, `RankingController.summary`), `AccountApiTests` (endpoint answers a page) | pass |
| 9 | The setup page shows current places and podiums | `PeriodStoreTests` (`podiums`, provisional third left out), JSON in `RankingStoreTests`, screenshots `setup-*.png` | pass |
| 10 | Page switches period kinds, steps between periods, winner, hall of fame, URLs; old URLs show all time | `router.test.ts`, `rankings.test.ts`; screenshots `month-final-*.png`, `month-running-light.png`, `users-final-light.png`, `all-time-light.png` | pass |
| 11 | Swiss seeding and follow the strongest read all time | `RankingsLifecycle#rating` reads `Computed.all()`; `seedsAnEngineByTheSetupOfItsFeatures…` unchanged and green | pass |
| 12 | Four fits per variant stay well under the 50 s limit with 20 000 games | `RankingsLifecycleTests#computesFourRankingsPerVariantOverTwentyThousandGames…` (whole run about 1 s in the container) | pass |

Only existing named palette colours are used (the cup is `text-warning`, as place 1 in the standings); `palette.test.ts`
is unchanged and green. Screenshots are taken from the web UI with mocked API answers.

## Deviations from the spec

- The hall of fame pages on the server, but a page is cut from the list of frozen periods in memory (a few dozen a
  year).
- A period is frozen two minutes after its end at the earliest, so that a game that ended just before midnight but
  was written a moment later still counts in it; until it is frozen (two to three minutes) the ended period answers
  404.
- A current period without any game answers 200 with empty lists, so the page can say so; only a period that has not
  begun, or an ended one that is not frozen, answers 404.
- The second tile of a finished period is its best user; the week's climber stays an all-time tile.
- New texts are in English; F48 (languages) is not built yet, so they get translation keys with it.
