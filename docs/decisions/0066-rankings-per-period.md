# 0066: Rankings per month, season and year, each its own fit, frozen at its end

- **Status:** proposed (F51)
- **Date:** 2026-12-17
- **Decided by:** Peter (asked for monthly, seasonal and yearly rankings and dropped weekly, 2026-12-17; approved by
  merging the F51 spec)
- **Adds to:** [0030](0030-elo-estimates.md), [0062](0062-setups-by-fixed-features.md)

## Context

Since F46 the rankings fit all rated games of a variant. That is right for an engine version on fixed hardware, but
a setup that joins late is measured against everyone who played before it, and a new user is hardly seen. Peter,
2026-12-17: rankings per week, month, season and year besides the all-time one would give new users a better chance
to get in and be seen. A week has too few games per setup, so weekly was dropped.

## Decision

- Besides all time, each variant has a ranking per **month**, **season** (meteorological) and **year**, of setups and
  of users.
- Each is **its own fit**, the one of ADR 0030 and 0062, over only the rated games that **ended** in the period; it is
  not a slice of the all-time ratings. Everyone starts each period from zero.
- Periods are bounded at midnight UTC.
- The current periods are computed with the all-time ranking. A finished period is computed once more after its end
  and **frozen**: its final places, with names and features as they were, are stored and never change again.
- Everything that reads the rankings elsewhere (Swiss seeding, following the strongest) keeps the all-time ranking.

## Consequences

- Each ranking run fits four rankings per variant instead of one; the year's fit has nearly as many games as all
  time.
- Ratings of different periods are not comparable with each other; each is relative to its own listed setups.
- A tournament across a period's end counts in both periods.
- Deleting a tournament or closing an account does not change a frozen period.
- Another period kind (for example weekly) can be added later without changing the model.
