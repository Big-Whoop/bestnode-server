# F49: Verification

- **Pull requests:** server (this pull request; the client and the protocol do not change)
- **Built by:** Claude (project thread "Follow the strongest engine")
- **Reviewed by:** a second Claude agent (see the pull request)

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Game page and tournament page offer *Strongest in this tournament* and *Strongest on the site*; no other page | `FollowSelect` options (shared by game and tournament page); screenshots in `verification/` | pass |
| 2 | The leader's fresh game is taken with the going dialog and countdown, and waits for the page | `follow.test.ts` "goes to the fresh game of the leader…"; `FollowersTests#theStrongestOfTheTournamentWaitsLikeAnyUntilThePageNamesItsGame`; `verification/tournament-strongest-light.png` | pass |
| 3 | Leader idle: the fresh game with the best stronger side; only older games: the strongest after 2 s | `follow.test.ts` "goes to the fresh game of the leader…", "takes the strongest of the older games only after the settle time" | pass |
| 4 | Ties: weaker side, then round, board, game | `follow.test.ts` "breaks a tie…"; server order `StrongestTests#ordersByTheStrongerSideThenTheWeakerThenTheEarlierStart` | pass |
| 5 | Before any counted game, the site ranking of the entries, unranked last | `follow.test.ts` "orders the entrants by the standings, or by the site…", "takes an entrant's place on the site…" | pass |
| 6 | A change of the lead during the countdown does not change the game | the page names `to` once and keeps it (`useFollow` goes to `follow.to` unchanged; `step` is only asked while `to` is unset or for a new `from`) | pass (by construction) |
| 7 | *Strongest in this tournament* ends with the tournament | `follow.test.ts` "ends with the tournament, and with no game left" | pass |
| 8 | Site follow goes into the strongest game of the variant in any visible tournament, names it, counts down its wait | `follow.test.ts` "follows the site into the strongest fresh game of any tournament…", "…counts down its own tournament's wait"; `verification/site-follow-dark.png` | pass |
| 9 | A tournament the viewer may not see is never chosen and never waits for it | stream: `StrongestController` keeps only games whose tournament `view(id, account)` answers; gate: `FollowersTests#theStrongestOfTheSiteWaitsInEveryVisibleTournamentOfItsVariant` | pass |
| 10 | No ranked engine playing: waits with its text, never ends with a tournament | `follow.test.ts` (`stepSite` with no games waits; "tells what it waits for") | pass |
| 11 | Survives other tournaments' games and reloads; tournament and site targets exclude each other | kept under `bestnode.follow.site` in session storage, read first by every tournament's page; `save` removes the other key | pass (by construction, checked in the browser with mocked streams) |
| 12 | `PUT /api/follows/{viewer}` accepts `strongest` and `site:<variant>`, other variants 400 | `FollowControllerTests#keepsAFollowOfAVisibleTournamentAndRefusesTheRest`, `FollowersTests#parsesTheTargetsOfTheGamePage` | pass |
| 13 | `GET /api/live/strongest` strongest first, at most once a second, holds the viewer | `FollowControllerTests#theStrongestGamesOfTheSiteComeAsAStreamOfAVariantWithARanking`, `StrongestTests`, `RankingsLifecycleTests#ranksAnEngineByThePlaceOfTheSetupOfItsFeatures`; opened through `Followers.watched` | pass |
| 14 | The gate holds a fresh game for an undecided viewer only when the page would choose it | see deviations | deviation |
| 15 | Unit tests for order and choice; server tests for gate, stream order, visibility | as above; `npm test` 384 green, `./gradlew build` green | pass |
| 16 | Architecture rules hold, no test disabled, only existing palette names | `./gradlew build` (ArchUnit, `palette.test.ts` unchanged) | pass |

## Deviations from the spec

- **Start gate for an undecided viewer (criterion 14).** A viewer following the strongest that has not named its game
  yet is expected by every fresh game that fits (of its tournament, or of a visible tournament of its variant), as
  "any" has been since ADR 0025, not only by the one the page would choose. The gate lives in `game`, which the
  tournament director depends on, so it cannot read the standings; the page names its choice in `to` as soon as it
  sees the start, and from then on only that game waits. Other fresh games wait only that moment.
- **Visible tournaments of a site follow** are taken when the tab tells its follow; the tab tells again at each
  switch, so a tournament made visible later is covered from the next switch on.
- **Ranked by the setup a side plays as.** A running game's side is found in the last computed ranking by its
  engine, `id name` and the features its client reported at the start (carried in the game's start event, not shown
  to spectators); with no exact match, its setup that played last, as the Swiss seeding does.
