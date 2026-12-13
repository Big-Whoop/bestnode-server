# F18: Verification (part 1)

- **Pull requests:** server from branch `claude/project-thread-wwtdc1` (link in its description). Part 2 (rankings
  across tournaments) follows in its own pull request and adds its rows here.
- **Built by:** Claude (the F18 spec thread).
- **Reviewed by:** a second Claude agent: no blockers. Fixed after the review: one pair or results without spread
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

## Notes for later features

- `Ratings` is a pure function of `Ratings.Game`s; part 2 (rankings) feeds it the rated games of 180 days.
- `lib/elo.ts` is the only head-to-head; the server has none.
- `Ratings.Game.unit` is an `Object` (an `Encounter` or a pairing `Key`); part 2 needs a unit that spans
  tournaments, so it should become a small key type then.
