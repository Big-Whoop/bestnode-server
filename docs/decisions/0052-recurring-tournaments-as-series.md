# 0052: Recurring tournaments are series that create and start ordinary tournaments

- **Status:** accepted (F34 built)
- **Date:** 2026-12-14
- **Decided by:** Peter (by merging the F34 spec)
- **Replaces:** in F04/F05, "a tournament starts when its owner (or an admin) presses Start"

## Context

BestNode is for fun, and regular events ("Daily Blitz at 20:00") give players a reason to come back and keep their
clients online with auto-join (F21). Until now a tournament starts only when a person presses Start, so a regular
event needs someone at the site every day. F21 left the scheduled start to its own feature.

## Decision

- A tournament may have a **start time** (`startsAt`); at that time the server starts it as its owner, with the same
  checks and the same start as the Start button.
- A **series** holds a template (tournament settings), a rule (weekdays, local times, an IANA time zone, first and last
  date) and its owner. The server opens each **occurrence** as an ordinary tournament some time before its due time,
  with `startsAt` set, and records per due time which tournament it made, so that it never makes one twice.
- Due times are local times in the series' zone; daylight-saving gaps move forward, overlaps take the earlier instant.
- At most one occurrence per series is open; a start that cannot happen is retried within a late start allowance and
  then cancelled with a note. Nothing is made up later.
- Admins create series; users only when the site setting allows it.
- Timers are `Mono.delay` to the next open or start, planned from the stored series and start times.

## Consequences

- Everything a tournament has works on occurrences without a second implementation: entries, auto-join, fillers,
  pause, update cutoff, rankings, PGN.
- The server now acts without a person: an occurrence can start at 03:00 when nobody looks. The late start allowance,
  one open occurrence per series and the admin-only default keep that bounded.
- A busy site loses occurrences instead of building a backlog.
