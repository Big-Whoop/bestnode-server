# 0019: Several engines per client, within limits the client declares

- **Status:** accepted; amended by [0032](0032-parallel-games-per-engine.md) (an entry may play several games at once; empty limits default to busy = physical cores / 2 between 1 and 4, loaded = busy + 1)
- **Date:** 2026-12-12
- **Decided by:** Peter (F09 spec)
- **Supersedes:** "one engine per client" in ADR 0016

## Context

F04 let a client report exactly one engine (ADR 0016); several engines on one machine ran as several
clients. Those clients do not know of each other, so one machine plays several games at once and its
engines share CPU and memory, which distorts results. Peter decided on 2026-12-12 that a client gets
options for how many engines it announces, keeps loaded and keeps busy at once, with defaults
unlimited/2/1.

## Decision

- A client reports any number of engines (up to a server bound) together with its limits `loaded` and
  `busy` in `engines` (protocol 0.5). `announced` stays in the client: it cuts the list.
- An entry of a tournament is an engine of a client.
- A game costs a client one loaded and one busy engine per seat it holds, except that a game between two of
  its own engines costs one busy engine when it is played without pondering. The server schedules games only
  within every client's limits, across all tournaments; the client refuses an assignment beyond them.
- A tournament cannot take two engines of a client whose limits could never let them meet
  (`loaded` 1, or pondering with `busy` 1).
- A client without limits (protocol 0.4 and older) counts as `loaded` 1 and `busy` 1.

## Consequences

- With the defaults a machine plays one game at a time, also with many engines entered.
- The fairness holds only if a machine runs one client; the server cannot check that.
- Entries, pairings, the API and the stream name client and engine; existing entries are migrated.
- ADR 0015's "a client never plays both sides of a game" no longer holds; the seats of ADR 0015 already keep
  the messages apart.
