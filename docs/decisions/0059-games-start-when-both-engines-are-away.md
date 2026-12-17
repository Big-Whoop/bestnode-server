# 0059: A game starts even when both engines are away; replacement games wait 15 minutes at most

- **Status:** accepted
- **Date:** 2026-12-16
- **Decided by:** Peter (2026-12-16, "Starten, die Uhr entscheidet")
- **Changes:** F12 ("When both engines are away, the game waits"), F06 (replacement games wait for both clients)

## Context

Peter (2026-12-16): "Turniere warten zu lange auf disconnected engines." On play.bestnode.org a round-by-round
tournament had stood still for eight hours: its round 5 held a game between two engines of one client that had
gone away, and F12 let such a game wait until one of them was back. Every later round waited behind it. A
replacement game (F06) likewise waited for both clients for good, so a client that never came back after a server
restart held its tournament as well.

## Decision

- A due game whose engines are **both** away starts all the same: white's clock runs, and if nobody comes back,
  white loses on time, as any side whose flag falls (F12: the clock is the only limit). There is no new result
  such as a double forfeit.
- Round by round, it starts when its round is released. With available opponents, it starts once no other open
  game of the tournament has an engine that is there, so that it holds nobody back and costs nobody a game they
  could have played.
- A replacement game (F06) waits for its engines only during `REPLACEMENT_GRACE` (15 minutes; Peter, 2026-12-16, after first 1 minute) after the server's start,
  since the server's outage is charged to no one; after that it starts without an engine that is away, and that
  engine's clock runs, as with a pending game. It still comes first, as F06 has it, in both round modes.
- The same holds for every other due game (Peter, 2026-12-17: after a restart the clock of a client to move ran
  although it should have waited): during those 15 minutes no game starts without an engine whose client has not
  been back since the server's start. An engine that was back and went away again is away as F12 has it.
- While a tournament is paused after current moves (F24), no game starts without an engine: it would be held until
  that engine is back. It starts when the pause is lifted.
- The arbiter no longer needs one ready side to begin: when both sides are away, white's clock starts once the
  game is no longer held for its followers, and nobody is late for `ready`.

## Consequences

- A tournament never waits for an away engine longer than that engine's own clock.
- When both engines are away, black gets the point if nobody returns. Peter accepted that over a new 0-0 result.
