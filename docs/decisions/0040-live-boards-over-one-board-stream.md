# 0040: Live boards come over one throttled board stream, filtered and sorted in the browser

- **Status:** proposed (F26 spec)
- **Date:** 2026-12-14
- **Decided by:** Peter (F26 spec)

## Context

Peter wants a widget that shows up to 12 running games at once as small boards, filtered and sorted by everything
known about the games (2026-12-14). The game page gets each game over its own SSE stream (ADR 0006), with every MultiPV
line, the ponder line, the move list and clocks, up to ten analysis updates a second per engine.

One such stream per mini board would be wasteful and, over HTTP/1.1, impossible: a browser opens at most six
connections per origin, and a local server or a proxy without HTTP/2 serves HTTP/1.1. A sort by eval or time left also
needs those values for the games that are not on screen.

## Decision

- A new stream `GET /api/boards/events`, optionally limited to one tournament, carries a compact `BoardView` of every
  running game the viewer may see: position, last move, clocks, the side to move's three best first moves with their
  scores, the best score, state, and the values filters and sorts need (tournament, round, variant, opening, time
  control, sides with Elo estimate and machine load).
- Moves, clocks, state changes and ends go out at once; analysis at most once per `bestnode.live.board-interval`
  (default 1 s) per game. Each subscriber keeps at most the newest pending view per game.
- Filters and sorts run in the browser over the stream's views.
- The stream takes no viewer id: the widget never holds a game's start (ADR 0025).

## Consequences

- One connection per tab for any number of boards, and the game stream stays as it is.
- Every viewer of the games page receives all visible running games, about 0.6 kB per game per second with analysis;
  fine for BestNode's tens of games. If it ever runs hundreds, the stream can take the visible ids and send the other
  games without analysis.
- Arrows on a mini board can lag the game page by up to the board interval.
