# 0007: chesslib for chess rules

- **Status:** accepted
- **Date:** 2026-12-11
- **Decided by:** Peter

## Context

Peter's own move generator in the old project is too slow. The server needs legal moves, FEN, and draw
detection.

## Decision

- The server uses chesslib (bhlangonijr, Apache-2.0) for move generation, legality and game end.
- In the browser, chessops does the same for display.

## Consequences

- chesslib is published on JitPack only. The build adds JitPack for that one group
  (`content { includeGroup(...) }`), so no other dependency can come from there.
