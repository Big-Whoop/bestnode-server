# 0027: Adjudication from the engines' own scores

- **Status:** accepted when the F15 spec is merged
- **Date:** 2026-12-13
- **Decided by:** Peter (merging the F15 spec)

## Context

Engine tournament software ends games early that are decided in all but name: cutechess-cli and fastchess have
`-draw`, `-resign` and `-maxmoves` (and `-tb` for Syzygy tablebases), Fishtest plays with a draw rule from move 34
(8 moves within ±0.20) and a resign rule (3 moves at −6.00), TCEC with a draw rule from move 35 (10 plies within a
small window, no pawn move or capture) and tablebases. BestNode's server is the only authority on results (ADR
0004) and already keeps every engine's score per move.

## Decision

- The server adjudicates, from the **score each engine sent with its move** (rank 1 at `bestmove`, the value PGN
  writes as `[%eval]`), never from an engine of its own and never on a client's claim.
- Three optional rules per tournament: a draw rule, a win rule (one-sided or with both engines agreeing) and a move
  limit. Counted in each engine's moves, only over the moves of the game itself; a replacement game counts anew.
- The checks are a pure function of start position, settings and moves, so a server restart, the PGN and the
  browser all reach the same verdict.
- The PGN `Termination` value `adjudication` is added to the protocol; clients of an older minor version receive
  `normal` with the same reason.
- Tablebase adjudication is a separate decision: it needs tables and a prober on the server.

## Consequences

- An engine with a broken evaluation can lose games it would not have lost on the board; `bothAgree` limits that.
- An engine that sends no scores is never adjudicated, only played out.
- The web UI repeats the rules in TypeScript for the live counts; shared test cases keep both sides equal.
