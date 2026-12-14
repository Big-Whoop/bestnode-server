# 0051: Queued start; admins may run several tournaments

- **Status:** accepted (F33 spec merged 2026-12-14)
- **Date:** 2026-12-14
- **Decided by:** Peter (2026-12-14, merging the F33 spec)
- **Changes:** F05 open question 3, "one running at a time"

## Context

F05 lets every confirmed user run one tournament at a time. A second start is refused, so an owner has to come back
when the first one ends. Peter (2026-12-14): such a tournament can be queued instead and starts by itself after the
other; admins may start several tournaments.

## Decision

- A non-admin owner still runs one tournament at a time, but can queue further ones. Each owner has one queue, in
  the order of queueing; when the owner's running tournament ends (finished or cancelled) the first one starts as if
  started by hand at that moment. A refused start takes it out of the queue and the next one is tried.
- A queued tournament stays registering; the queue is a stored mark (`queued_at`), not a new status.
- When the owner is an admin or an admin starts the tournament, the one-at-a-time rule does not apply.

## Consequences

- Owners can line up a series of tournaments and leave; F34 (recurring tournaments) uses the same queue.
- Entries and auto-join are decided at the real start, which may be hours after queueing.
- Admins can load the site with parallel tournaments; F22's client limits still keep each machine within bounds.
