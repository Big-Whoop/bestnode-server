# F49: Follow the strongest

- **Status:** built ([verification](verification.md))
- **Repositories:** server (the client and the protocol do not change)
- **Builds on:** F03 (game page), F04 (standings), F18 part 2 and F46 (rankings of setups), the follow of
  ADR 0025 (dialogs, countdown, games wait for their followers, tournament-page follow), F26 (live boards).
- **Decision record:** [ADR 0065](../../decisions/0065-follow-the-strongest.md): two new follow targets; the
  tournament's strongest is chosen by the page from the standings, the site's strongest by the server from the
  rankings, which only it sees across tournaments.

## Goal

Today Follow goes from game to game of one tournament: the next game that starts, any game being played, or the
games of one engine. Afterwards (Peter, 2026-12-17) one can also follow **the strongest engine**: **a) in the
tournament**, by its standings, or **b) on the site**, by the rankings. The page then always shows a game of the
engine that leads, wherever it plays, and moves on with the same dialogs, countdown and wait as every follow today.

## Scope

In:

- Two follow targets: *Strongest in this tournament* and *Strongest on the site*, in the follow dropdown of the game
  page and the tournament's page (Peter, 2026-12-17: only there).
- The rule for which game each of them goes to, the same in the page and in the server's start gate.
- A follow of the site that crosses tournaments: it is kept for the tab, not per tournament, and goes into games of
  every tournament the viewer may see.
- A small server stream of the running games ordered by the rankings, for the site follow.
- The dialogs' texts for the two targets.

Not in:

- Switching away from a game that is still being played because someone else took the lead. A follow moves only
  once the game on screen has ended, as today.
- A *Follow the strongest* on the rankings page, the games list or the start page (Peter, 2026-12-17).
- The live boards (F26) and the tournament list's follow: they keep their own choices. A later feature may add
  "strongest first" as a sort of the boards.
- A follow of the strongest *user* (by their best setup): the setup is what plays, so the setup is what is followed.
- Any change to how standings or rankings are computed.

## Behaviour

### Who is strongest

**In the tournament:** the entries by their place in the tournament's standings (points, then the tournament's
tiebreaks, F38), as the standings table shows them. Before an entry has played a game, every entry is equal; then
the order is the entries' place in the site ranking of the tournament's variant (unranked ones after the ranked, in
the order the standings list them).

**On the site:** the setups by their place in the ranking of a variant (F46), listed setups first by place, then
provisional setups by rating; a setup without a rating does not count. The variant is the one of the game on screen
(or of the tournament, on its page); it stays for the whole follow. The server
records the features of both sides when a game starts (F46), so it finds the setup of each side of a running game by
those features, and with it its rank; a combination not seen before is a new setup and has no rank yet.

A game is as strong as its stronger side; between two games with an equally strong stronger side, the weaker side
decides, then round, board and game (tournament) or the earlier start (site).

### Which game a follow goes to

(For a tournament this section was replaced by *Rank 1 in this tournament* below; it holds for the site.)

Once the game on screen has ended (or at once on the tournament's page or after choosing), the
follow goes to **the strongest game being played that fits**, with the rule the other targets already have
(ADR 0025):

1. A game that started after the game on screen ended comes first, since it waits for the page.
2. Among those, the strongest. So when the leader starts a game, the follow goes there; when the leader is idle or
   between games, it goes to the game of the strongest engine that does play.
3. A game that was already being played is taken only `SETTLE_MS` (2 s) after the end, the strongest of them.
4. Nothing being played: the follow waits, with the waiting dialog.

The choice is made once per switch: when the page has named the game it goes to (`to`), a change of the lead during
the countdown does not change it.

**Rank 1 in this tournament** (Peter, 2026-12-17 after the build; the option was called *Strongest in this
tournament*): follows only the games of the entrant at place 1 of the standings at each switch (the first listed when
place 1 is shared; before any counted game the best on the site), a fresh game first, an older one after 2 s; while
rank 1 does not play, it waits. The "strongest game being played" rule above applies to the site follow only.

**Rank 1 in this tournament** ends with the tournament, like every tournament follow ("The tournament has ended,
and with it your follow."). It goes to a replacement game (F06) like "any".

**Strongest on the site** never ends by itself: when no ranked setup plays, it waits ("No ranked engine plays right
now. You are following the strongest engine on the site into its next game as soon as one starts…") until one plays
or the tab unfollows. It goes only into games of tournaments the viewer may see (public, or ones it is allowed to
watch), rated or not: the ranking ranks the setup, not the game.

### Choosing it

- **Game page and tournament's page:** the follow dropdown gets two options after *Any running*: *Strongest in this
  tournament* and *Strongest on the site*. The second names the variant when it is not standard chess: *Strongest on
  the site (Chess960)*. Greyed out as today when nothing could fit: the tournament option when no game is left, the
  site option never.
- **Before the start** the tournament's page keeps "next" as its default (ADR 0025); the new targets are chosen by
  hand.

### Dialogs

The dialogs are those of today (game end, going with countdown, stopped, leave guard), with the target's own lines:

| Target | Waiting | Going (card shows the game as today) | Stopped |
|---|---|---|---|
| Rank 1 in this tournament | "You are following rank 1 of this tournament into its next game as soon as it starts…" | rank 1 ringed | "The tournament has ended, and with it your follow." |
| Strongest on the site | "You are following the strongest engine on the site into its next game as soon as it starts…" | the card shows each side's rank, e.g. "#3 on the site", the stronger side ringed | never stops by itself |

For the site follow the next game may be in another tournament; the going dialog then names that tournament above
the card ("In *Friday Blitz 12*"), and the countdown uses that tournament's wait (`followWaitSeconds`, less 5 s, at
least 10 s).

### Where the follow is kept

- *Strongest in this tournament* is kept like every tournament follow, in the tab's session storage under the
  tournament.
- *Strongest on the site* is kept in the tab's session storage once for the site (`bestnode.follow.site`), so that
  it carries over into the game pages of other tournaments. While it is set, a tournament's own follow of that tab
  is not; choosing a tournament target ends the site follow and the other way round.

### Server

- **Targets.** `PUT /api/follows/{viewer}` accepts two more targets: `strongest` (the tournament's) and
  `site:<variant>` (`standard` or `chess960`, the variants with a ranking). For `site:` the request's `tournament` is the tournament of
  the game on screen (or of the tournament's page) at the time it was chosen.
- **Start gate.** A viewer that has not named a game yet is expected by a game that fits its target as the page
  would choose it: for `strongest` a fresh game of the tournament that is the strongest of the fresh games by the
  rule above; for `site:<variant>` a fresh game of a visible tournament of the variant that is the strongest of the
  fresh games of the site. Once it names `to`, only that game waits for it, as today. The wait is that game's
  tournament's.
- **Stream for the site.** `GET /api/live/strongest?variant=<variant>&viewer=<viewer>` (SSE) sends, whenever it
  changes (at most once a second, the live boards' backpressure rule, ADR 0040), the running games of the variant
  that the viewer may see, strongest first: game id, tournament id and name, round/board/game, start time, and per
  side the setup id, shown name, place on the site (or `null`) and whether provisional. The page opens it only
  while it follows the site, and counts it as one of its streams (it is there while it is open, ADR 0025).
- **Ranks.** The stream and the gate read the last computed ranking (`RankingsLifecycle`, every minute); a setup
  that enters the ranking counts from its next computation.

## Acceptance criteria

1. On a game page of a running tournament, the dropdown offers *Rank 1 in this tournament* and *Strongest on the
   site*; on the tournament's page too. No other page offers them.
2. With *Rank 1 in this tournament*, when the game on screen ends and the leader of the standings starts a game,
   the page goes to that game with the going dialog and countdown, and that game waits for the page.
3. When the leader does not play, the page waits (Peter, 2026-12-17; also while rank 1 has no game left and others
   are still played, since rank 1 may change when they end); a game of rank 1 that was already being played is taken
   after 2 s.
4. A shared place 1 is the entrant listed first in the standings. (Site: two games with the same stronger side's
   place are ordered by the weaker side, then the earlier start.)
5. Before any game is counted, the order is the site ranking of the entries (unranked last).
6. A change of the lead during the countdown does not change the game the page goes to.
7. *Strongest in this tournament* ends with the stopped dialog when the tournament ends.
8. With *Strongest on the site*, the page goes to the strongest game being played of the variant in any tournament
   the viewer may see, also in another tournament, naming that tournament in the dialog and counting down that
   tournament's wait.
9. A private tournament the viewer may not see is never chosen, and its games never wait for that viewer.
10. With no ranked setup playing, the site follow waits with its waiting text and goes on once one starts; it does
    not end when a tournament ends.
11. The site follow survives opening a game of another tournament and a reload of the tab; choosing a tournament
    target ends it and the other way round.
12. `PUT /api/follows/{viewer}` accepts `strongest` and `site:<variant>` and refuses any other variant with 400.
13. `GET /api/live/strongest` sends the visible running games of the variant strongest first, at most once a second,
    and holds the viewer there while open.
14. The start gate holds a fresh game for an undecided viewer only when it is the one the page would choose, at
    most the tournament's wait.
15. Unit tests in the page (`follow.test.ts`) cover the order of games and the choice for both targets, including
    ties, settle time and an empty field; server tests cover the gate, the stream's order and visibility.
16. All architecture rules hold; no test is disabled; the UI uses only existing palette names.

## Decisions

- **Strongest by place, not by Elo estimate.** The standings' place is what everyone reads as "who leads"; the
  Elo estimate of F18 is shown but is noisy early in a tournament. On the site the ranking already is an Elo, so its
  place is used there.
- **In a tournament strictly rank 1** (Peter, 2026-12-17, after the build; replaces the next point there). On the
  site the next point stands.
- **"Strongest who plays", not "only the leader".** A follow of only the leader would wait whenever the leader sits
  out a round (byes, Swiss, parallel limits) or plays while the page is still on another game; taking the strongest
  game being played always shows something, and the leader's game wins whenever there is one to take.
- **The server chooses for the site, the page for the tournament** (ADR 0065). The page already has the
  tournament's stream with the standings and chooses every other tournament target itself; it has no view of all
  tournaments, so the server sends a small ordered list for the site follow instead of the page opening every
  tournament's stream.
- **A switch only at the end of the game on screen**, as with every follow: following is for watching games, not
  for jumping when a score changes elsewhere.
- **Setup, not user.** The rankings rank setups (F46); a user's best setup is a setup, so "strongest engine" is the
  best setup.

## Open questions

None. Answered by Peter on 2026-12-17: strongest by place (standings in a tournament, ranking on the site); on the
site the strongest engine that plays, in a tournament strictly rank 1 (changed after the build); before the first counted game the site ranking of the
entries; provisional setups count after the listed ones; offered only on the game page and the tournament's page.
