# 0042: The earliest game that waits for room on its machines holds that room

- **Status:** accepted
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
- One game per tournament holds room at a time; the others are skipped as before.
- Earlier started tournaments are scheduled first, as before.

## Consequences

- A game between machines starts as soon as both have room, and the rounds stay close together.
- A thread can stay idle for a while, until the other machine of the held game frees one too. With one held game per
  tournament this is at most one game's footprint per machine.
- Round by round profits the same way within its released round.
