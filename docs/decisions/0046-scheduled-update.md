# 0046: An admin schedules updates; new games stop at a cutoff per time control, the rest is held

- **Status:** proposed (F27)
- **Date:** 2026-12-14
- **Decided by:** Peter (F27 spec, his seven steps of 2026-12-14)

## Context

A server release that needs a newer client meant: wait until no tournament runs, update the server, then every client
owner updates by hand. F24 can pause tournaments and F25 lets clients update themselves, but nothing ties them
together or tells a client that it is time.

## Decision

- An admin schedules one update at a time T. From `T − (2 × initial + 120 × increment) − 5 min` on, a tournament gets no
  new game; games already assigned play on.
- A client that will get no more game before T is told so (`maintenance` `free`, protocol 0.15) and stays free until
  the update; it may update early.
- At T the server sets a site-wide F24 `freeze` of its own, waits for it (at most 10 min), tells every client
  `maintenance` `update` with the client version needed and `reconnectAt` (2 min later), closes the connections and
  updates: by itself with F28, otherwise by stopping for the operator.
- A client installs only what the signed manifest of ADR 0041 offers; the server says which version is needed and when,
  never what to run.
- After the start the server lifts its own freeze; held games continue as in F24.

## Consequences

- Updates can be scheduled for the night without games lost on time or replaced.
- Long time controls stop hours before T; the preview on the card shows that before scheduling.
- Clients older than 0.15 are not told and simply reconnect.
