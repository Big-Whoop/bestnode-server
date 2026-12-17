# F26: Verification

- **Pull requests:** server #85
- **Built by:** Claude (project thread, requested by Peter)
- **Reviewed by:** a second Claude agent (review on the pull request)

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Every running game the viewer may see on the games and tournaments pages, only the tournament's on its page, hidden without a game in scope | `BoardsTests#showsOnlyTheGamesOfTheTournamentAndThoseTheSpectatorMaySee`, `BoardsControllerTests#streamsTheRunningGamesAsBoards`; local run with two tournaments: 9 boards on the games page, 6 on Sunday Blitz's page (screenshots `built-01`, `built-05`); `LiveBoards` returns nothing once the snapshot has no board | pass |
| 2 | Exactly the grids with at most 5 columns and 3 rows (15 boards), so not 3 × 4 (changed 2026-12-17, first at most 4 columns, 4 rows and 12 boards) | `boards.test.ts` "allows at most 5 columns and 3 rows, so 15 boards" (15 grids); the picker is 5 × 3 cells (`grid-5x3` picker check) | pass |
| 3 | Every row of every allowed grid fits without scrolling at 1280 × 960, 1920 × 1080, 1080 × 1920; boards square; size independent of the number of games | Playwright check against the local server, all 15 grids × 3 windows: lowest tile above the window's bottom, every board square, 45 of 45 pass; the size is computed from grid and room only. Re-run 2026-12-17 for the 5 × 3 grids (1 to 5 columns × 1 to 3 rows × 3 windows) against a mocked board stream of 17 games: 45 of 45 pass; at 1080 × 1920 with 5 × 3 the boards are about 190 px and the bars stack | pass |
| 4 | Paging shows the rest; header says `n of m` | local run: 3 × 2 with 9 games shows `6 of 9` and ‹ 1/2 ›; phone shows 2 per page, 1/5 (`built-07`) | pass |
| 5 | Names, clocks (side to move blue, bar ringed), position with last move, ≤ 3 arrows in the game page's colours, no reply arrow, no coordinates | screenshots `built-01` to `built-08`; arrows through `arrows()` with `reply: false` and lines of rank ≤ 3, `coordinates: false` | pass |
| 6 | Move, clock and end within 0.5 s of the game page's; analysis at most once a second | moves, clocks and ends are not throttled (`BoardsTests#sendsASnapshotThenEveryChangeAndTheRemovalAfterTheRetention`), analysis sampled per game (`#sendsAnalysisAtMostOncePerIntervalAndTheNewest`); side by side with a game page in the local run | pass |
| 7 | Each filter selects exactly what its rule says, also combined | `boards.test.ts` "filters" (7 tests) | pass |
| 8 | Each sort, ties in the default order, ⇅ reverses | `boards.test.ts` "sorts" (5 tests) | pass |
| 9 | Order changes only on a change of sort or filter or every 10 s; a finished game stays 10 s with its result | `boards.test.ts` "the order on screen"; `BoardsTests` (removal after the retention); result card seen in `built-08` | pass |
| 10 | Click opens `/games/{id}`, Ctrl/Cmd-click a new tab, follow confirm first | tiles are `Link`s, which leave modified clicks to the browser and go through the leave guard | pass |
| 11 | Settings restored per page kind, invalid values fall back | `boards.test.ts` "kept settings" | pass |
| 12 | `snapshot`, `board`, `removed`, heartbeat; 404 for a hidden tournament; no follower | `BoardsTests` (`#sendsTheSnapshotFirstAndTheChangesWhileItIsTakenAfterIt` among them), `BoardsControllerTests#answersNotFoundForATournamentTheViewerMayNotSee`; the controller uses `LiveController.withHeartbeat` and does not touch `Followers` | pass |
| 13 | ≤ 1 analysis `board` per game per interval; a non-reading subscriber keeps at most one pending `board` per game | `BoardsTests#sendsAnalysisAtMostOncePerIntervalAndTheNewest`, `#keepsOnlyTheNewestViewOfAGameForASlowSpectator` (see deviations) | pass |
| 14 | Under 1024 px one column, sort and paging only | `built-07` (390 px) | pass |
| 15 | Only existing named palette colours; `palette.test.ts` unchanged | no colour added or changed; `palette.test.ts` passes untouched | pass |
| 16 | ArchUnit rules pass, no test disabled | `./gradlew build` green (run as a non-root user for embedded Postgres) | pass |

## Deviations from the spec

- **A slow spectator.** Each game's newest view is kept (`onBackpressureLatest`), but a view or two already in flight in
  the merge and in Netty's buffer reaches the spectator too before the newest. The test checks that a spectator who
  does not read receives at most three of 50 views and the last one is the newest.
- **Paused** comes from F24's `GameHeld` and `GameResumed`, which were merged while this was built: a held game's
  board says paused and its clocks stand (`BoardsTests#countsTheRunningClockDownInALaterViewAndStopsItWhileHeld`).
- **A finished game leaves 10 s after its end**, by the server's `removed`, not at the next settling of the order. The
  effect is the same within 10 s.
- **Small boards stack the bars.** Below 200 px a board's bars no longer have room for the names beside the clocks, so
  black's bar goes above the board and white's below (the spec's alternative, screenshot 03), only at that size. This
  happens with four rows in a window under about 1100 px high (`built-08`).
- **"Waiting for a client"** is the caption of a game whose seat is away, not "waiting for White/Black": the board
  view does not say which seat, and the bars show whose clock stands.
- **The open filter panel pushes the boards down** instead of shrinking them to the remaining height.
- `ARCHITECTURE.md` lists the board stream in "Live data".
- **Hold** (added 2026-12-15, Peter): `heldOrder` in `lib/boards.ts`, tested over several renders in
  `boards.test.ts` (a freed board goes to the first waiting game in sort order; a game that leaves the filter frees its
  board).

## Notes for later features

- A board view's clocks are counted down to the moment it is sent, because an analysis view goes out long after the
  move whose clocks it carries; the browser counts on from receipt.
- A user preferences feature can move the settings from `localStorage` (`bestnode.boards.<kind>`) to the account.
- Names are truncated in small tiles; the full names, owners, round and opening are in the tile's tooltip.
- Eval bar (2026-12-17): `boards.test.ts` "fills the eval bar by the winning chance, White from the left"; looked at
  5 × 3 in both themes with mocked scores from −#2 to #4 (`/mnt/project-files/bestnode/grid-5x3/eval-bar-*`), and the
  45 grid/window fit checks of criterion 3 pass again with the taller tile. Review found the bar fell back to half after
  every move (the server clears the analysis on a move) and on every ended game: it now keeps its last value until the
  new side to move reports and shows the result after the end ("shows the result on the eval bar of an ended game").
- Eval bar on the game page (2026-12-17): `gameState.test.ts` "follows the side to move, keeps the last score after a
  move and shows the result at the end", `score.test.ts` winShare; looked at 1600 × 1000 and a phone in the dark theme
  with a mocked game (`/mnt/project-files/bestnode/grid-5x3/game-eval-bar-*`): the page still does not scroll
  (`--board-chrome` grows by 1 rem).
