# F51: Monthly, seasonal and yearly rankings

- **Status:** draft
- **Repositories:** server only. The protocol and the client do not change.
- **Builds on:** F18 part 2 (rankings, `RankingsLifecycle`, `Rankings`), F46 (setups by fixed features, all rated
  games), F42 (closed accounts), the rankings page of server PR 148 (interval chart, places gained in 7 days).
- **Decision record:** [ADR 0066](../../decisions/0066-rankings-per-period.md), which adds to
  [ADR 0030](../../decisions/0030-elo-estimates.md) and [ADR 0062](../../decisions/0062-setups-by-fixed-features.md).

## Goal

Today there is one ranking per variant, over all rated games since the start (F46). A setup that joins late has to
catch up with everyone who played before it, and a new user is hardly seen. Afterwards (Peter, 2026-12-17) the
rankings page has, next to the all-time ranking, a **monthly**, a **seasonal** and a **yearly** ranking. Each is the
same fit, over only the rated games that ended in that month, season or year, so every setup starts each period from
zero. Finished periods stay visible with their final places and winners, such as "Winner December 2026", so that a
newcomer who wins a month stays seen.

## Scope

In:

- Three period kinds besides all time: month, season, year; per variant, for setups and for users.
- The current period of each kind, computed with the all-time ranking.
- Finished periods frozen and kept: final places of setups and users.
- The rankings page: a choice of period, stepping to earlier periods, a hall of fame of past winners.
- The setup page: the setup's places in the current periods and its podium places in finished ones.
- Backfill: the periods since the first rated game are computed once, from the games already played.

Not in:

- **Weekly.** Too few games per setup in a week; Peter dropped it (2026-12-17). The period kinds are built so that
  another one can be added later.
- Rankings per hardware class (F37): when F37 is built, its classes apply to every period alike.
- Anything that reads the rankings elsewhere: Swiss seeding (F36) and following the strongest engine on the site
  (F49) keep using the all-time ranking.
- Notifications or mails to winners.
- Places gained or lost in 7 days (▲▼) for periods; that column stays an all-time thing.

## Behaviour

### Periods

| Kind | Period | Key | Shown as |
|---|---|---|---|
| all time | every rated game | — | All time |
| month | a calendar month | `2026-12` | December 2026 |
| season | three months, see below | `2026-winter` | Winter 2026/27 |
| year | a calendar year | `2026` | 2026 |

Seasons are the **meteorological seasons**: spring March to May, summer June to August, autumn September to
November, winter December to February. A winter is keyed by the year in which it starts: `2026-winter` is December
2026 to February 2027 and is shown as "Winter 2026/27". (Open question 1.)

Periods begin and end at midnight **UTC**, as the daily snapshots already do. (Open question 2.)

A game belongs to the period in which it **ended**, whenever its tournament started. A tournament that runs across
the end of a month therefore counts in two months.

### The ranking of a period

- The same fit as all time (ADR 0030, ADR 0062): Ordo's model, one virtual draw per setup, game pairs as units, only
  the largest group of setups connected by games is rated. It runs only over the counted games of rated tournaments of
  the variant that ended in the period. A game pair split by the period's end counts as two single games.
- Setups are the setups of F46, the same ids as all time.
- A setup is **listed** from 20 counted games in the period and **provisional** below, as all time. (Open
  question 3.)
- Users are ranked by their best setup in the period, as all time; users with only provisional setups are listed
  muted after them.
- Ratings are relative to the mean of the period's listed setups, so they are only comparable within one period.

### Current and finished periods

- The **current** period of each kind is computed in the same run as all time: once a minute at most, when a rated
  game has ended or the day has changed. So per variant the run fits four rankings instead of one.
- A period is **finished** at its end. The first run after the end computes it one last time and stores its final
  places (setups and users, with Elo, interval, games, score, provisional, connected) as **frozen**. The setup's
  shown name, version and features are stored with it, so the final table does not change when an engine is renamed.
- A frozen period does not change again: not when a tournament is deleted later, nor when an account is closed. A
  closed account's rows show its tombstone username, as past games do (F42). (Open question 6.)
- If the server was down at a period's end, the first run after it freezes every period that ended meanwhile, each
  from its own games.
- The **winner** of a period is place 1 among its listed setups, and among its listed users. A period without a
  listed setup has no winner; its provisional rows are still kept.

### Backfill

When the feature is first deployed, the server computes and freezes every finished period since the first rated
game, and the current ones, before it serves the new API. With the games so far that is December 2026 at most, but it
works for any history.

### API

- `GET /api/rankings/{variant}` keeps its meaning: all time. New query parameters:
  - `period`: `all` (default), `month`, `season` or `year`;
  - `at`: the period's key, such as `2026-11`; without it the current period of that kind.
- `RankingView` gains `period`: `{kind, key, from, to, final}` (`from` inclusive, `to` exclusive, both instants;
  `final` true for a frozen period), and `null` for all time. For a period, `weekAgo` is empty.
  `computedAt` is, for a frozen period, when it was frozen.
- A key of a period that has not begun, or before the first rated game, answers 404. A key that is not a valid key
  answers 400.
- `GET /api/rankings/{variant}/periods?kind=month|season|year`: the finished periods of that kind, newest first,
  each with key, `from`, `to`, the listed setups' and users' counts, and its podium: places 1 to 3 of setups and the
  winning user, as `SetupRow` and `UserRow`. Paged like the tournaments list (server PR 184).
- `SetupView` gains:
  - `current`: the setup's place, Elo and games in each current period it played in;
  - `podiums`: every finished period in which it placed 1 to 3 among listed setups, newest first, with kind, key,
    place, Elo and games.
- The setup pages of all time stay as they are; a setup page has no period parameter.

### Pages

- The rankings page gets a second choice next to the variant: **All time · Month · Season · Year**, as links like
  the variant choice. The page opens on All time, as today. (Open question 4.)
- URLs: `/rankings/{variant}/{month|season|year}[/{key}][/users]`, for example `/rankings/standard/month`,
  `/rankings/standard/month/2026-11/users`. Today's URLs keep their meaning (all time).
- For a period the heading line reads, for the current one, "December 2026 · running · ends in 14 days · computed
  …", for a finished one "November 2026 · final". Arrows before and after the period name step to the previous and
  next period of the same kind; there is no step after the current period or before the first one.
- A finished period shows its winner above the list: the setup's name and features, its user, its Elo and games,
  with the label "Winner November 2026", and the users' winner beside it. The rest of the page is the same list and
  interval chart as all time, without the ▲▼ column.
- A current period that has no listed setup yet shows its provisional rows and the line "No setup has 20 games this
  month yet", plus the winner of the previous period of that kind.
- **Hall of fame**: under the list of a period kind, a card with the winners of its finished periods, newest first:
  period, winning setup (linked), its user, Elo, games; and the winning user. Paged.
- The **setup page** gets a card *Periods*: its place in the current month, season and year where it played, and
  its podium places in finished periods ("1st December 2026", "2nd Winter 2026/27"), each linked to that period's
  ranking. Places 1 to 3 use the existing `PlaceNumber` of the standings.
- In the rankings list, a setup with podium places in finished periods shows a small count of its wins next to its
  name (title: "Won December 2026, 2026"). (Open question 5.)
- Only existing named palette colours.
- New texts are written as translation keys with English and German entries once F48 is built; until then in English
  like the rest of the page.

### Storage

- A table of frozen periods: variant, kind, key, `from`, `to`, frozen at.
- A table of their rows: the frozen period, setup or user, place, setup id, user, shown name, version, features, Elo,
  interval, games, score, provisional, connected.
- Current periods are not stored; they live in memory with the all-time ranking, as today, and are recomputed after a
  restart.
- No daily snapshots per period: a period's history is its final table.

## Acceptance criteria

1. A rated game that ended on 2026-12-31 23:59 UTC counts in December 2026, Winter 2026/27 and 2026; one that ended
   on 2027-01-01 00:01 UTC counts in January 2027, Winter 2026/27 and 2027. Both count in all time.
2. The ranking of a period is the all-time fit over only that period's games: for a set of games that all lie in one
   month, the month's ranking equals the all-time ranking of the same games.
3. A setup with 25 games in all, 12 of them in the current month, is listed in all time and provisional in the
   month.
4. After the end of a month, the next run freezes it; its final table is served with `final: true` and does not
   change when later games are played, a tournament is deleted or an account is closed.
5. After a server downtime across a month's end, the first run freezes the month that ended from its own games.
6. On first deployment every finished period since the first rated game is frozen and the current ones are computed.
7. `GET /api/rankings/{variant}?period=month&at=2026-11` returns November 2026; without `at` the current month;
   without `period` all time as before; a future key answers 404, an invalid one 400.
8. `GET /api/rankings/{variant}/periods?kind=month` lists finished months newest first with their podiums.
9. The setup page lists the setup's places in the current periods and its podium places in finished periods.
10. The rankings page switches between All time, Month, Season and Year, steps between periods, shows the winner of a
    finished period, the hall of fame, and the URLs of the Pages section; today's URLs still show all time.
11. Swiss seeding (F36) and following the strongest on the site (F49) still read the all-time ranking.
12. The run that computes the rankings stays well under its 50-second limit with four fits per variant (measured in
    a test with 20 000 games).

## Decisions

- **A fit per period, not a slice of the all-time ratings.** Everyone starts each period from zero, which is the
  point: a newcomer can win a month. ADR 0066.
- **By the game's end.** Simple and unambiguous; a tournament across a month's end counts in both months.
- **Frozen at the end.** A winner stays a winner; later deletions do not rewrite history.
- **No weekly.** Too thin (Peter, 2026-12-17).
- **Seeding and follow stay on all time.** A period ranking early in its period is too thin to seed or follow by.

## Open questions

1. **Seasons.** Meteorological seasons (winter December to February, shown "Winter 2026/27"), or calendar quarters
   (Q1 to Q4, which fit into a year)? Recommendation: meteorological seasons; they are what "season" means, and the
   winter crossing the year is a small oddity.
2. **When a period ends.** At midnight UTC (01:00 in Zurich in winter, 02:00 in summer), as the daily snapshots, or
   at midnight in a site time zone set on *Site settings*? Recommendation: UTC; one clock for every user, no setting.
3. **Games to be listed.** 20 counted games in every period, as all time, or fewer for a month (for example 10)?
   Recommendation: 20 everywhere. One round robin of 11 engines gives 20 games, and fewer make the intervals too wide
   to call a winner.
4. **First view and name.** The page opens on All time, or on the current month (which shows newcomers first)? And
   is the all-time tab called "All time" or "Forever"? Recommendation: open on All time, named "All time".
5. **Trophies in the list.** Show a setup's count of period wins next to its name in every ranking list, or only on
   its setup page? Recommendation: in the lists too; it makes winners visible, which is the aim.
6. **Frozen means frozen.** A finished period never changes, even when an admin deletes a tournament of it later or
   an account is closed (its rows then show the tombstone name)? Recommendation: yes.
