# 0006: Spectators over SSE, with throttled engine output

- **Status:** accepted
- **Date:** 2026-12-11
- **Decided by:** Peter

## Context

Spectating with live MultiPV arrows is a core feature. Engines emit many `info` lines per second; many
spectators may watch one game; proxies drop idle connections after 60 to 180 seconds.

## Decision

- Spectators receive Server-Sent Events: per game `snapshot`, `move`, `pv`, `clocks`, `gameEnded`; per
  tournament `pairing`, `gameStarted`, `result`, `standings`.
- The client sends at most one `info` update per 100 ms per engine.
- The server keeps the latest state in replaying sinks; each subscriber gets the newest values
  (`onBackpressureLatest`), and a new subscriber starts with a `snapshot`.
- A heartbeat comment every 30 seconds keeps streams open through proxies.

## Consequences

- A slow spectator skips intermediate PVs but never slows the game.
