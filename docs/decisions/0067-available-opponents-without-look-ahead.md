# 0067: Available opponents starts every game whose engines are free, without a look-ahead

- **Status:** accepted
- **Date:** 2026-12-18
- **Decided by:** Peter (engines waited long for opponents in Unbalanced Forever #43; chose to drop the look-ahead
  on 2026-12-18)
- **Supersedes:** [0044](0044-look-ahead-instead-of-holding-room.md)

## Context

0044 let a pending game start only if its round was at most two past the lowest round due, because games within one
machine ran far ahead while games between machines waited for room. Since then every present entry without a game
reserves one game's footprint on its client (0035), so a game between two free engines takes no room that another
entry needs for its next game, and a game between machines is no longer starved. The look-ahead only kept the rounds
close together, and it did so by leaving free engines idle.

In Unbalanced Forever #43 (10 engines on one machine, 60+1, two games per encounter) one board stood idle most of
the time. About two thirds of that came from the pairings: the two engines that were free had just played each
other and all others were busy. The other third was the look-ahead: a pair was free and had a game between them,
4 to 6 rounds ahead, for about 3 minutes at a time.

An event simulation of a round robin with two games per encounter and game lengths drawn at random gave, as boards
in use on average, length of the tournament and most rounds a game started ahead of the lowest one pending:

| Engines | Rule | Boards in use | Minutes | Rounds ahead |
|---|---|---|---|---|
| 10 | look-ahead 2 | 4.03 of 5 | 72.5 | 2 |
| 10 | none | 4.13 of 5 | 70.7 | 8 |
| 16 | look-ahead 2 | 6.44 of 8 | 120.8 | 2 |
| 16 | none | 6.89 of 8 | 112.9 | 14 |

Choosing the most games among the free engines instead of the earliest first added less than 0.1 boards.

## Decision

- With available opponents every pending game whose engines are free and fit their clients starts, in playing
  order (round, board, game), whatever its round. No look-ahead, and no reach per entry for engines with room for
  several games.
- Round by round, replacement games, games without an away engine (F12) and the reservations (0035) are unchanged.

## Consequences

- Free engines never wait for a game they could play; a tournament ends a few percent sooner.
- Rounds drift apart, up to a whole cycle; the earliest game still starts first whenever its engines are free.
- The rest of the waiting remains: two engines that have just played each other wait until another game ends.
