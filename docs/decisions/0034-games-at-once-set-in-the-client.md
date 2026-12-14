# 0034: Games at once are set in the client; a tournament only lowers them

- **Status:** proposed (F22 spec)
- **Date:** 2026-12-14
- **Decided by:** Peter (F22 spec)
- **Amends:** ADR 0032 (the tournament's `maxParallel` with its default `auto`)

## Context

After F09, F20 and F21, how many games run at once was set in five places: the engine's `parallel`, the tournament
form's `maxParallel` (default `auto` = physical cores / 2, 1 to 4, per entry), the same setting on a running
tournament, auto-join's `maxTournaments`, and the client's `busy`/`loaded`. The effective value was the smallest of
several of them, and nobody could tell which one applied (Peter, 2026-12-14: "Es ist unmöglich zu verstehen, wie das
alles zusammenwirkt."). The engine's owner carries the cost (heat, speed), yet a tournament's `auto` decided a default
for their machine.

## Decision

- Everything about how much a machine plays is set in the client, on one tab (F22): `busy`, `loaded`, each engine's
  `parallel` and its auto-join. Changes reach the connected server at once.
- An engine plays at most the smallest of its `parallel`, its client's `busy` and the tournament's limit.
- The tournament's `maxParallel` is an optional limit, default none, set only before the start. It can lower the
  games at once, never raise them. `auto` is removed; stored `auto` reads as none, stored numbers stay.

## Consequences

- One rule, shown on the client's tab, explains every case.
- The default on a machine stays as before: the client's automatic `busy` is the same formula as the old `auto`. A
  client whose owner set `busy` above 4 now plays more games per engine in tournaments without a limit, as its owner
  chose.
- A running tournament's limit can no longer be changed; engine owners still lower their own values at any time.
- `cores` in `limits` is no longer used by the server; it stays in the protocol.
