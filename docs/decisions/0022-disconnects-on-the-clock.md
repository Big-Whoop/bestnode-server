# 0022: Disconnects on the clock and the tolerance budget

- **Status:** accepted
- **Date:** 2026-12-12
- **Decided by:** Peter (spec F12, `docs/features/12-disconnects-on-the-clock/spec.md`)
- **Amends:** [0014](0014-lag-compensation.md) (a budget on top of the lag credit) and
  [0021](0021-interrupted-games.md) (the 5 % window, the Resume and `overtime` go; replacement games after a server
  restart stay)

## Context

F04 withdrew an entry that was away longer than `absentTimeout`, and F06 stopped a game whose client was not back
within 5 % of its remaining time, to be resumed by hand. Peter: an engine loses only by its own time forfeit; if
it sends its `bestmove` before its flag falls, it may lose its connection as often as it likes. The 5 % he had
asked for was not a waiting window but a tolerance for the disagreement between the time the client measures and
the time the server measures, which a lost connection makes large.

## Decision

- **The clock is the only limit.** A game goes on while a client is away; the away side's clock runs while it is
  to move. A game that is due starts without an engine that is away (round by round: when its round is released;
  with available opponents: when the present engine has nothing else left with a present opponent) and the away
  side is assigned when its client is back. No entry is withdrawn for being away; `absentTimeout`, the Resume and
  `overtime` are gone. Pairings that waited for a resume become replacement games at the first start.
- **Tolerance budget.** Per side and game, a refilling quota like scalachess's `LagTracker`, sized by Peter's 5 %
  of an average move: gain `5 % × (base + 40 × increment) / 40`, start 3 gains, refill 1 gain per move of the
  side, cap 7 gains (`bestnode.arbiter.tolerance.*`). Per move, the disagreement is
  `measured − engine time − lag credit` (never below 0); the side pays it from its budget as far as the budget
  reaches and is charged only the rest. What it pays goes to the opponent's clock, less what the side itself had
  received with the opponent's move just before; so when both are late, each pays its own lateness and the less
  late one keeps the difference. The flag falls at `remaining + lag allowance + budget left`.
- **Measured from the engine's go.** The engine time is compared with the time since the engine got its `go`:
  normally when the server wrote it; for a side that was away when its clock started, when it got `go` after it was
  back. The time before is its clock's alone, not a disagreement.
- **Moves record** `toleranceMs` (paid) and `creditMs` (given to the opponent), Flyway V6.
- **Client.** It keeps its engines and games across a lost connection, sends a `bestmove` made while it was away
  after the sign-in, keeps the running engine when the seat is assigned again, and ends a seat not assigned again
  within 30 s. The protocol does not change.

## Consequences

- A tournament with an engine that never comes back finishes: the engine loses its games on time, one at a time.
- A client that reports less engine time than it used gains at most its budget, and the opponent is paid for the
  wait. The lag credit of ADR 0014 stays free and is not passed on.
- Replacement games after a server restart still wait for both clients, because the outage must cost no one; one
  whose client never comes back holds its pairing open.
