# 0016: Tournaments in the protocol and on the stream

- **Status:** accepted
- **Date:** 2026-12-12
- **Decided by:** Peter (F04 spec, bestnode-server#5 and #7)

## Context

F04 plays tournaments on the clients' machines with a MultiPV and a Ponder setting, and spectators follow a
tournament live. ADR 0005 and 0015 fixed the messages of one game between configured engines, ADR 0006 the
spectator streams.

## Decision

- **One engine per client.** A client reports exactly one engine; the server closes a client that reports
  none or several with 4004. An entry of a tournament is a client; several engines on one machine run as
  several clients.
- **Protocol 0.3** (minor, so 0.2 messages still parse): `assign` carries `multiPv` (1 to 8), `ponder`,
  `tournament` and `round`; `bestmove` the engine's ponder move; `info` a `ponder` flag, its `ply` being
  the position after the ponder move; the termination `aborted` for games that do not count.
- **Pondering is the client's.** With `ponder`, the client lets its engine think on the opponent's time
  (`go ponder` with the last clocks and its own increment), answers the next `go` with `ponderhit` when the
  opponent played the ponder move and otherwise stops and searches the new position. `engineTimeMs` starts
  at `ponderhit`; the clocks are the server's as before. The newest analysis while pondering becomes the
  analysis of the search after `ponderhit`, because an engine may answer at once.
- **Ponder analysis** is checked by the server against the position after the ponder move, streamed to
  spectators (`ponder` in the game stream) and neither drawn nor stored.
- **The tournament stream** (`GET /api/tournaments/{id}/events`) starts with a `snapshot` and then sends
  `entry`, `settings`, `status`, `pairing`, `gameStarted`, `result`, `standings` and `deleted`, each with the
  tournament's version as its id; events older than the snapshot are dropped.

## Consequences

- ADR 0005 and 0006 are extended, not replaced: one WebSocket per client, SSE for spectators.
- The client throttles `info` per MultiPV line, so each line reaches the server.
- Several engines per client, if wanted, come with accounts (F05) and need a new decision.
