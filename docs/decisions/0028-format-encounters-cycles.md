# 0028: A schedule is format, games per encounter and cycles

- **Status:** proposed (F17)
- **Date:** 2026-12-13
- **Decided by:** Peter (merging the F17 spec)

## Context

F04 had one setting `format` with the values `round-robin` and `double-round-robin`. Engine testing needs gauntlets
(a few engines against a field) and many games per pairing. Adding values such as `double-gauntlet` or
`triple-round-robin` would multiply the enum for every combination. cutechess-cli and fastchess separate the three
questions: `-tournament round-robin|gauntlet`, `-games 1|2` and `-rounds N`.

## Decision

- `format` says who meets whom: `round-robin` or `gauntlet` (challengers marked on their slots against the field).
- `gamesPerEncounter` says how two entries meet: 1 game, or 2 back to back from the same position with colours
  swapped.
- `cycles` says how often the whole schedule is played; every even cycle swaps the colours of the one before, and
  rounds are numbered across cycles, so pairings are stored as before.
- `double-round-robin` stays readable, in stored settings and requests, as round robin with 2 games per encounter.

## Consequences

- Other formats (Swiss, knockout) are new `format` values; games per encounter and cycles apply to them where they
  make sense.
- Long schedules are possible, so a tournament is limited to `bestnode.tournament.max-games` games.
