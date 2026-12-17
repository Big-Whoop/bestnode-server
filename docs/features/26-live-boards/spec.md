# F26: Live boards

- **Status:** built
- **Repositories:** server (the client is not touched)
- **Builds on:** F03 (live spectating, game page), F04 (tournaments page), F05 (visibility), F14 (Chess960), F17
  (cycles), F18 (Elo estimates), F19 (openings), F20 (machine load), F23 (display names), F24 (paused games), ADR 0017
  (arrows), ADR 0024/0036 (palette), ADR 0025 (follow).
- **Decision record:** [ADR 0040](../../decisions/0040-live-boards-over-one-board-stream.md).

## Goal

A spectator sees many running games at once, as small boards in a grid, on the games page, the tournaments page and
a tournament's page (Peter, 2026-12-14). Each board is a reduced version of the game page's board: the two clocks, the
two names and at most three arrows. The viewer chooses how many boards fill the window, up to 5 × 3 (first 4 × 3 or 3 × 4), filters
and sorts the games by everything BestNode knows about them, and opens a game with a click.

As many boards are shown as the filter yields or the window holds, whichever is fewer; the rest are a page away.

## Scope

In:

- A widget **Live games** (on a tournament's page: **Running games**) on three pages: the games page (`/`), the
  tournaments page (`/tournaments`) and a tournament's page (`/tournaments/{id}`).
- Mini boards in a grid of up to 5 columns and 3 rows, so at most 15 boards (Peter 2026-12-17; first up to 4 × 3 or
  3 × 4), as large as the window allows.
- Filters and sort keys over the values listed under "Filters" and "Sort".
- Paging when more games match than the grid holds; full screen.
- The viewer's choices kept in the browser.
- One new SSE stream on the server that carries a compact view of every running game the viewer may see (ADR 0040).
- Desktop first (from 1280 px wide, as the rest of the site). A phone gets a basic version.

Not in:

- Finished games in the grid. The widget is for running games; a game that ends stays on its board for 10 s with its
  result, then makes room. Finished games stay in the lists below.
- Following from the widget. Follow (ADR 0025) stays on the game page and the tournament page's follow dropdown. The
  board stream has no viewer id, so a game never waits for a viewer of the widget.
- Settings kept on the account. They stay in the browser until the planned user preferences feature, which may take
  them over.
- Filters on a phone, rotating pages by themselves ("TV mode"), sounds, more than three arrows, the expected reply
  arrow, the cp graph and engine lines on a mini board.

## Behaviour

### Where the widget is

| Page | Position | Games | Shown when |
|---|---|---|---|
| Games (`/`) | below the "Running" games list, above "Finished" | every running game the viewer may see | a game runs that the viewer may see |
| Tournaments | below the "Running" tournaments, above "Open for entries" | the same as on the games page | the same |
| Tournament | below the tournament's header card, above the standings | the games of this tournament | the tournament runs |

- The widget takes the height it would have right below the site's header (`100dvh` minus the header and its own
  header line), wherever it sits on the page, so its rows fit the window and its size does not change when the lists
  above it grow or shrink. Its header has a fold button (˄/˅) that folds it to its
  header line; folded or not is kept (see "Kept in the browser").
- Every page uses the game page's width (`max-w-[2400px]`), so that wide windows get large boards (Peter
  2026-12-14; before, only the games and tournaments pages widened, and only while the widget showed).
- When no running game matches the filter, the widget says "No running game matches the filter." with a **Reset
  filter** button, and keeps its header so the filter can be changed.

### The grid

- The **grid button** in the header (an icon and `4 × 1`) opens a picker of 5 × 3 cells. Hovering shows `c × r = n`,
  a click sets columns × rows; every cell can be chosen, so up to 5 columns, 3 rows and 15 boards (Peter 2026-12-17;
  first a 4 × 4 picker with columns × rows ≤ 12). Screenshot 05 shows the old picker.
- Every board is square and as large as both the width and the height of the widget allow for the chosen columns and
  rows. The grid is centred. The size depends only on the grid and the window, not on how many games there are: with
  fewer games than cells, the empty cells stay empty and empty rows at the end collapse, so the boards do not jump in
  size as games end.
- Default: 4 × 1 on every page (Peter 2026-12-14; first 4 × 3, and 3 × 2 on a tournament's page). Settings kept
  before that change keep everything but their grid.
- **Paging**: `‹ 1 / 3 ›` in the header when more games match than the grid holds. A page keeps its number when the
  games change; when it no longer exists, the last page is shown. `PageUp` and `PageDown` turn pages while the pointer
  is over the widget.
- **Full screen** (`⤢`): the widget takes the screen (Fullscreen API), the grid fills it with the same columns and
  rows, `Esc` leaves.
- The header shows `12 of 31`: boards on this page and games that match.

### A mini board

Screenshots 01, 02, 06, 07. Everything in it reuses the game page's tokens and components; no colour is added.

- **Bars** above the board, side by side as on the game page (bestnode-game-page: "the bars are always side by side
  on desktop"): White's bar on the left with its name on the left and its clock on the right, Black's bar mirrored, so
  the clocks meet in the middle. Each bar is 1.75 rem high and has only the shown name (F23, cut with an ellipsis) and
  the clock (`formatClock`, ticking in the browser from the last `clocks` as on the game page). The side to move's bar
  has the game page's turn ring (`.player-bar[data-turn]`), its clock is running blue (`bg-info-strong`).
- **Eval bar** (Peter 2026-12-17), a thin horizontal bar between the engine bar(s) and the board: White's share
  grows from the left in White's bar colour, Black's from the right in Black's, with a tick at equality. It follows
  the side to move's best score (the board view's `eval`, from White's view) as a winning chance (Lichess's curve
  `1 / (1 + e^(−0.368 × pawns))`), so a mate fills it. Right after a move, until the new side to move reports, it keeps what it showed; half and half
  before the game's first score. After the end it shows the result (1-0 full White, ½ half), dimmed.
  Only the existing bar tokens are used.
  The game page has the same bar (`EvalBar`, 0.5 rem high) between the players' bars and the board (Peter
  2026-12-17): the side to move's best score at the shown position, else the last score before it; the result at the
  end of a finished game.
- **Board**: chessground, view only, no coordinates, the last move marked, White at the bottom, pieces animated. A
  Chess960 position is shown as any other.
- **Arrows**: at most three, the side to move's lines of rank 1 to 3 with the game page's kinds, weights and colours
  (`arrows.ts`, ADR 0017: best green, good blue, bad faint red). No reply arrow. No arrows while the side to move has
  sent no analysis yet, nor after the end.
- **Caption**, one tiny muted line under the board: on the left `960` (as in the games list) for Chess960, the
  tournament's name unless the widget is on a tournament's page, and the round (`4.1.2`, with the cycle as in F17); on
  the right, in bold, the value the boards are sorted by (`+0.45`, `00:09.8`, `move 52`, `Elo 98`, `×4`), nothing for
  the default order. A game that waits for a client shows `waiting for White` in the warning colour instead; a paused
  game (F24) `paused`, muted.
- **End**: the board is dimmed to half its opacity and a small card in its middle says the result and its reason
  (`0-1` / `White ran out of time`), for 10 s; then the board makes room (see "Order").
- **Hover**: a tooltip with both full names, user and client, the tournament, round and opening. The board is a link
  to `/games/{id}`: a click opens the game page, Ctrl/Cmd-click or a middle click opens a new tab. While the tab follows
  (ADR 0025), a click asks first, with the follow's existing confirm dialog (bestnode-follow).

An alternative with Black's bar above and White's below the board (screenshot 03) was considered and not taken.

### Filters

**Filter** in the header opens a panel under it (screenshot 04); each active filter is also a chip in the header with
an `×` that removes it, and the button shows how many are active. Filters combine with AND; several values of one
filter with OR. The choices of a list come from the running games in the widget's scope.

| Filter | Input | Matches a game when |
|---|---|---|
| Tournament | chips (not on a tournament's page) | its tournament is one of them |
| Round / cycle | text, `4` or `4.2` | its round starts with it, part by part |
| Engine | chips of shown names | either side is one of them |
| User | list | either side's client belongs to the user |
| Machine (client) | list | either side plays on that client |
| Variant | Any / Standard / 960 | its variant is the one chosen |
| Opening / book | text | its opening's name or book's name contains it, case ignored |
| Time control | list | its time control is the one chosen |
| Eval | from, to, in pawns, White's view | the side to move's best score is in the range (mate counts as ±∞; no score yet does not match a range) |
| Move | from, to | its move number is in the range |
| Time left | under n s | the side to move has less than n s |
| Elo | at least n | both sides' current estimate in their tournament (F18) is at least n |
| Machine load | at least n | either side's machine runs at least n engines now (F20) |
| Status | Playing, Waiting for a client, Paused | its state is one of the checked |

**Reset** clears every filter.

### Sort

A list in the header, plus a ⇅ button that reverses it:

| Sort | Order |
|---|---|
| Tournament, round, board (default) | tournament start, then round, encounter and game as in the rounds list |
| Newest first | start time of the game, newest first |
| Least time left | time left of the side to move, least first |
| Most decided | absolute best score, largest first (mates first) |
| Most balanced | absolute best score, smallest first |
| Most moves | move number, highest first |
| Strongest pairing | mean of the two Elo estimates, highest first; games without both estimates last |
| Closest pairing | difference of the two Elo estimates, smallest first |
| Highest machine load | the larger load of the two sides, highest first |

Ties keep the default order.

### Order and room

- The order **settles every 10 s**: the boards are sorted when the viewer changes the sort or a filter, and then
  again every 10 s, not on every update, so that boards do not jump while the viewer looks at them. A new game takes
  the first empty place until the next sort; a game that no longer matches a filter leaves at the next sort.
- A game that **ends** keeps its place with its result for 10 s, then leaves at the next sort.
- **Hold** (a switch beside the sort, off by default; Peter 2026-12-15): the order no longer settles. A game keeps its
  board until it has ended and left, or no longer matches the filter; the freed board goes to the first waiting game
  in sort order, so the other boards never move. The boards held are those of the pages up to the one shown; the games
  after them wait in sort order. Changing the sort or a filter sorts again; turning Hold on keeps the order on screen.

### Phone (under 1024 px)

Basic only (screenshot 08): one column, as many rows as fit (at most 3), the sort list and paging in the header; no
filter panel, no grid picker, no full screen. On a tournament's page the widget shows that tournament's games as on
desktop.

### Kept in the browser

In `localStorage`, one key per page kind: `bestnode.boards.v2.games`, `bestnode.boards.v2.tournaments` and
`bestnode.boards.v2.tournament` (one for every tournament's page, which does not keep a tournament filter). While a
`v2` key is missing, the settings under the first keys (`bestnode.boards.<kind>`) are taken over without their grid. Each holds
`{ cols, rows, sort, reversed, filters, folded, hold }`. A value that is no longer valid (an unknown sort, a grid beyond the
limits) falls back to the default. The page number is not kept.

### The board stream (server)

`GET /api/boards/events`, `text/event-stream`, with the optional parameter `tournament` (a tournament's id), which
limits it to that tournament. It shows only the games of tournaments the viewer may see (F05), as `GET /api/games`
does; a `tournament` the viewer may not see answers 404. It takes no viewer id, so it never holds a game's start
(ADR 0025).

| Event | Data | When |
|---|---|---|
| `snapshot` | `{ boards: BoardView[] }` | first, every running game in scope |
| `board` | `BoardView` | a game in scope started or changed |
| `removed` | `{ id }` | a game left the server's live games (`bestnode.live.finished-retention` after its end) |

A heartbeat comment every `bestnode.live.heartbeat`, as on the game stream.

`BoardView`:

| Field | Type | Meaning |
|---|---|---|
| `id` | UUID | the game |
| `tournamentId`, `tournament` | UUID, string | its tournament and the tournament's name |
| `round` | string | as in the game header (`4.1.2`) |
| `variant` | `standard` / `chess960` | |
| `opening` | `{ book, number, name }` or null | as in the game header (F19), without its moves |
| `timeControl` | `{ initialMs, incrementMs }` | |
| `startedAt` | instant | |
| `white`, `black` | `BoardSide` | the two sides |
| `fen` | string | the position now |
| `lastMove` | UCI move or null | |
| `moves` | int | half-moves played |
| `clocks` | `Clocks` | as on the game stream: `whiteMs`, `blackMs`, `running` |
| `lines` | up to 3 `{ rank, move, score }` | the side to move's lines of rank 1 to 3: the first move of each PV and its score |
| `eval` | `Score` or null | the side to move's best score, from White's view |
| `state` | `playing` / `waiting` / `paused` / `ended` | waiting: a side's client is away (F12); paused: held by an admin pause (F24; until F24 is built, never) |
| `end` | `{ result, termination, reason }` or null | once it ended |

`BoardSide`: `client`, `engine`, `idName`, `displayName` (as `Competitor`), `elo` and `eloError` (the side's estimate in
its tournament now, F18, or null), `load` (engines its machine runs now, F20, or null).

**Rate.** A move, a clock change, a change of state and the end go out at once. Analysis changes the `lines` and
`eval`; per game at most one `board` event for them goes out per `bestnode.live.board-interval` (default `1s`), with
the newest analysis. A changed Elo estimate (a result in the tournament) sends a `board` for each running game of that
tournament.

**Back pressure.** Each subscriber keeps at most one pending `board` per game, the newest, inside its own
subscription: a slow viewer gets the newest state of every game instead of a growing queue, and never loses a game.
`removed` and `snapshot` are never dropped.

**Inside.** `live.Boards` keeps the `BoardView` of every running game, fed by `LiveGames` with each applied
`GameEvent` and by the tournament's standings, and a shared stream of changes. It is the only new part; the game
stream and its events stay as they are.

Size: a `BoardView` is about 0.6 kB as JSON. 50 running games with analysis every second make about 30 kB/s per
viewer of the games page; a tournament's page only its own games.

## Acceptance criteria

1. On the games page and the tournaments page, the widget shows every running game the viewer may see, and none of a
   tournament they may not see; on a tournament's page only that tournament's running games. Without a running game in
   scope it is not shown.
2. The grid picker allows exactly the grids with at most 5 columns and 3 rows; 5 × 3 can be chosen, 3 × 4 cannot
   (Peter 2026-12-17; first at most 4 columns, 4 rows and 12 boards).
3. At 1280 × 960, 1920 × 1080 and 1080 × 1920, every row of boards of each allowed grid fits the widget without
   scrolling, every board is square, and the board size does not change when games end or start.
4. With more matching games than cells, paging shows the rest; the header says `n of m`.
5. A mini board shows both names and clocks with the side to move's clock running blue and its bar ringed, the
   position with the last move, and at most three arrows in the game page's colours; no reply arrow, no coordinates.
   Between the bars and the board an eval bar shows White's winning chance from the side to move's best score.
6. A move, a clock and an end appear on the mini board within 0.5 s of the game page's; analysis at most once a
   second per board.
7. Each filter of the table selects exactly the games its rule describes (unit tests per filter, and combined).
8. Each sort orders the games as its rule says, with ties in the default order, and ⇅ reverses it (unit tests).
9. The order changes only when the viewer changes sort or filter, or every 10 s; a finished game stays 10 s with its
   result and then leaves.
10. A click opens `/games/{id}`; Ctrl/Cmd-click opens a new tab; while following, the follow's confirm dialog asks
    first.
11. Grid, sort, reverse, filters and fold are restored after a reload, per page kind; invalid stored values fall back
    to the defaults.
12. `GET /api/boards/events` sends a `snapshot`, then `board` and `removed` as specified, with a heartbeat; it
    answers 404 for a tournament the viewer may not see; it never registers a follower.
13. With analysis every 100 ms from each engine, a subscriber gets at most one `board` per game per
    `board-interval` for analysis, and a subscriber that does not read keeps at most one pending `board` per game.
14. Under 1024 px the widget has one column, sort and paging only.
15. Only existing named palette colours are used; `palette.test.ts` passes unchanged.
16. The ArchUnit rules pass; no test is disabled.

## Decisions

- **One board stream for the widget, not one game stream per board** (ADR 0040). Twelve game streams would exceed the
  browser's six connections per origin over HTTP/1.1 (a local server, a proxy without HTTP/2), would send every
  MultiPV line, ponder and move list for boards that show three arrows, and could not sort or filter by values of the
  games that are not shown.
- **Filtering and sorting in the browser.** The board stream carries every running game in scope (or a tournament's),
  so sort and filter answer at once and need no request; only the scope `tournament` is on the server.
- **Analysis throttled to one update per second per board**; moves, clocks and the end at once.
- **The order settles every 10 s**, a finished game stays 10 s with its result: a grid that reshuffles on every eval
  change cannot be watched.
- **The board size follows the grid and the window, not the number of games.**
- **Settings in `localStorage` per page kind**, until a user preferences feature.
- **No new colour.** Bars, clocks, ring, arrows, warnings and the end card use the existing tokens.

## Open questions

None. Peter took every recommendation (2026-12-14):

1. Bars side by side above the board, as on the game page (screenshots 01, 02); the stacked alternative (03) is not
   built.
2. One tiny muted caption line under each board with round, tournament and the sort value.
3. With fewer games than cells the board size stays; empty rows collapse.
4. A finished game stays 10 s; the order settles every 10 s.
5. Default grids 4 × 3 on the games and tournaments pages, 3 × 2 on a tournament's page. Superseded 2026-12-14:
   4 × 1 everywhere.
6. Settings in the browser, per page kind.
7. No TV mode now.
8. The games and tournaments pages widen to the game page's width while the widget is there. Superseded
   2026-12-14: every page uses that width.

## Screenshots

From a prototype with mock data (`/mnt/project-files/bestnode/f26/prototype-live-boards.patch`), in the real palette.

| # | Screenshot | Shows |
|---|---|---|
| 01 | [games-4x3-dark](screenshots/01-games-4x3-dark.png) | games page, 4 × 3, sorted by time left, two tournament chips, a finished game |
| 02 | [games-4x3-light](screenshots/02-games-4x3-light.png) | the same, light theme |
| 03 | [alternative-stacked-bars-light](screenshots/03-alternative-stacked-bars-light.png) | the alternative not taken: bars above and below |
| 04 | [filter-panel-dark](screenshots/04-filter-panel-dark.png) | filter panel open, sorted by most decided, 4 × 2 at 1440 × 960 |
| 05 | [grid-picker-light](screenshots/05-grid-picker-light.png) | grid picker on the tournaments page, 1280 × 960 |
| 06 | [tournament-3x2-dark](screenshots/06-tournament-3x2-dark.png) | a tournament's page, 3 × 2, 1280 × 960 |
| 07 | [portrait-3x4-dark](screenshots/07-portrait-3x4-dark.png) | 3 × 4 on an upright screen, sorted by strongest pairing |
| 08 | [phone-light](screenshots/08-phone-light.png) | phone, basic |
