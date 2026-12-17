# 0065: Following the strongest engine: the page chooses in a tournament, the server across the site

- **Status:** accepted (F49)
- **Date:** 2026-12-17

## Context

Peter (2026-12-17) wants Follow to go after the strongest engine, either in the tournament by its standings or on
the whole site by the rankings. Today (ADR 0025) the page chooses the game it follows into from its tournament's
stream, and the server only holds a game until the viewers following into it are there. A follow of the site crosses
tournaments, and the page sees only the tournament it is on.

## Decision

- Two targets: `strongest` (the tournament's, by place in the standings) and `site:<variant>` (by place in the
  variant's ranking of setups, F46). Both go at the end of the game on screen, a fresh game first: the tournament's
  only into a game of rank 1 (Peter, 2026-12-17, after the build), the site's into the strongest game being played,
  a game being as strong as its stronger side, then its weaker side.
- **In a tournament the page chooses**, as for every other target: its stream already carries the standings.
- **Across the site the server chooses the order**: `GET /api/live/strongest` streams the visible running games of
  a variant strongest first, from the last computed ranking and the setup features recorded at each game's start.
  The page picks from it with the same rule and names its `to` as today.
- The start gate applies the same rule to a viewer that has not named a game yet; the wait is the tournament's of
  the game.
- The site follow is kept once per tab, not per tournament, and does not end with a tournament.

## Consequences

- A site follow holds at most the fresh game it would choose, for at most that tournament's wait; nobody following
  costs nothing, as before.
- The order on the site is as fresh as the rankings (recomputed at most once a minute); a setup new in a game has no
  rank until its next computation.
- The page does not open every tournament's stream to follow the site; one small stream suffices.
