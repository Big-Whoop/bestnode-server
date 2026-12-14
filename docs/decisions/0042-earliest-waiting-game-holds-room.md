# 0042: The earliest game that waits for room on its machines holds that room

- **Status:** accepted, amended by [0043](0043-every-waiting-game-holds-room.md)
- **Date:** 2026-12-14
- **Decided by:** Peter (asked that available opponents take the first pairing from the top, 2026-12-14)
- **Amends:** the scheduling of [0035](0035-hard-limits-and-measured-footprints.md) and F11's "as far as engines and limits allow"

## Context

The scheduler walks the open games in playing order and starts each that fits, skipping one that does not. On the
dev server two machines played one tournament of 21 engines (available opponents, no pondering). A game between two
engines of one machine needs one free thread there; a game between the machines needs one on both at once. Whenever
a thread freed on one machine, the other was usually full, so the earliest open game, one between the machines, was
skipped and the thread went to the next game within the machine, of whatever round. Games within llmb reached
round 76, within peter-9950x round 29, games between them round 7.

## Decision

- In each scheduling pass, the earliest game of a tournament whose engines are present and free but that does not
  fit its clients' limits holds room: its cost counts on its clients as if it ran, in place of its entries'
  reservations, for the rest of the pass. Later games of that tournament, and of tournaments started after it, start
  only next to it.
- One game per tournament holds room in a pass; the others are skipped as before. A replacement game that waits
  uses that one hold before the tournament's pending games do.
- The order of a pass is unchanged: replacement games of every running tournament, then pending games, then games
  without an away engine (F12), each in the order the tournaments started. A hold counts for everything after it in
  the pass, so a hold of a later tournament's replacement game also comes before an earlier tournament's pending
  games.
- A client that has not reported its limits holds nothing.

## Consequences

- A game between machines starts as soon as both have room, and the rounds stay close together.
- A thread can stay idle until the other machine of the held game frees one too: at most one game's footprint per
  machine and holding tournament. How long has no fixed bound: games scheduled before the hold, such as those of an
  earlier started tournament, can keep the other machine full, and meanwhile the held tournament's games within the
  first machine wait. Nothing waits for ever, because the held game fits as soon as its machines run nothing else
  (every entry keeps one game's footprint, F22).
- Round by round profits the same way within its released round.
