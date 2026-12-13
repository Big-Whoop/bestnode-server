# 0032: Parallel games per engine, allowed by both owners and recorded per game

- **Status:** proposed (F20)
- **Date:** 2026-12-13
- **Decided by:** Peter (F20 spec)
- **Amends:** "an entry plays one game at a time" in ADR 0019

## Context

Since F09 an entry plays one game at a time, so a gauntlet with one challenger or a small round robin plays one game
after another however many cores the machines have. In BestNode an engine runs on its owner's machine, so a second
game of the same engine shares that machine's CPU. Peter measured on 2026-12-13 (Ryzen 9 9950X, 16 cores, Stockfish
19, `Threads` 1): per copy 98 % of the nps with 2 copies, 94 % with 8, 85 % with 16, 51 % with 32. Parallel games are
cheap up to well below the core count and expensive beyond it.

## Decision

- An engine may play up to `parallel` games at once, set by its owner in the client per engine (default 1) and
  reported in `engines` (protocol 0.10, with the configured `Threads` and `Hash` for display).
- A tournament allows up to `maxParallel` games per entry at once (default 1). The server schedules an entry up to
  the smaller of the two, an engine across all tournaments up to its `parallel`, and every client within its F09
  limits, which still count every game process.
- Every game is its own engine process.
- The server does not equalise the load of the two sides. It records for each side the peak number of busy engines
  on its client during the game (machine load), shows it on the game page and writes it to the PGN.

## Consequences

- Nothing changes until an engine owner and a tournament owner both opt in.
- Tournaments with parallel games finish faster; their results carry a measurable, recorded speed cost per side.
- Round by round gains parallel play only within an encounter; available opponents gains it fully.
- A hardware frame per tournament (threads, hash) can later build on the reported values.
