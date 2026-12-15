# 0053: Time controls are stages or a time per move, scaled per entry by odds

- **Status:** accepted (F35 spec merged 2026-12-15)
- **Date:** 2026-12-14
- **Decided by:** Peter (F35 spec, 2026-12-14; fixed depth and nodes left out)

## Context

Since F04 a time control is `initialMs` plus `incrementMs`, the same for both sides, in the settings, the protocol
(`TimeControl`, `go`), the arbiter, the database and three formulas (F12 gain, F21 time per side, F27 cutoff). Engine
tournaments also use moves per period, several stages, time per move and time odds.

## Decision

- A time control has a type: `clock` with 1 to 5 stages `{moves, timeMs, incrementMs}` (Fischer, moves per period and
  several stages are all stages; a last stage with moves repeats), or `movetime`.
- Stage moves are the side's clock moves, without book moves.
- Odds are a percentage per entry that scales times, increments or move time of that entry's side; odds tournaments
  are not rated.
- One estimate `timePerSide(control, n)` replaces every formula that read the two numbers.
- Protocol 0.16 adds the fields; an older client plays only a single open stage.
- Fixed depth, fixed nodes, delay and hourglass are not offered.

## Consequences

- Old settings and requests keep working as one open stage; no migration of settings, one for running games.
- Each side can have its own time control in a game, stored with the game and in its PGN.
- The type field leaves room for another type later.
