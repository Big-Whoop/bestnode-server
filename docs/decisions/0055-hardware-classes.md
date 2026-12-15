# 0055: Hardware classes cap threads and hash per engine; the client lowers them per game

- **Status:** proposed (F37 spec)
- **Date:** 2026-12-14
- **Decided by:** Peter (merging the F37 spec)
- **Changes:** F18's rankings per variant become per variant and class; extends ADR 0035's cost of a game

## Context

The open class, the setup with its whole machine, is the heart of BestNode. Leagues with limited hardware ("4
threads") are a second kind of contest. F20 reports each engine's `Threads` and `Hash`, and every game runs in its own
engine process, so a game can be started with other values than the configured ones.

## Decision

- Admins define **named hardware classes** (key, name, most threads, most hash per engine process). A tournament picks
  one or none (the open class); the caps are copied into its settings at the start.
- The server sends the caps in `assign`; the client sets `Threads` and `Hash` to the smaller of its configured value
  and the cap for that game process and reports what it set in `ready`. The caps are maxima.
- An engine can enter if it has `Threads` and `Hash` spin options that reach the caps, or needs no lowering.
- The cost of a capped game in the clients' limits uses the capped footprint, on server and client alike.
- Rankings are kept per variant and class.

## Consequences

- A protocol minor (0.17 if F35 takes 0.16): older clients cannot play capped games.
- The server trusts the client's report, as for the machine load (F20), and shows it per game and in the PGN.
- A class's caps cannot change while an unfinished tournament uses it.
