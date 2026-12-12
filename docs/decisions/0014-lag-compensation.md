# 0014: Lag compensation from measured round trips

- **Status:** accepted, amended by [0022](0022-disconnects-on-the-clock.md) (tolerance budget)
- **Date:** 2026-12-12
- **Decided by:** Peter (F02 spec)

## Context

The server is the only authority on clocks (ADR 0004). It measures a move from writing `go` to reading
`bestmove`, so the network's round trip counts against the engine. Clients sit behind home connections with
round trips from a few to a few hundred milliseconds. A client could claim any time it likes, so its own
measurement cannot be trusted alone.

## Decision

- The server pings each client every `bestnode.link.ping-interval` (5 s) and keeps the median of the last
  `rtt-samples` (5) round trips per connection; before the first answer it is 0.
- The client reports `engineTimeMs`, its own measurement from writing `go` to reading `bestmove`.
- Per move the server credits `min(rtt median, elapsed - engineTimeMs, max-lag-compensation)`, never below 0,
  and charges `elapsed - credit`. `max-lag-compensation` is 1 s.
- The flag falls `remaining + min(rtt median, max-lag-compensation)` after `go`, unless a move came first.

## Consequences

- The credit never exceeds the elapsed time; a negative `engineTimeMs` counts as 0.
- A client that lies about `engineTimeMs` gains at most its measured round trip. The client can inflate
  that measurement by answering pings late, so the real bound against a manipulated client is
  `max-lag-compensation`: 1 s per move.
- A connection that gets slower than its median loses that difference; one that slows down for good
  catches up within five pings.
- Every accepted move records its credit (`lagCreditMs`), so spectators and later analyses can see it.
