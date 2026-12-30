# 0070: Every planned update holds the running games and takes no time from them

- **Status:** accepted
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
- Clients that the new version would refuse as too old finish their running games before the pause and get no new ones,
  because updating a client unloads its engines. All others play on until then.
- After the update the tournament waits 10 minutes for the clients that were connected. A held game that cannot go on by
  then ends as a draw that no ranking counts; a game not yet started starts with the clock running. The 15 minutes of
  0059 stay for unannounced restarts.
- The machine's updater may ask for the pause with a token, on paths the proxy does not pass on.

## Consequences

- Updates are quick also with games of many hours, and series without a gap between tournaments no longer delay them.
  Only a release that raises the minimum protocol waits for the running games of older clients.
- Everyone's games stand still for a few minutes at every release. Releases come at night by themselves.
- No engine loses its hash by an update, neither the server's nor the one a new protocol asks of its client.
- A client switched off during an update costs its opponent at most half a point, never the round its progress.
