# 0042: Games that wait for room on their machines hold that room, in playing order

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

- In each scheduling pass, every game whose engines are present and free but that does not fit its clients' limits
  holds room: its cost counts on its clients as if it ran, in place of its entries' reservations, for the rest of
  the pass. A later game of the same tournament starts only next to all of them, so the room an idle entry keeps
  (ADR 0035) goes to that entry's earliest waiting game, not to one far ahead.
- Only the earliest such game of each tournament also holds room against the games of other tournaments; the others
  hold it within their own tournament, so that a long tournament does not shut a later one out of shared machines.
  A replacement game that waits comes before the tournament's pending games.
- The order of a pass is unchanged: replacement games of every running tournament, then pending games, then games
  without an away engine (F12), each in the order the tournaments started. A hold counts for everything after it in
  the pass, so a hold of a later tournament's replacement game also comes before an earlier tournament's pending
  games.
- A client that has not reported its limits holds nothing.

Amended the same day: at first only the earliest waiting game of a tournament held room. On the dev server
(17 entries, 9 on llmb and 8 on peter-9950x) round 7, 20 and 37 games still started within a minute, because an
idle entry's kept room paid for its first game that fitted, usually one within its machine far ahead.

## Consequences

- A game between machines starts as soon as both have room, and the rounds stay close together.
- Threads can stay idle until the other machine of a held game frees one too, and later games that would fit wait
  meanwhile: a tournament on two machines plays in order at a somewhat lower rate (in the test of two machines with
  17 engines about a tenth fewer games at once). Nothing waits for ever, because the earliest waiting game fits as
  soon as its machines run nothing else (every entry keeps one game's footprint, F22).
- Games scheduled before a hold, such as those of an earlier started tournament, can keep a machine full; a later
  tournament gets what is left, as before.
- Round by round profits the same way within its released round.
