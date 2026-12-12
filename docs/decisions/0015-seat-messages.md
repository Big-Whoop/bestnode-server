# 0015: The message set of F02: seats, ready and pong

- **Status:** accepted
- **Date:** 2026-12-12
- **Decided by:** Peter (F02 spec); `color` added while building F02

## Context

ADR 0005 named the messages `hello`, `engines`, `assign`, `go`, `info`, `bestmove`, `stop`, `end`, `ping`.
Building F02 showed three gaps: the server must know when an engine is ready before its clock starts, it
needs answers to its pings to measure round trips (ADR 0014), and a message naming only the game is
ambiguous when one client plays both sides of it.

## Decision

- `ready` (client to server): the engine of a seat passed its handshake; its clock may start.
- `pong` (client to server): the answer to `ping`, with the same nonce.
- Every message about a game (`assign`, `ready`, `go`, `info`, `bestmove`, `stop`, `end`) names a seat:
  `gameId` and `color`. A client may only speak for seats the server assigned to it.
- `end` goes both ways: from the server with the result, from the client to report that the engine of a
  seat failed. A client never sends a result.
- `hello` carries the client's `name` next to an optional `token`: Peter decided on 2026-12-12 that a
  server may be open (`bestnode.link.open`), where a name is enough; configured names keep their token.
- `ProtocolVersion` 0.2 is this set; the `protocol` artifact has version 0.2.0.

## Consequences

- ADR 0005 stays valid; this record extends its list.
- Peter decided on 2026-12-12 that a client runs one engine for now (F05). A client never plays both sides
  of a game then, but the seat costs nothing and keeps the protocol unambiguous.
