# F12: Disconnects on the clock

- **Status:** built
- **Repositories:** server, client (the spec lives here, in server). The protocol does not change.
- **Builds on:** F02 (lag compensation, ADR 0014), F04 (absence), F06 (interrupted games, reconnecting) and
  F11 (round modes). Replaces F04's absence timeout and F06's handling of a lost client.

## Goal

A lost connection costs an engine nothing but its own clock (Peter, 2026-12-12): "the absence timeout only
ticks on one's own time forfeit. If the engine manages to send a bestmove before its clock runs out on every
move, it may disconnect as often as it likes." An entry is no longer withdrawn for being away, a game is no
longer stopped and waiting for a resume because a client was away, and a move the engine made in time is not
lost because the connection dropped while it was being sent. What protects the clocks against a client that
reports less time than it used is a tolerance budget of 5 % per side and game, which F06 misread as a waiting
window.

## Scope

In:

- Server: the **tolerance budget** in the arbiter, extending ADR 0014.
- Server: a game goes on while a client is away; only the flag decides.
- Server: a game that is due starts even when an engine is away, and its clock runs.
- Server: no absence withdrawal; the setting `absentTimeout` goes away.
- Server: F06's resume and `overtime` go away; replacement games after a server restart stay.
- Client: it keeps its engines and the games they play across a lost connection, and sends a `bestmove` that
  it could not send at once after it is signed in again.
- Web UI: the absence and resume parts go; the game page shows that a side is away.

Not in:

- Withdrawing an entry by hand: stays (F04).
- Several server instances; moving a game to another client.

## Behaviour

### Words

- **Server time** of a move: from writing `go` to reading `bestmove`, as the server measures it (F02).
- **Engine time** of a move: `engineTimeMs`, the client's own measurement from writing `go` to the engine to
  reading its `bestmove` (F02, protocol unchanged).
- **Disagreement** of a move: server time − engine time − the lag credit of ADR 0014, never below 0. It is
  what the network and a lost connection added beyond the usual round trip.

### The tolerance budget

**How large the budget is** (decided by Peter, 2026-12-12). A fixed 5 % of the base time is too generous at the
end of a game, 5 % of the remaining time too harsh, and the increment matters too (Peter, 2026-12-12).
Lichess solves the same problem for human players with a refilling quota (scalachess `LagTracker`): each
player has a quota that every move refills by a fixed gain and that each compensation empties; it starts at
3 gains, is capped at 7 gains, and the gain is `min(1 s, 0.4 % × estimate + 150 ms)`, where
`estimate = base + 40 × increment`, Lichess's estimate of a game's length. The flag also waits for the quota
(at most 2 s). Lichess gives the opponent nothing.

The budget here is that bucket, sized by Peter's 5 % of an **average move** (Peter, 2026-12-12: a budget of
two whole average moves at the start "does not feel right"):

- **gain** `5 % × average move`, where `average move = (base + 40 × increment) / 40`;
- the budget **starts** at 3 gains, is **refilled** by one gain after every move of the side and is
  **capped** at 7 gains, as at Lichess;
- a move uses at most what the budget holds at its `go`.

So the budget melts when a side keeps being late and grows back when it is punctual, but never stays at zero.
A side that is late on every move gains at most 5 % of its moves' time, plus the start. A connection that
drops for longer than the budget costs the side the rest on its clock, which it may well survive.

| Time control | Average move | Gain | Start | Cap | Lichess: gain / start / cap |
|---|---|---|---|---|---|
| 1 min + 0 | 1.5 s | 75 ms | 225 ms | 525 ms | 0.39 / 1.17 / 2.73 s |
| 60 s + 1 s | 2.5 s | 125 ms | 375 ms | 875 ms | 0.55 / 1.65 / 3.85 s |
| 3 min + 2 s | 6.5 s | 325 ms | 975 ms | 2.275 s | 1 / 3 / 7 s |
| 5 min + 0 | 7.5 s | 375 ms | 1.125 s | 2.625 s | 1 / 3 / 7 s |

Share (5 %), moves (40), start (3) and cap (7) are configuration (`bestnode.arbiter.tolerance.*`), so they
can be tuned after the first tournaments. The lag credit of ADR 0014 stays as it is, free and not passed on; the budget deals with the
disagreement beyond it. Per move of a side (Peter, 2026-12-12):

1. **The engine's measurement is granted while the budget lasts.** The side pays its disagreement from its
   budget, as far as the budget reaches, and its clock is charged only the rest of the server time. If the
   budget does not cover it all, what is left of the budget is still credited, and only then is it decided
   whether the flag had fallen.
2. **The punctual side gets the late side's credit on its clock.** What the side paid from its budget is
   added to the opponent's clock, less what the side itself had received from the opponent's move just
   before: that part only takes back the earlier credit. So when both are late, the less late one keeps the
   difference, and each pays only its own lateness from its budget. Pondering plays no part.

Peter's examples, which are tests (lag credit 0):

| # | Situation | Late side | Opponent |
|---|---|---|---|
| 1 | Both late. White: engine 1000 ms, server 1150 ms. Black, after it: engine 1000 ms, server 1050 ms. | White pays 150 ms from its budget, is charged 1000 ms, and gets nothing on its clock. Black pays 50 ms, is charged 1000 ms. | Black gets 150 ms with white's move and gives back 50 ms with its own: net 100 ms. |
| 2 | White has 1000 ms left; engine 850 ms, server 1050 ms. | White pays 200 ms, is charged 850 ms, its flag does not fall, 150 ms left. | Black gets 200 ms. |
| 3 | White has 1000 ms left; engine 500 ms, server 750 ms. | White pays 250 ms, is charged 500 ms. | Black gets 250 ms. |

A client that reports less engine time than it used gains nothing beyond its 5 %, and the opponent is paid
for the wait. The flag falls `remaining + lag credit (ADR 0014) + budget left` after `go`, unless a
`bestmove` came first, so a late `bestmove` within the budget is not too late. Every move records what it
paid (`toleranceMs`) and what it gave the opponent (`creditMs`), next to `lagCreditMs`, for spectators and
later analysis; the game page shows the budget left per side. Replacement games after a server restart start
with a budget at its start (3 gains).

### A client that is away during a game

- The game goes on. The away side's clock runs while it is to move, as always; when the opponent is to move,
  the opponent plays on and its move waits for the away side.
- The client signs in again (F06 reconnecting) and gets its seat back (`assign` with the same `gameId` and
  `color`). Its engine was never stopped (see "Client"), so it sends the `bestmove` it holds, or goes on
  searching, or gets the opponent's move with the next `go`.
- If the flag falls first, the away side loses on time, as any side that runs out of time; a draw by
  insufficient material against the flag stays a draw (F02).
- F06's window (5 % of the remaining time), its stopped games, the Resume button, the endpoint
  `POST /api/tournaments/{id}/pairings/{label}/resume` and the setting `overtime` go away.

### A client that is away between games

- No absence timer, no withdrawal for being away. `absentTimeout` goes away from the settings, the form and
  `bestnode.tournament.default-absent-timeout`; stored settings that still carry it are read and ignored.
- A game is **due** when it would start if both engines were there: round by round, when its round is
  released and the present engine is free and within its client's limits; with available opponents, when the
  present engine is free and within its limits and nothing else is left that it could play (Peter,
  2026-12-12).
- A due game whose engine is away **starts without it**: the present side gets `assign` and plays as usual;
  the away side's clock runs from the moment it is to move. If the away client comes back in time, it gets
  `assign` and `go` with the clocks as they are; otherwise it loses on time. When both engines are away, the
  game starts all the same and white's clock runs; with available opponents only once no other open game has an
  engine that is there (ADR 0059, 2026-12-16; it waited before).
- An engine that is away does not count against its client's limits.

### Server restart

Unchanged from F06: running games are interrupted by the server, stored, and continued first as replacement
games from their position when both clients are back. The server's outage is charged to no one. A client that is
not back 15 minutes after the server's start no longer holds its replacement game: it starts without it, and its
clock runs (ADR 0059). The same 15 minutes hold for every other game: none starts without an engine whose client has not been
back since the server's start, so that its clock does not run while it is still on its way back (Peter, 2026-12-17).

### Upgrade

Pairings that F06 left `interrupted` waiting for a resume become replacement games at the first start after
the upgrade: they continue from their stored position with both clocks as stored, and start like the
replacement games of a server restart.

### Client

- When the connection is lost, the client keeps its engines and the games they are playing. An engine that is
  searching goes on; the `bestmove` it gives is kept, with its engine time, until the client is signed in again,
  and is sent then. An engine that is pondering goes on pondering (this reverses F06's "the client keeps no
  engine across a lost connection", Peter, 2026-12-12).
- When the server assigns the seat again after the sign-in, the client keeps the running engine instead of
  starting a new one; a seat that is not assigned again within 30 s after the sign-in ends, and its engine
  quits.
- A disconnect from the web UI still quits the engines; so does stopping the client.

### Web UI

- Game page: "white's client is away" while it is, with that side's clock running; the tolerance budget left
  per side next to the clocks.
- Tournament page and form: no absence time, no overtime, no Resume button; an entry that is away shows
  "away since 21:15" instead of an absence countdown.

## Acceptance criteria

1. Arbiter, virtual time: Peter's three examples give exactly the charges, budgets and credits of the table,
   with pondering on and off alike.
2. A disagreement larger than the budget left: the rest of the budget is credited, the remainder charged, and
   then the flag is decided; the flag falls at remaining + lag credit + budget left, not earlier.
3. A client that loses its connection while its engine searches and signs in again before its flag falls
   gets its move accepted with the engine time it reports, within the budget; one that does not come back
   loses on time.
4. A client away during the opponent's turn gets the opponent's move with `go` after it is back; the game was
   never stopped.
5. No entry is withdrawn for being away, however long; `absentTimeout` is gone from settings, API and form;
   old stored settings still load.
6. Round by round: a released game whose engine is away starts, the away side's clock runs and it loses on
   time; the next round follows.
7. Available opponents: an away engine's game starts only when the present engine has nothing else left.
8. A server restart still continues running games as replacement games; F06 pairings waiting for a resume
   become replacement games after the upgrade.
9. Client: a lost connection keeps the engine and the game; a `bestmove` produced while away is sent after the
   sign-in with its engine time; the re-assigned seat keeps the running engine; a seat not re-assigned within
   30 s ends; a disconnect from the UI quits the engines.
10. `./gradlew build` green in both repositories; rules unchanged; no test disabled.
11. By hand with Stockfish: a client cut off for a few seconds mid-search plays on and keeps its move; a client
    stopped for good loses its games on time and the tournament finishes.

## Decisions

- **The clock is the only limit** for an engine that is away, during a game and between games (Peter,
  2026-12-12).
- **5 % tolerance budget per side and game** for disagreement between client and server time, on top of
  ADR 0014's lag credit, paid by the late side and credited to the punctual one (Peter, 2026-12-12); ADR 0022 records it and amends ADR 0014 and ADR 0021 (F06's window).
- Replacement games after a server restart stay, because the server's outage must cost no one.

## Open questions

None.
