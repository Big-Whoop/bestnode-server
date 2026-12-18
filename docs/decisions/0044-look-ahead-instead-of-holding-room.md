# 0044: Available opponents looks two rounds ahead instead of holding room

- **Status:** superseded by [0067](0067-available-opponents-without-look-ahead.md)
- **Date:** 2026-12-14
- **Decided by:** Peter (wants the rounds close together and the machines busy)
- **Supersedes:** [0042](0042-earliest-waiting-game-holds-room.md) and [0043](0043-every-waiting-game-holds-room.md)

## Context

With available opponents, games within one machine ran far ahead of games between machines, because a game between
machines needs room on both at once (round 76 within llmb against round 7 between the machines). 0042 had the
earliest waiting game hold its room, which did not stop idle engines from playing far ahead. 0043 had every waiting
game hold its room; the holds blocked each other and the dev server played 2 to 3 games at once instead of more
than 20, both machines mostly idle.

A simulation of Peter's setup (9 engines on 12 threads, 8 on 8, two games per encounter, game lengths drawn at
random) gave, as games running at once on average and the most rounds a game started ahead of the lowest one due:

| Rule | Games at once | Rounds ahead |
|---|---|---|
| none (before 0042) | 10.7 | 27 |
| 0042, earliest game holds | 7.4 | 27 |
| 0043, every game holds | 4.3 | 2 |
| look-ahead 1 | 10.0 | 1 |
| **look-ahead 2** | **10.6** | **2** |
| look-ahead 3 | 10.6 | 3 |

With the auto-join share raised to 24 and 18 threads: 23.9 games at once and 21 rounds ahead without a rule,
23.8 and 2 with look-ahead 2.

## Decision

- No game holds room; a game starts when its engines are free and it fits, as before 0042.
- With available opponents a pending game starts only if its round is at most two past the lowest round with a
  pending game that both engines could play now (active entries, both connected). A game that waits for an engine
  that is away holds nobody back; F12's games without the away engine are unchanged.
- An entry whose share of its client is more than one game (the games of its engine that fit the client, divided
  among the client's active entries in running tournaments) may also play games up to that share less one rounds
  past its own lowest open round, and never more than that past the look-ahead's last round, when its opponent may
  too. A challenger with a machine of its own thus still plays a game of each of several rounds at once (F20).
- A pending game whose engine can never fit its client's limits does not count as due.
- Round by round, replacement games and the order of the passes are unchanged.

## Consequences

- The rounds stay within two of each other, and the machines stay almost as busy as without any rule.
- Two is a constant in the code, not a setting. If machines with room for many games each still idle with it,
  the look-ahead becomes a setting.
