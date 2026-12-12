# 0018: Win, draw and loss chances in the protocol

- **Status:** accepted
- **Date:** 2026-12-12
- **Decided by:** Peter (game page polish, bestnode-server#13)

## Context

Engines such as Stockfish report, with `UCI_ShowWDL` on, the chances to win, draw and lose in per mille
after the score (`score cp 0 wdl 4 992 4`). Peter wants them on the game page: they say more than
centipawns.

## Decision

- **Protocol 0.4** (minor, an older peer ignores it): `score` carries an optional `wdl {win, draw, loss}`, in
  per mille from the view of the side to move like the score itself. The protocol module is 0.4.0.
- **The client** reads `wdl` from `info` lines and sets `UCI_ShowWDL` to true when the engine has that option
  and the configuration does not set it.
- **The server** keeps it with the score, streams and stores it with the analysis, unchanged.
- **The game page** shows it from White's view (win and loss swapped for Black), as `wdl 4 992 4`.

## Consequences

- Engines without `UCI_ShowWDL` show no WDL; nothing else changes for them.
- The client needs protocol 0.4.0 from GitHub Packages, published when this reaches main.
