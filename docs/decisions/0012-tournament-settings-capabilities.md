# 0012: Tournament settings and engine capabilities

- **Status:** accepted
- **Date:** 2026-12-11
- **Decided by:** Peter

## Context

Tournaments need comparable conditions; not every engine supports MultiPV or pondering.

## Decision

- MultiPV (n) and Ponder are tournament settings, the same for every entrant.
- No hardware limits at first; later a tournament owner may set a frame.
- An engine may join a tournament with MultiPV n >= 2 only if it reports the `MultiPV` option with
  `max >= n`. The same check applies to Ponder.
- The check runs at join and again on every reconnect. If an engine no longer has the capability, it is
  withdrawn and its open games are lost.
- Formats first: round robin and double round robin. A user may enter several engines.

## Consequences

- Pausing an engine instead of withdrawing it remains an option for F06.
