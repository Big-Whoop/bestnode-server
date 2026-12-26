# 0070: Every planned update holds the running games and takes no time from them

- **Status:** proposed
- **Date:** 2026-12-26
- **Decided by:** Peter ("auch bei regulären Updates die Partien nach dem laufenden Zug pausieren", 2026-12-26)
- **Amends:** [0037](0037-admin-pause.md), [0046](0046-scheduled-update.md), [0047](0047-server-updates-itself.md),
  [0059](0059-games-start-when-both-engines-are-away.md)

## Context

A self-update waited for the end of every running game, a scheduled update replaced the games still running, and updates
of the machine (Java, PostgreSQL, Caddy, kernel) interrupted games or let clocks run while clients were cut off. Peter
wants automatic updates of the machine too, and that no playing engine loses time or a game by any of them.

## Decision

- Every planned update uses F24's hold: after the move under way no clock runs, and the same games go on afterwards. The
  update waits for the games, never the other way round.
- After a hold, `go` waits for both engines and for both measured round trips, and the first move of each side has an
  allowance for a slow server.
- Games of clients that an update cut off do not start or go on against a running clock while the client may still be on
  its way back. The 15 minutes of 0059 stay for unannounced restarts.
- The machine's updater may ask for the pause with a token, on paths the proxy does not pass on.

## Consequences

- Updates are quick also with games of many hours, and series without a gap between tournaments no longer delay them.
- Everyone's games stand still for a few minutes at every release. Releases come at night by themselves.
- A client that must update itself for a new protocol keeps its clock but loses its engine's hash.
