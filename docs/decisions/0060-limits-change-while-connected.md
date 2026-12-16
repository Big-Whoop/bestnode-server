# 0060: The limits change while connected; a lowering that does not fit waits or costs what the owner chose

- **Status:** accepted (F44 spec merged 2026-12-16)
- **Date:** 2026-12-16
- **Decided by:** Peter (2026-12-16, asked for it and chose that the owner picks the games to end; merged the F44 spec)
- **Amends:** [0035](0035-hard-limits-and-measured-footprints.md) ("the client's configuration is locked while it
  is connected")

## Context

ADR 0035 locked the whole configuration while a client is connected, so that the server always works with what
was measured and announced. To give BestNode more or less of the machine, its owner had to disconnect, which
costs every running game its clock; and limits that came back lower made the server withdraw the newest entries
without asking. Peter (2026-12-16): limits should change while connected, raises at once, and a lowering that
the current load does not fit should ask whether to lower now, after the running games or after the running
tournaments, saying that this can cost games and tournaments.

## Decision

- The three limits (threads, memory, auto-join share) can change while connected; engines, auto-join criteria
  and the pick mode stay locked (ADR 0035).
- A raise, and a lowering that everything committed (running games and reservations) fits, apply at once.
- Any other lowering is applied only with the owner's choice: **now** (the running games the owner picks, until
  enough is freed, are ended and lost,
  entries whose reservations do not fit withdrawn), **after the running games** (no new game beyond the new
  limits, entries that do not fit withdrawn after their game) or **after the running tournaments** (nothing lost,
  no new entries meanwhile). The server computes what each choice costs and the client shows exactly that.
- A pending lowering lives in the client's settings file and is announced again on every connect; the server keeps
  it in memory only.
- Limits lowered while offline become a pending lowering after the running tournaments instead of a silent
  withdrawal.

## Consequences

- Owners adjust BestNode to the rest of their work without disconnecting.
- The server tracks current and new limits per client; the client's guard follows the server's current limits.
- Protocol 0.17 adds four messages; older clients keep the lock.
