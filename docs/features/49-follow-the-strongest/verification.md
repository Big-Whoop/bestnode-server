# F49: Verification

- **Pull requests:** server (this pull request; the client and the protocol do not change)
- **Built by:** Claude (project thread "Follow the strongest engine")
- **Reviewed by:** a second Claude agent; fixed before merging: the site follow judged the game on screen ended when
  it had no ranked side (now from its tournament), a lead change during the countdown changed the chosen game (now
  kept), the gate held games no site follower could choose (now only games with a ranked side), visibility in the
  stream rechecked at least every 10 s, a site follow ends every tournament follow of the tab, the dialog keeps the
  chosen site game once it leaves the list, and the dropdown on an ended tournament offers only ending a site follow

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Game page and tournament page offer *Rank 1 in this tournament* (first built as *Rank 1 in this tournament*, which the screenshot shows) and *Strongest on the site*; no other page | `FollowSelect` options (shared by game and tournament page); screenshots in `verification/` | pass |
| 2 | The leader's fresh game is taken with the going dialog and countdown, and waits for the page | `follow.test.ts` "goes only to the games of rank 1…"; `FollowersTests#theStrongestOfTheTournamentWaitsLikeAnyUntilThePageNamesItsGame`; `verification/tournament-strongest-light.png` | pass |
| 3 | Leader idle: the fresh game with the best stronger side; only older games: the strongest after 2 s | changed by Peter on 2026-12-17: rank 1 only, waiting while it does not play; `follow.test.ts` "goes only to the games of rank 1, waiting while it does not play", "takes an older game of rank 1 only after the settle time"; the site follow keeps the rule (`stepSite` tests) | pass (as changed) |
| 4 | Ties: weaker side, then round, board, game | tournament: a shared place 1 is the first listed, `follow.test.ts` "follows whoever holds rank 1 at the switch…"; site: server order `StrongestTests#ordersByTheStrongerSideThenTheWeakerThenTheEarlierStart` | pass |
| 5 | Before any counted game, the site ranking of the entries, unranked last | `follow.test.ts` "orders the entrants by the standings, or by the site…", "takes an entrant's place on the site…" | pass |
| 6 | A change of the lead during the countdown does not change the game | `step` and `stepSite` return the game in `to` once it is set: `follow.test.ts` "keeps the game it chose when the lead changes during the countdown" | pass |
| 7 | *Rank 1 in this tournament* ends with the tournament | `follow.test.ts` "ends with the tournament, and with no game left" | pass |
| 8 | Site follow goes into the strongest game of the variant in any visible tournament, names it, counts down its wait | `follow.test.ts` "follows the site into the strongest fresh game of any tournament…", "…counts down its own tournament's wait"; `verification/site-follow-dark.png` | pass |
| 9 | A tournament the viewer may not see is never chosen and never waits for it | stream: `StrongestController` keeps only games whose tournament `view(id, account)` answers; gate: `FollowersTests#theStrongestOfTheSiteWaitsInEveryVisibleTournamentOfItsVariant` | pass |
| 10 | No ranked engine playing: waits with its text, never ends with a tournament | `follow.test.ts` (`stepSite` with no games waits; "tells what it waits for"); a game on screen without a ranked side counts as played until its tournament says it ended: "waits on a game without a ranked side while it is still played" | pass |
| 11 | Survives other tournaments' games and reloads; tournament and site targets exclude each other | kept under `bestnode.follow.site` in session storage, read first by every tournament's page; `save` removes the other key | pass (by construction, checked in the browser with mocked streams) |
| 12 | `PUT /api/follows/{viewer}` accepts `strongest` and `site:<variant>`, other variants 400 | `FollowControllerTests#keepsAFollowOfAVisibleTournamentAndRefusesTheRest`, `FollowersTests#parsesTheTargetsOfTheGamePage` | pass |
| 13 | `GET /api/live/strongest` strongest first, at most once a second, holds the viewer | `FollowControllerTests#theStrongestGamesOfTheSiteComeAsAStreamOfAVariantWithARanking`, `StrongestTests`, `RankingsLifecycleTests#ranksAnEngineByThePlaceOfTheSetupOfItsFeatures`; opened through `Followers.watched` | pass |
| 14 | The gate holds a fresh game for an undecided viewer only when the page would choose it | see deviations | deviation |
| 15 | Unit tests for order and choice; server tests for gate, stream order, visibility | as above; `npm test` 384 green, `./gradlew build` green | pass |
| 16 | Architecture rules hold, no test disabled, only existing palette names | `./gradlew build` (ArchUnit, `palette.test.ts` unchanged) | pass |

## Deviations from the spec

- **Start gate for an undecided viewer (criterion 14).** A viewer following the strongest that has not named its game
  yet is expected by every fresh game that fits (of its tournament, or of a visible tournament of its variant), as
  "any" has been since ADR 0025, not only by the one the page would choose; for the site only games with a ranked
  side, the only ones the page can choose. The gate does not read the standings (the tournament director depends on
  it); the page names its choice in `to` as soon as it sees the start, and from then on only that game waits. Until
  then, while a site follower waits with nothing to go to, each fresh game of its variant with a ranked side in a
  tournament it may see waits for it, at most that tournament's wait.
- **Visible tournaments of a site follow** are taken when the tab tells its follow; the tab tells again at each
  switch, so a tournament made visible later is covered from the next switch on. The stream asks again which
  tournaments the viewer may see whenever the games change and at least every 10 s.
- **Ranked by the setup a side plays as.** A running game's side is found in the last computed ranking by its
  engine, `id name` and the features its client reported at the start (carried in the game's start event, not shown
  to spectators); with no exact match, its setup that played last, as the Swiss seeding does.
