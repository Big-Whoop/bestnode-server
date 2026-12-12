# F04: Tournaments

- **Status:** draft
- **Repositories:** server, client, protocol (the spec lives here, in server)
- **Builds on:** F02 (protocol, `link`, arbiter, stored games, static client tokens) and F03 (`live`, game
  SSE, analysis, web UI). F04 is built only after F02 and F03 are merged; where this spec relies on them,
  it relies on their specs as approved.

## Goal

Anyone who opens the BestNode site creates a round robin or double round robin tournament, enters
connected clients, starts it and follows it live: the server plays every pairing on the clients'
machines, with the tournament's time control, MultiPV and Ponder setting, and shows standings, a
crosstable and every game. An engine that lacks a capability the tournament needs cannot enter, and is
withdrawn if it loses it later. Tournaments come before accounts: there is one open UI in which anyone can
do everything, and each client brings exactly one engine.

## Scope

In:

- Server `tournament`: tournaments, entries, capability checks, Berger pairings, scheduling of games onto
  free clients, absence and withdrawal, standings with tie-breaks, persistence in PostgreSQL and recovery
  after a restart.
- HTTP API to create, edit, delete, start and cancel tournaments and to enter and withdraw clients, all
  without sign-in.
- Protocol: MultiPV and Ponder in `assign`, the ponder move in `bestmove`, ponder analysis in `info`.
- Client: one engine per client in networked play, setting MultiPV, pondering.
- `live`: a tournament SSE stream; ponder analysis in the game stream.
- Web UI: tournament list, creation and edit form, tournament page with entries, standings, crosstable and
  rounds; the game page shows ponder analysis and the tournament.
- Tournament PGN download.
- Removing the configured match of F02: every game is a tournament game.

Not in:

- Accounts, owners of tournaments, permissions, spectating permission per tournament, tokens in the
  database: F05. Until then every action is open to anyone who reaches the site.
- Several engines per client: later, with accounts if wanted. Several engines on one machine run as
  several clients, each with its own token.
- Reconnecting into a running game, pausing a game: F06. A lost connection still loses the game in
  progress.
- Swiss, knockout and other formats, opening books as EPD or PGN files, scheduled start times, hardware
  limits: later features.
- Rating lists or Elo across tournaments: later.

## Behaviour

### One engine per client

In networked play a client reports exactly one engine. With several engines configured, the client's
`bestnode.server.engine` names the one it plays; with one configured, that one. A client that has several
engines and no `server.engine`, or names an engine that is not configured, stops at startup naming the
property. The server closes a connection whose `engines` message does not hold exactly one engine with
4004 (one engine per client).

An entrant is therefore a client: it is shown as `<client name> (<engine id name>)`.

### Known clients

The server knows a client by its name, as F02 signs it in: a client listed in `bestnode.clients` with its
token, or, when `bestnode.link.open` is true, any other client that connected with `hello.name` alone. Listed
names always need their token. A client that signed in by name only is known while it is connected and
for as long as it has an entry in a `registering` or `running` tournament.

### Tournament settings

| Setting | Values | Default |
|---|---|---|
| `name` | 1 to 80 characters, unique among tournaments that are not deleted | |
| `format` | `round-robin`, `double-round-robin` | `round-robin` |
| `initialMs`, `incrementMs` | base time 1 s to 6 h, increment 0 to 60 s | 60 s + 1 s |
| `multiPv` | 1 to 8 | 1 |
| `ponder` | true, false | false |
| `access` | `open`, `closed` | `open` |
| `allowedClients` | client names; only for `closed` | empty |
| `maxEntrants` | 2 to 64, optional | none |
| `absentTimeout` | 1 min to 24 h | 10 min |
| `startFens` | list of FENs, optional; each must be legal and not a finished position | start position |

Every setting can be changed while the tournament is `registering`; after the start none can.

### Lifecycle

`registering` → `running` → `finished`; a `running` tournament can end `cancelled` instead. A
tournament in `registering` can be deleted.

- **Create** (`registering`): with the settings above.
- **Enter** a client: only while `registering`. The client must be known (see above), connected,
  not yet entered, allowed (`open`, or named in `allowedClients`), and its engine must pass the capability
  check. `maxEntrants` caps the number of entries.
- **Remove** an entry while `registering`: the entry is gone.
- **Start**: at least 2 entries. The pairings are made and stored; the tournament is `running`. Entries
  need not be connected at the start (see absence).
- **Withdraw** an entry while `running`: its games already played stand, its remaining games are lost by
  forfeit. A game it is playing at that moment is lost by `abandoned`.
- **Cancel** while `running`: games in progress are stopped (`stop` and `end` to both clients, result `*`,
  termination `aborted`, not counted), no new game starts, standings stay as they were; `cancelled`.
- **Finished**: when every game is played, forfeited or void because of a bye.

Each change is logged at INFO with the tournament and the entry.

### Capability check

An engine passes when, for `multiPv` n ≥ 2, it reports a `spin` option `MultiPV` with `max ≥ n`, and, for
`ponder` true, a `check` option `Ponder` (ADR 0012). The check runs when a client is entered and whenever a
client with an active entry in a `registering` or `running` tournament sends `engines`, i.e. on every
connection. If it fails then, or if the engine's `id name` differs from the one at entry, the entry is
withdrawn from running tournaments (as above) and removed from registering ones, with the reason stored
and shown.

### Pairings

Berger tables. With an odd number of entries a bye is added; the entry paired with the bye sits out that
round and gets no points. n entries (even, bye included) give n − 1 rounds of n/2 pairings; the entries
are numbered in the order they were entered.

- Round robin: one game per pairing, colours from the Berger table.
- Double round robin: two games per pairing, played back to back, the second with colours swapped.

Start positions: round k uses `startFens[(k − 1) mod size]`; both games of a double round robin pairing use
the same position. Without `startFens`, every game starts from the start position.

Each game is identified as round.board.game (`3.2.1`), which is also its PGN `Round`.

### Scheduling

A client plays at most one game at a time. Whenever a game ends, an entry connects, or the tournament
starts, the scheduler walks the pending games in order (round, board, game) and starts every game whose
two clients are connected and free. Games of different rounds may run at the same time, and games on
different machines run in parallel. The game itself is the F02 arbiter with the tournament's time control,
start position, MultiPV and Ponder setting.

Several running tournaments share the clients: a client entered in two tournaments still plays one game at
a time; tournaments are served in the order they were started.

### Absence

An entry whose client is not connected while its tournament is `running` and it has pending games is
absent. If it stays absent for `absentTimeout` in one stretch, it is withdrawn (as above) with the reason
"absent". Reconnecting earlier ends the absence and its games are played as normal. Losing the connection
during a game loses that game by `abandoned` (F02) and starts the absence.

### Results and standings

A played game scores 1, ½ or 0. A forfeit scores 1 for the present side and 0 for the withdrawn one; both
withdrawn scores 0 for both. Forfeits create no game and no PGN.

Standings are ordered by:

1. points;
2. Sonneborn-Berger (sum of the points of the opponents beaten, plus half the points of those drawn,
   forfeits included);
3. direct encounter: points in the games among the tied entries, if all of them met equally often;
4. number of games won on the board (forfeits not counted);
5. otherwise the place is shared.

The crosstable shows each entry's results against each other entry per game, with forfeits as `+`/`−`.

### Persistence and restart

A Flyway migration adds:

- `tournament`: id (UUID), the settings, status, `created_at`, `started_at`, `ended_at`.
- `tournament_entry`: tournament, client name, engine `id name` at entry, entry number, status
  (`active`, `withdrawn`), withdrawal reason and time.
- `tournament_game`: tournament, round, board, game number, white and black entry (or bye), start FEN,
  status (`pending`, `playing`, `played`, `forfeit`, `bye`), result, the `game` id when played.
- `game` gets `tournament_id` and `round` (the `3.2.1` label).

The tournament state lives in PostgreSQL; the scheduler is a `Lifecycle` that reads it at start. After a
server restart, running tournaments continue: a game that was `playing` is marked `aborted` in `game` (not
counted) and its `tournament_game` goes back to `pending`, so it is replayed. Absence timers start again
from the restart.

### Protocol

The next minor version of `protocol` (after F02 and F03) adds, all optional for older peers to ignore:

| Message | Field | Meaning |
|---|---|---|
| `assign` | `multiPv` | 1 to 8; the client sets `MultiPV` to it if the engine has the option |
| `assign` | `ponder` | the client pondering on or off; it sets `Ponder` if the engine has the option |
| `assign` | `tournament` | name and `round` label, for logging |
| `bestmove` | `ponder` | the engine's ponder move in UCI notation, optional |
| `info` | `ponder` | true for analysis made while pondering; its ply is the ply after the ponder move |

The server checks that `assign` only goes to clients that passed the capability check; the client checks
again and answers `end` if the engine does not have the option.

### Client: pondering

With `ponder` true and a `bestmove` that carries a ponder move:

1. After sending `bestmove`, the client writes `position ... moves ... <best> <ponder>` and
   `go ponder wtime btime winc binc` from the clocks of the last `go` (the mover's time less what its move
   took, plus its increment).
2. On the next `go`: if its moves are the previous ones plus the ponder move, the client writes `ponderhit`
   and measures `engineTimeMs` from writing `ponderhit` to reading `bestmove`. Otherwise it writes `stop`,
   discards the `bestmove` that follows, then writes the new `position` and `go` as in F02.
3. `stop` or `end` from the server while pondering: it writes `stop` and discards the `bestmove`.
4. `info` while pondering is sent with `ponder` true, throttled like all `info`.

Without a ponder move, or with `ponder` false, the client does not ponder. Every line is still built from
typed, checked fields (ADR 0004).

### Server: MultiPV and ponder analysis

The analysis of F03 keeps up to `multiPv` lines per side. Ponder analysis is accepted only from the side
that just moved, for the ply after its ponder move, and only while that ponder move is the expected reply;
its PVs are validated from the position after the ponder move. It is streamed to spectators but neither
drawn as arrows nor stored with a move.

### HTTP API

All under `/api`, JSON, without sign-in. Validation errors answer 400 with the field and reason; actions
not allowed in the current status answer 409.

| Method and path | Purpose |
|---|---|
| `GET /api/clients` | known clients: name, how it signed in (token or name), connected, engine `name`, `id name`, `MultiPV` max, `Ponder` |
| `GET /api/tournaments?status=` | list, newest first: name, format, time control, status, entry count |
| `POST /api/tournaments` | create; returns the tournament |
| `GET /api/tournaments/{id}` | settings, status, entries, games with results, standings, crosstable |
| `PUT /api/tournaments/{id}` | edit while `registering` |
| `DELETE /api/tournaments/{id}` | delete while `registering` |
| `POST /api/tournaments/{id}/start` | start |
| `POST /api/tournaments/{id}/cancel` | cancel while `running` |
| `POST /api/tournaments/{id}/entries` | enter a client (`{client}`); 422 with the reason when the check fails |
| `DELETE /api/tournaments/{id}/entries/{client}` | remove while `registering`, withdraw while `running` |
| `GET /api/tournaments/{id}/pgn` | all played games as one PGN, in round order |
| `GET /api/tournaments/{id}/events` | SSE, below |

`GET /api/games` gains a `tournament` filter, and game headers carry the tournament id, name and round.
The PGN of a tournament game has `Event` the tournament name and `Round` the label.

### Tournament SSE stream

As in ADR 0006, with the same heartbeat and replaying state as the game stream:

| Event | When | Data |
|---|---|---|
| `snapshot` | first event for every subscriber | everything `GET /api/tournaments/{id}` returns |
| `entry` | an entry is added, removed or withdrawn, or connects or disconnects | the entry |
| `status` | the tournament starts, finishes or is cancelled | status and times |
| `pairing` | at the start | all games with round, board, colours, start FEN |
| `gameStarted` | a game starts | the tournament game and the `game` id |
| `result` | a game ends, is forfeited or aborted | the tournament game with result and termination |
| `standings` | after every `result` and withdrawal | standings and crosstable |

`snapshot`, `entry` and `status` join the tournament events of ADR 0006; the build pull request updates it.

### Web UI

- **Tournaments** (`/tournaments`, linked from the header; the home page lists running tournaments above
  the games): name, format, time control, MultiPV, Ponder, status, entries.
- **New tournament** and **Edit** (`/tournaments/new`, `/tournaments/{id}/edit`): a form with the
  settings, validated in the browser and on the server; `allowedClients` picked from the known
  clients or typed as names.
- **Tournament page** (`/tournaments/{id}`), live over the tournament stream:
  - settings and status, with buttons for the actions the status allows (enter, remove, withdraw, edit,
    delete, start, cancel); delete, withdraw and cancel ask for confirmation;
  - entering: a list of the known clients with their engine, whether they are connected, and why one
    cannot enter (not connected, not allowed, lacks MultiPV ≥ n, lacks Ponder, already entered);
  - entries with connection state, absence time and withdrawal reason;
  - standings with points, Sonneborn-Berger, wins, games played;
  - crosstable;
  - rounds with every game: colours, status, result, a link to the running or finished game;
  - PGN download.
- **Game page** (F03): shows the tournament and round with a link back; with MultiPV the analysis panel
  and arrows show up to n lines; with pondering, the panel of the side that just moved shows "pondering on
  <SAN>" with its lines, without arrows.

### Configuration

The F02 `bestnode.match` block is removed. New on the server:

```yaml
bestnode:
  tournament:
    default-absent-timeout: 10m
    max-entrants: 64        # upper bound for the setting
```

New on the client: `bestnode.server.engine` (see above).

### Where the code lives

Server:

| Package | Content |
|---|---|
| `tournament` | tournaments, entries, capability check, Berger pairings, scheduler `Lifecycle`, absence, standings, repositories, `/api/tournaments`, `/api/clients` |
| `game` | from F02; plays a game it is given, with MultiPV and Ponder settings; no longer has the match |
| `live` | tournament stream next to the game stream; ponder analysis |
| `link` | one engine per client (4004), the new protocol fields |

`tournament` depends on `game`, not on `link`; it learns about connected clients and their engines through
the interfaces `game` owns for this since F02, and `game` does not depend on `tournament`. ArchUnit rules
check both directions. `live` depends on `tournament` and `game`, not on `link`.

Client: `link` reports the one engine; `play` sets `MultiPV` and `Ponder` and ponders.

## Acceptance criteria

1. Berger pairings for 2 to 9 entries (byes included): every pair meets once (twice with swapped colours
   in a double round robin, back to back), nobody plays twice in a round, colours are balanced as in the
   Berger table, start positions follow `startFens` per round.
2. The capability check refuses entering for MultiPV n ≥ 2 without a `MultiPV` option or with `max < n`,
   and for Ponder without a `Ponder` option; it passes otherwise. On a new connection, a lost capability or
   a changed `id name` withdraws the entry from running and removes it from registering tournaments.
3. Entering is refused (422 or 409 with the reason) for a client that is unknown, not connected, not
   allowed in a closed tournament, already entered, beyond `maxEntrants`, or after the start.
4. Settings are validated (each range and FEN in the table), editable only while `registering`; start
   needs 2 entries; delete only while `registering`; cancel only while `running`.
5. Scheduling: with four entries on four test clients, games of a round run in parallel, no client plays
   two games at once, later games start as clients become free, and the tournament finishes with every
   game played and stored with its tournament and round.
6. A client entered in two running tournaments plays one game at a time.
7. Absence (virtual time): an entry disconnected for `absentTimeout` is withdrawn, its remaining games are
   forfeits for the opponents, played games stand; reconnecting earlier keeps it in. A lost connection
   during a game loses it by abandonment.
8. Standings: points, Sonneborn-Berger, direct encounter, wins and shared places, with forfeits and byes,
   are correct for prepared result sets, including ties that each tie-break resolves.
9. After a restart of the server with a running tournament (test with the embedded database), the
   tournament continues; the interrupted game is `aborted` and replayed; finished games stand.
10. Cancel stops running games with `*`/`aborted`, starts none, and keeps the standings.
11. Protocol: the new fields round-trip through JSON and older messages without them still parse. The
    server closes a client reporting zero or two engines with 4004.
12. Client: `assign` with `multiPv` 3 sets `MultiPV` to 3; with `ponder` true it sets `Ponder`. With the fake
    engine: after `bestmove` with a ponder move it writes `position ... <best> <ponder>` and `go ponder`; a
    `go` with the ponder move gives `ponderhit` and `engineTimeMs` measured from it; another move gives
    `stop`, the discarded `bestmove`, then `position` and `go`; `stop` and `end` while pondering stop it.
    Ponder `info` is sent with `ponder` true.
13. Client: several configured engines without `server.engine`, or an unknown `server.engine`, stop it at
    startup naming the property.
14. Server analysis: up to `multiPv` lines are kept; ponder analysis is accepted only for the ponder move's
    position from the side that just moved, streamed with its flag and not stored.
15. API and SSE: every endpoint answers as described, including 400, 404, 409 and 422; a tournament
    subscriber gets a `snapshot`, then `pairing`, `gameStarted`, `result`, `standings`, `entry` and
    `status` in order (StepVerifier).
16. The tournament PGN contains every played game in round order, `Event` and `Round` set, and chesslib
    reads it back.
17. UI logic (Vitest): applying tournament events to the page state, which actions a status allows, why a
    client cannot enter, crosstable and standings rendering from data, the ponder panel.
18. `tournament` does not depend on `link`; `game` does not depend on `tournament`; `live` does not
    depend on `link`. The F02 match and its configuration are gone.
19. `./gradlew build` is green in CI in both repositories, with all ArchUnit rules unchanged or added to,
    and no test disabled.
20. By hand: a double round robin of three entries (three clients, Stockfish if available, otherwise the
    fake engine) with MultiPV 2 and Ponder on, created, entered, started and followed in the browser to
    the end, described in `verification.md` with screenshots and the tournament PGN.

## Decisions

- Tournaments come before accounts. Until F05 the UI and API are open: anyone who reaches the site can
  create, change, start, cancel and delete tournaments and enter any known client. A BestNode server
  without accounts is therefore meant for a trusted network; the README of the build says so. F05 adds
  owners and permissions on top of the same API.
- On an open server (`bestnode.link.open`), a name is not proof of identity: anyone can connect under a
  name that is not in `bestnode.clients`. `allowedClients` of a closed tournament is therefore only
  binding for clients with a token; F05 replaces names with accounts.
- One engine per client for now. An entry is a client, which keeps entering, scheduling ("one game at a
  time per machine") and the capability check simple; several engines on one machine run as several
  clients.
- Clients are entered from the UI, not from the client's configuration: the client only connects and
  plays, the server decides everything else, as since F02.
- The configured match of F02 is removed; the arbiter stays, and every game is a tournament game.
- Berger tables, double round robin games back to back with the same start position, so that each pairing
  plays both colours of the same position.
- Scheduling is greedy across rounds: a game starts as soon as both its clients are free. This finishes
  tournaments sooner on clients of different speed; standings are only final at the end anyway.
- An absent entry is withdrawn after `absentTimeout` instead of losing one game per timeout: it keeps the
  rule simple and matches the withdrawal on a lost capability (ADR 0012). Reconnecting into a game and
  pausing remain F06.
- A changed engine `id name` on reconnect withdraws the entry, so a tournament is played by the engine
  that entered it.
- Pondering is done by the client from the ponder move of its own `bestmove`; the server only learns the
  ponder move to label the ponder analysis. Clocks are unchanged: the opponent's clock runs while the engine
  ponders, and `engineTimeMs` starts at `ponderhit`.
- Ponder analysis is shown, not drawn and not stored: it is about a position that may never appear.
- Tie-breaks: Sonneborn-Berger, direct encounter, wins; forfeits count for points and Sonneborn-Berger
  but not as wins.
- Restart: tournament state is in PostgreSQL; a game interrupted by a restart is replayed rather than
  adjudicated.
- MultiPV is capped at 8, the size of the arrow palette of F03.

## Open questions

None. Answered by Peter on 2026-12-12: tournaments before accounts, renumbered F04 (accounts F05); one open
UI in which anyone can do everything; one engine per client, several clients for several engines; start by
hand, Berger pairings, double round robin back to back, one game per client at a time; absence timeout,
withdrawal with forfeits, replay after restart; settings as in the table, opening books later; pondering
in the client; standings with Sonneborn-Berger, direct encounter and wins; a tournament page with
standings, crosstable and rounds, live over SSE, with PGN download; edit and delete before start, cancel
while running.
