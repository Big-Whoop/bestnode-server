# 0061: A series may run back to back: the next occurrence starts when the previous one ends

- **Status:** accepted (F45 built)
- **Date:** 2026-12-16
- **Decided by:** Peter (2026-12-16, asked for it; approved by merging the F45 spec)
- **Amends:** [0052](0052-recurring-tournaments-as-series.md) ("the server opens each occurrence some time before
  its due time, with `startsAt` set"; "a start that cannot happen is retried within a late start allowance and then
  cancelled")

## Context

ADR 0052 made series that open and start occurrences at due times from weekdays and times (later also cron). Peter
wants a series that runs continuously: the next tournament takes entries while the previous one runs and starts as
soon as it ends; only the first start is set by hand. Its start time is not known when it opens, so a due time
cannot drive it.

## Decision

- A series rule has a third kind, **back to back**, with a first start (or "when this running tournament ends") and
  an optional last date, and an optional break between tournaments (0 to 30 min, default 0).
- An occurrence of such a series opens when the previous one starts (or `opensBefore` ahead of the first start, or
  of now when nothing of the series runs) and starts, as its owner, at the first scheduler tick after no occurrence of
  the series runs and the break has passed.
- It has no due time, no late start allowance and no missed occurrences: an occurrence with too few entries waits
  and is retried every minute. Its name carries a running number.
- Everything else is F34's: one open occurrence per series, the same start as the Start button, F33's queue for
  users, pause, change, end.

## Consequences

- A site can keep a tournament running at all times without anyone at the site.
- A back-to-back series keeps its owner's "one running tournament" busy continuously; a user's other tournaments
  queue (F33) between two occurrences.
- A series can wait indefinitely for engines; the series page says so instead of a list of cancelled tournaments.
