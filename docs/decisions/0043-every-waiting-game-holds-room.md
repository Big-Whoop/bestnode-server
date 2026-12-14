# 0043: Every game that waits for room holds it within its tournament

- **Status:** superseded by [0044](0044-look-ahead-instead-of-holding-room.md)
- **Date:** 2026-12-14
- **Decided by:** Peter (asked again for the first pairing from the top, after round 7 games started within seconds)
- **Amends:** [0042](0042-earliest-waiting-game-holds-room.md)

## Context

With 0042 deployed, a fresh tournament on the dev server (17 entries, 9 on llmb and 8 on peter-9950x, available
opponents) started games of rounds 7, 20 and 37 within two minutes while round 3 to 5 games between the machines
waited. Only the earliest waiting game held room. An idle entry keeps one game's room (ADR 0035), and a game has to
fit only next to the other entries' kept room, so an idle engine's room paid for its first game that fitted,
usually one within its own machine far ahead.

## Decision

- Every game whose engines are present and free but that does not fit its clients' limits holds room for the rest
  of the pass, in playing order: a later game of the same tournament starts only next to all of them. An idle
  entry's kept room thus goes to its earliest waiting game.
- As in 0042, only the earliest waiting game of each tournament also holds room against other tournaments. The
  other waiting games leave their entries' kept room in place for other tournaments; within their own tournament
  their cost counts instead of it.

## Consequences

- Within a tournament games start in playing order as far as machines allow. In the test with two machines and
  17 engines they stay at most 2 rounds ahead of the lowest waiting round, against 33 before.
- Threads can stay idle until the other machine of a held game frees one too, and later games that would fit
  wait meanwhile: in that test about a tenth fewer games run at once.
- A long tournament does not shut a later one out of shared machines; the later one gets what is left, as before.
