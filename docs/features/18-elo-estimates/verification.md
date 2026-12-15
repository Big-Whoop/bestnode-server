# F18: Verification

- **Pull requests:** part 1 server PR 61; part 2 (rankings across tournaments) its own pull request from the same
  branch `claude/project-thread-wwtdc1` (link in its description).
- **Built by:** Claude (the F18 spec thread).
- **Reviewed by (part 2):** a second Claude agent: no blockers. Fixed after the review: a failed computation is
  tried again and the minute check survives a slow database; the setup page asks the tournaments who may see which
  (owners and participants of private tournaments too); an edit without `rated` keeps it; a machine change
  recomputes; a stray `%` in a setup's path; the JSON of rankings and setup pages is tested.
- **Reviewed by (part 1):** a second Claude agent: no blockers. Fixed after the review: one pair or results without spread
  show `±∞` instead of `±0`; a game waiting for its pair is left out of the counts too; criteria 1, 3, 4 and 10 got
  the tests they name; `Standings.of` builds the crosstable from games grouped by pair (it took 130 ms for 64
  entries); `Modal` moved to `components/ui`; NaN can never reach JSON; a fit that does not converge is logged.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Forfeits, byes, aborted games change nothing; adjudicated games count; a replaced game counts once | `StandingsTests#ratesOnlyCountedGamesAndSummarisesThem` (forfeit, bye and aborted game), `#countsAdjudicatedGamesAndNotInterruptedOnes`; a replacement game is the same pairing row as the game it replaces, so it is one result | pass |
| 2 | Four-entry round robin matches an independent implementation within 0.1 Elo; mean 0 | `RatingsTests#matchesAnIndependentFitOfAFourEntryDoubleRoundRobin`: reference values from a separate Python implementation (Hunter's MM algorithm for the fit, numpy's inverse for the sandwich) | pass |
| 3 | All wins, all losses, a separated group: finite, right order | `RatingsTests#keepsPerfectScoresAndSeparatedGroupsFinite` (an entry with all wins, one with all losses, a group that beat the rest) | pass |
| 4 | Two entries: rating difference and interval agree with the delta method within 1 Elo | `RatingsTests#reducesToTheTrinomialHeadToHeadForTwoEntries` (W 30, D 50, L 20 against the printed +34.9 ±48.5), `#reducesToThePentanomialHeadToHeadForTwoEntriesWithPairs` ([2, 10, 25, 9, 4] against +10.4 ±44.8) | pass |
| 5 | Pairs that go the same way widen, pairs that split narrow the interval | `RatingsTests#widensTheIntervalForPairsThatGoTheSameWayAndNarrowsItForPairsThatSplit` | pass |
| 6 | LOS next: Φ of difference over its deviation, null for the last, below ½ when the entry below is rated higher | `RatingsTests#losIsBelowAHalfWhenTheOtherIsRatedHigher`, `#hasNoLosWhereTheDifferenceHasNoSpread`, `StandingsTests#givesLosToTheNextPlaceAndNoneToTheLast` | pass |
| 7 | REST, `snapshot` and `standings` events carry the fields; no counted game gives nulls and a zero summary | `TournamentApiTests` (finished view and the last `standings` event of a real tournament with three clients), `StandingsTests#hasNoRatingsBeforeTheFirstCountedGame` | pass |
| 8 | `lib/elo.ts` reproduces both examples and the special cases | `elo.test.ts` (+34.9 ± 48.5, LOS 92.1 %; +10.4 ± 44.8, LOS 67.7 %; score 0/1, W = L = 0, se = 0, a pair waiting, forfeits) | pass |
| 9 | Elo and LOS from `@xl`, dialog from a crosstable cell and *Compare*, match box for two entries, summary line | screenshots 01–07 (the repository has no component tests); the logic behind them in `elo.test.ts` ("what is compared": the dialog's entrants and when a match box shows; "the summary line") | pass |
| 10 | `Standings.of` for 64 entries and 4032 games under 50 ms | `StandingsTests#computesSixtyFourEntriesAndADoubleRoundRobinQuickly` (best of five) | pass |
| 11 | No new colour; screenshots light and dark, phone | `palette.test.ts`; screenshots below | pass |

### Part 2

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 12 | `rated` stored, `true` for new tournaments, `false` for stored ones; unrated games and test matches change no ranking | `TournamentRepositoryTests#newTournamentsAreRatedUnlessTheySayOtherwiseAndOldOnesAreNot`, `RankingStoreTests#readsOnlyCountedGamesOfRatedTournamentsOfTheVariantInTheWindow` (an unrated tournament, a forfeit, the other variant); F02 test matches are not tournament games, which the query starts from; settings change only while `registering`, as every setting already does; `tournamentForm.test.ts` (new and cloned tournaments rated, an edit keeps the stored value) | pass |
| 13 | Ranking = part 1 fit over the same games; older than 180 days left out; 19 games provisional, 20 listed | `RankingsTests#ratesLikeTheFitOverTheSameGamesCentredOnTheListedSetups`, `#listsASetupFromTwentyGames`; the window: `RankingStoreTests` (a game after the window is left out) and `RankingsLifecycleTests` (reads from now − 180 days) | pass |
| 14 | Two separate groups: only the larger rated, the other *not connected*; one game connects them | `RankingsTests#ratesOnlyTheLargestConnectedGroupUntilAGameConnectsThem` | pass |
| 15 | Each user once, with their best listed setup | `RankingsTests#showsEachUserOnceWithTheirBestSetup` | pass |
| 16 | A new `id name` keeps the setup; the setup page lists both with first and last game | `RankingsTests#keepsASetupAcrossEngineVersionsAndNamesThemOnItsPage`; `rankings.test.ts` (the change as a point on the chart) | pass |
| 17 | Recomputed at most once a minute after rated games end and once at start; one snapshot per listed setup and day, replaced on the same day | `RankingsLifecycleTests` (virtual time; snapshots of listed setups only), `RankingStoreTests#keepsOneSnapshotPerSetupAndDay` | pass |
| 18 | Rankings page (tabs, variant switch, provisional rows), setup page with chart, *machine* field, *Rated* switch | screenshots 08–16; `router.test.ts`, `rankings.test.ts`, `tournamentForm.test.ts`; the machine endpoint and `/api/rankings` over HTTP in `AccountApiTests#aClientDescribesItsMachineForTheRankings` | pass |

`./gradlew build` passes (all server and frontend tests).

## Screenshots

Taken from the web UI against mocked API answers whose standings were computed with the reference implementation
above (a four-entry double round robin of 48 games, and a two-entry match of 49 games with one pair half played):

- [01-standings-light.png](screenshots/01-standings-light.png), [02-standings-dark.png](screenshots/02-standings-dark.png):
  the summary line, *Compare*, Elo `+78 ±73` and LOS columns next to the points.
- [03-head-to-head-light.png](screenshots/03-head-to-head-light.png): opened from a crosstable cell, pentanomial.
- [04-head-to-head-dark.png](screenshots/04-head-to-head-dark.png): opened with *Compare*.
- [05-match-dark.png](screenshots/05-match-dark.png), [06-match-light.png](screenshots/06-match-light.png): the match
  box of a running two-entry tournament, with *1 game waiting for its pair*.
- [07-standings-phone-dark.png](screenshots/07-standings-phone-dark.png): the phone keeps its columns; *Compare* is there.

Part 2, against mocked API answers:

- [08-rankings-setups-light.png](screenshots/08-rankings-setups-light.png), [09-rankings-setups-dark.png](screenshots/09-rankings-setups-dark.png):
  the setups with machine and engine, a provisional setup muted with `?`, two setups *not connected yet* below.
- [10-rankings-users-light.png](screenshots/10-rankings-users-light.png): the users with their best setup.
- [11-setup-light.png](screenshots/11-setup-light.png), [12-setup-dark.png](screenshots/12-setup-dark.png): the daily
  rating with its interval band, the point where Stockfish 17.1 became Stockfish 18, the versions and tournaments.
- [13-rankings-phone-dark.png](screenshots/13-rankings-phone-dark.png), [14-setup-phone-light.png](screenshots/14-setup-phone-light.png): phone.
- [15-account-machine-light.png](screenshots/15-account-machine-light.png): a client's machine, shown and edited.
- [16-tournament-form-rated-dark.png](screenshots/16-tournament-form-rated-dark.png): *Rated* next to *Ponder*.

## Deviations from the spec

- *Compare with…* is a **Compare** button in the standings' header, not an entry menu (there is none): it opens the
  dialog for the first two places, and both entries can be changed in the dialog. It is the way to the head-to-head
  on a phone, where the crosstable is hidden.
- Only crosstable cells with at least one game open the dialog.
- The head-to-head is **pentanomial from two complete pairs** on, trinomial before: with one pair there is no spread
  to estimate an interval from, and a double round robin gives two entries exactly one pair until gauntlet cycles
  (F17) come.
- Where the results have **no spread** (one pair, only draws), the head-to-head shows `±∞` and LOS `—` instead of
  `±0`; the server's `losNext` is `null` then too (the field table of the spec names only the last place).
- A game waiting for its pair is left out of the counts as well, so that score and Elo agree.
- The screenshots show data that today's server would not produce in one tournament (eight games of two entries in
  a four-entry double round robin, a two-entry match of 25 pairs): they show the UI with cycles as F17 will bring them.
- The ratings take a complete pair as both games of one encounter (`round.board`) that were counted, as F19 defines an
  encounter; gauntlet cycles (F17) give their encounters the same key when they are built.

Part 2:

- The lists are recomputed by a check **once a minute** whether a rated game ended since (the count and last end of
  rated games, read from the database) instead of a `sample` of a game-end `Flux`: the server has no stream of all
  game ends that also covers games ended while another server instance or a restart was running, and a query per
  minute is cheap. The result is the same: at most once a minute after games end, and once at start.
- The API has `from` and `to` at the top level of the ranking instead of a `window` object.
- The setup page's route is `/rankings/{variant}/setups/{user}/{client}/{engine}`; setups always have three parts.
- The setup page lists only rated tournaments the viewer may see and says how many others there are.
- Snapshots are written for listed (connected, not provisional) setups only, so the chart starts on the day a setup
  is first listed; provisional setups have no history.
- `rated` of settings stored before F18 is `null` (not rated); a clone of such a tournament is rated, as a new one is.
  An edit that does not name `rated` keeps what was stored.
- The user ranking also lists users whose only connected setups are provisional, after those with a listed setup,
  muted with `?`, so that a newcomer finds themselves; the spec names only the best listed setup.
- The setup page names the rated tournaments the viewer may see (the same rule as the tournament list) and counts
  the others; the engine versions and the last `id name` come from all its rated games, as they are no secret of a
  tournament.
- A computation that fails, or a check that hangs for 50 s, is tried again a minute later.

## Notes for later features

- `Ratings` is a pure function of `Ratings.Game`s; part 2 (rankings) feeds it the rated games of 180 days.
- `lib/elo.ts` is the only head-to-head; the server has none.
- `Ratings.Game.unit` is an `Object`; the rankings use a key of tournament, round and board, so pairs never span
  tournaments.
- Auto-join (F21) and a user ranking per time control (seasons, later) can build on `Rankings.of`, which is pure.

## Later changes

- **Rankings page redesign** (2026-12-15, Peter picked the mockups): each rating is a dot with its 95 % interval on
  one shared axis; tiles for the best setup and the climber of the week; ▲▼ places gained or lost in 7 days. For
  them `GET /api/rankings/{variant}` also returns `weekAgo`: the listed setups of the last snapshot on or before
  7 days before `to`, best first (`RankingStore.ratingsOn`). The places a week ago are their order there.
