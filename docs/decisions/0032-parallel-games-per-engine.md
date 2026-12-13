# 0032: Parallel games per engine, allowed by both owners and recorded per game

- **Status:** proposed (F20), open questions answered 2026-12-13
- **Date:** 2026-12-13
- **Decided by:** Peter (F20 spec)
- **Amends:** "an entry plays one game at a time" and the default limits 2/1 in ADR 0019

## Context

Since F09 an entry plays one game at a time, so a gauntlet with one challenger or a small round robin plays one game
after another however many cores the machines have. In BestNode an engine runs on its owner's machine, so a second
game of the same engine shares that machine's CPU. Peter measured on 2026-12-13 (Ryzen 9 9950X, 16 cores, Stockfish
19, `Threads` 1): per copy 98 % of the nps with 2 copies, 94 % with 8, 85 % with 16, 51 % with 32. Parallel games are
cheap up to well below the core count and expensive beyond it.

## Decision

- An engine may play up to `parallel` games at once, set by its owner in the client per engine (default: no own cap) and
  reported in `engines` (protocol 0.10, with the configured `Threads` and `Hash` for display).
- A tournament allows up to `maxParallel` games per entry at once, by default `auto`: physical cores of the entry's
  machine / 2, between 1 and 4, from `cores` the client reports in `limits` (Peter, 2026-12-13). The server schedules an entry up to
  the smaller of the two, an engine across all tournaments up to its `parallel`, and every client within its F09
  limits, which still count every game process.
- Every game is its own engine process. The client refuses a configuration whose search threads exceed the
  machine's logical CPUs; both threads of a core may be used.
- The client's default limits become automatic: `busy` = physical cores / 2, 1 to 4, `loaded` = `busy` + 1.
- The server does not equalise the load of the two sides. It records for each side the peak number of busy engines
  on its client during the game (machine load), shows it on the game page and writes it to the PGN.

## Consequences

- New tournaments play in parallel by default, up to 4 games per engine on a machine with 8 or more cores; existing tournaments read as
  1 and keep their conditions.
- Tournaments with parallel games finish faster; their results carry a measurable, recorded speed cost per side.
- Round by round gains parallel play only within an encounter; available opponents gains it fully.
- A hardware frame per tournament (threads, hash) can later build on the reported values.
