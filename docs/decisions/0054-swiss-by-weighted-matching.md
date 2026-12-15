# 0054: Swiss pairing by weighted matching; Swiss and knockout pairings made while the tournament runs

- **Status:** proposed (F36 spec)
- **Date:** 2026-12-14
- **Decided by:** Peter (merging the F36 spec)
- **Changes:** ADR 0029 (format values `swiss` and `knockout`); F04's "the whole schedule is created at the start"

## Context

Round robin and gauntlet know every pairing at the start, and the scheduler, restarts and the rounds list rely on
stored pairings. A Swiss pairs each round from the results of the rounds before, and a knockout knows a match only
when its two feeders are decided. Human Swiss events use the FIDE Dutch system; its implementations (JaVaFo,
bbpPairings) are a closed jar and a native program, and the server starts no processes.

## Decision

- **Swiss rounds are paired by a minimum-weight perfect matching** over the active entries (JGraphT's
  `KolmogorovWeightedPerfectMatching`, LGPL 2.1 / EPL 2.0), with ordered criteria: no repeat pairing, equal scores,
  balanced colours, top half against bottom half within a score group; an odd field adds one bye node. The pairing
  is deterministic for the same results and seeds. It is "BestNode Swiss", not the FIDE Dutch system.
- **Pairings are created when they are known** (a Swiss round when the round before is done, a knockout match when
  both its entries are known) and stored as ordinary pairings in the same transaction as the result that made them
  known, so a restart continues as with any stored schedule.
- **The knockout bracket is fixed and stored at the start**, from the seeding.
- **A Swiss always plays round by round**; a knockout honours F11's round modes.

## Consequences

- The scheduler stays as it is: it starts stored pending pairings. Only the step after a result may create new ones.
- `max-games` is checked against an upper bound, since the number of games is known only at the end.
- A dependency on JGraphT (core only) in the server.
- Pairings may differ from what FIDE software would produce for the same field; for engine events that is accepted.
