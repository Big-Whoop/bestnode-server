# 0005: One outbound WebSocket per client with JSON messages

- **Status:** accepted
- **Date:** 2026-12-11
- **Decided by:** Peter

## Context

Clients sit behind home routers and must not open ports. Server and client both talk continuously during a
game.

## Decision

- Each client opens one WebSocket to the server and keeps it for its session.
- Messages are JSON, defined as records in `protocol`: `hello`, `engines`, `assign`, `go`, `info`,
  `bestmove`, `stop`, `end`, `ping`.
- `hello` carries the `ProtocolVersion`; client and server must share the major version.

## Consequences

- `link` is the only server package that touches the WebSocket API.
- Ping and reconnect handling belong to F06.
