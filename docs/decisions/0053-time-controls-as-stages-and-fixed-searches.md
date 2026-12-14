# 0053: Time controls are stages or one fixed search, scaled per entry by odds

- **Status:** proposed (F35)
- **Date:** 2026-12-14
- **Decided by:** Peter (F35 spec; fixed depth and nodes: "Nein, das ist eine eindeutige Definition. Hinzufügen",
  2026-12-14)

## Context

Since F04 a time control is `initialMs` plus `incrementMs`, the same for both sides, in the settings, the protocol
(`TimeControl`, `go`), the arbiter, the database and three formulas (F12 gain, F21 time per side, F27 cutoff). Engine
tournaments also use moves per period, several stages, time per move, fixed depth and fixed nodes, and time odds.

## Decision

- A time control has a type: `clock` with 1 to 5 stages `{moves, timeMs, incrementMs}` (Fischer, moves per period and
  several stages are all stages; a last stage with moves repeats), or one fixed search: `movetime`, `depth` or
  `nodes`, the last two with a per-move limit that loses on time.
- Stage moves are the side's clock moves, without book moves.
- Odds are a percentage per entry that scales times, increments, move time or nodes of that entry's side.
- One estimate `timePerSide(control, n)` replaces every formula that read the two numbers.
- Protocol 0.16 adds the fields; an older client plays only a single open stage.

## Consequences

- Old settings and requests keep working as one open stage; no migration of settings, one for running games.
- Each side can have its own time control in a game, stored with the game and in its PGN.
- Fixed depth and nodes measure engines rather than setups; they are allowed, and their rankings stay apart.
- Delay and hourglass would need a new type; the type field leaves room for them.
