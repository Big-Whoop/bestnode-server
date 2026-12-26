# 0068: Several back-to-back series take turns in a rotation

- **Status:** accepted (F52)
- **Date:** 2026-12-26
- **Decided by:** Peter (asked for it; approved by merging the F52 spec)
- **Amends:** [0061](0061-back-to-back-series.md) ("an occurrence of such a series opens when the previous one starts";
  "an occurrence with too few entries waits")

## Context

A back-to-back series follows only itself. Peter wants several of them, each with its own settings, to play one
tournament each in turn, with the taking part of each series adjustable.

Considered:

- **One series with several templates.** It would lose the pages, winners and numbering of the existing series, and
  every use of a series' settings would have to know which template is meant.
- **A link "after series X" on each series.** The order would be spread over all of them, and taking one out would mean
  changing its neighbours.
- **A rotation above the series.** One place for the order; the series stay as they are.

## Decision

- A rotation is an ordered list of back-to-back series of one owner. It alone decides when a member's next occurrence
  opens and starts: it opens when the previous member's starts, and starts when no tournament of the rotation runs.
- Members are stored as paused series, and stay paused when they leave.
- An occurrence that cannot start for a set time stays open and is passed over; it is tried first at the next turn.
- When the rotation changes, an open occurrence that is no longer next is cancelled only if nobody has entered.

## Consequences

- One stream of varied tournaments runs without anyone at the site, and a kind that finds no engines does not stop it.
- A series' state no longer tells the whole story: views name its rotation.
- A server from before this decision sees paused series, so an undone update (F28) starts nothing unasked.
