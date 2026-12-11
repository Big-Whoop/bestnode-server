# 0004: The server is the authority; the client builds UCI from typed fields

- **Status:** accepted
- **Date:** 2026-12-11
- **Decided by:** Peter

## Context

Engines run on machines the server does not control, and the client runs on machines its user does not
want the server to control.

## Decision

- The server alone decides clocks, move legality and results. It measures time itself and compensates
  network lag within a bounded allowance.
- The client never executes text from the server. It builds every UCI command from typed protocol fields,
  checks them (FEN syntax, moves in UCI notation, only options the engine reported) and starts only
  programs from its own configuration.

## Consequences

- A modified client can play badly but cannot claim a result or more time.
- Protocol messages carry structured data (position, moves, limits), not UCI strings.
