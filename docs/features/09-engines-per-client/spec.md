# F09: Several engines per client, with limits

- **Status:** approved
- **Repositories:** server, client, protocol (the spec lives here, in server)
- **Builds on:** F04 (tournaments, scheduling, capability check, protocol 0.3) and the WDL change (protocol
  0.4, ADR 0018). Built before F05 (accounts), decided by Peter on 2026-12-12.

## Goal

A client brings all the engines of its machine and says how much of the machine they may use at once: how
many engines it announces, how many it keeps loaded and how many may search at the same time. The server
schedules tournament games so that no client ever exceeds its limits. With the defaults (unlimited, 2, 1) a
machine plays one game at a time, also when several of its engines are entered in a tournament, so that its
engines never share the hardware with each other and results are not distorted. Two engines of the same
client may play each other, but only without pondering. This replaces "one engine per client" of F04
(ADR 0016) with ADR 0019.

## Scope

In:

- Client: several engines in networked play; the limits `announced`, `loaded` and `busy`; refusing an
  assignment beyond them.
- Protocol 0.5: the limits in `engines`.
- Server `link`: several engines per client, limits checked on sign-in.
- Server `tournament`: an entry is an engine of a client; the capability check covers the limits; scheduling
  respects them across all running tournaments; the migration of existing entries.
- API, tournament stream and web UI: entries and known clients per engine.

Not in:

- Keeping engines loaded between games (warm engines): the client unloads every engine at the end of each
  game and starts it for the next (Peter, 2026-12-12). `loaded` limits how many run at the same moment.
- Limits the server or a tournament imposes on clients (a hardware frame per tournament, threads, hash):
  the later hardware-limits feature. Here the client's owner declares how its machine may be used.
- Checking that a client tells the truth about its machine. Several clients on one machine still share it;
  the client's README says that one machine should run one client.
- Reconnects (F06), accounts and engines in the database (F05).

## Behaviour

### Client configuration

```yaml
bestnode:
  engines: [...]            # as since F01
  server: {url: ..., name: ..., token: ...}   # as since F02
  limits:                   # of the machine, so not per server
    announced:              # how many engines are announced; empty = all configured
    loaded: 2               # how many engine processes may run at the same time
    busy: 1                 # how many engines may search (or ponder) at the same time
```

- `announced`: the client announces the first `announced` engines of `bestnode.engines`, in the order they
  are configured; the others are logged at INFO as not announced. Empty means all. At least 1.
- `loaded`: at least 1. An engine is loaded from the start of its process to its exit.
- `busy`: at least 1 and at most `loaded`. An engine is busy from `go` (or `go ponder`) to its `bestmove`.
- `bestnode.server.engine` of F04 is removed: every announced engine plays.

A value out of range stops the client at startup naming the property. On startup the client describes the
announced engines one after the other (handshake, options, quit), so it never has more than one loaded then.

### Protocol 0.5

`engines` gains an optional `limits` object, which an older server ignores:

| Field | Meaning |
|---|---|
| `limits.loaded` | the client's `loaded` |
| `limits.busy` | the client's `busy` |

The server treats a client without `limits` (protocol 0.4 and older, which report one engine) as
`loaded` 1 and `busy` 1, which is the behaviour of F04: one game at a time. `announced` is not sent; it is
the length of the list.

The server closes a client with 4004 (invalid engines) when it reports no engine, two engines with the same
name, more than `bestnode.link.max-engines-per-client` (default 64) engines, or limits out of range
(`loaded` < 1, `busy` < 1, `busy` > `loaded`). Several engines are no longer a reason to close.

### What a game costs a client

The server counts for each game, per client:

- **loaded:** the number of seats the client holds in the game (1, or 2 when both engines are its own);
- **busy:** the number of seats, except that a game between two of its own engines **without** pondering
  costs 1, because its engines take turns. With pondering both engines search at once, so it costs 2.

A client may hold games only while the sums over all its running games stay within its `loaded` and `busy`.
With the defaults (2, 1) that is exactly one game at a time: either one of its engines against another
client's, or two of its own engines against each other without pondering.

Examples with defaults:

| Client A has entered | Tournament | A at most plays |
|---|---|---|
| 8 engines | no ponder | 1 game at a time; its engines also meet each other |
| 2 engines | ponder | not possible: the second entry is refused (needs `busy` ≥ 2) |
| 1 engine | ponder | 1 game at a time, pondering |

With `loaded` 4 and `busy` 2, A plays two games against other clients at once, or one game between two of
its own engines with pondering, or one of its own pairings without pondering next to a game against
another client.

### Entries

An entry of a tournament is now an **engine of a client**, identified by client name and engine name (the
name in the client's configuration). `POST /api/tournaments/{id}/entries` takes `{client, engine}`;
`DELETE /api/tournaments/{id}/entries/{client}/{engine}` removes or withdraws one. Everything F04 says about
entries (known clients, connected, allowed in a closed tournament by client name, `maxEntrants`, absence)
applies per engine; the entries of one client become absent and present together.

The display name becomes `<client>/<engine> (<id name>)`, in PGN, the UI and messages to the opponent (see
open question 1).

### Capability check

In addition to MultiPV and Ponder (ADR 0012), an engine cannot enter when, counting the active entries of
its client in this tournament including itself:

- there would be two or more and the client's `loaded` is 1 (its engines could never meet); or
- there would be two or more, the tournament ponders, and the client's `busy` is 1.

The UI shows these reasons like the others ("A allows only 1 busy engine; two of its engines cannot meet
with pondering").

The check runs again, as in F04, when a client sends `engines` and when the settings change while
`registering`. An entry whose engine is no longer announced, lacks a capability, has another `id name`, or
no longer fits the limits is withdrawn from running tournaments and removed from registering ones, with
the reason. When the limits no longer fit, the client's entries are kept in the order they entered and the
later ones go.

### Scheduling

As in F04, greedy across rounds and across running tournaments in the order they started, with "both
clients free" replaced by "the game's cost fits both clients' remaining `loaded` and `busy`" (one client
when both engines are its own). An entry still plays at most one game at a time.

### Persistence

A Flyway migration adds `engine` to `tournament_entry` and makes (tournament, client, engine) its key; the
pairings refer to entries by both. Existing entries get no engine name: at the next connection of their
client, an entry without engine name binds to the client's only announced engine, or, with several, to the
one whose `id name` equals the stored one if exactly one does; otherwise it is withdrawn (or removed) with
the reason "engine not identifiable".

### HTTP API, stream and UI

- `GET /api/clients`: per client its name, how it signed in, connected, `limits`, and its engines, each with
  name, `id name`, `MultiPV` max and `Ponder`.
- Entries in `GET /api/tournaments/{id}` and in the `entry`, `pairing` and other stream events carry
  `client` and `engine`.
- Tournament page, entering: the known clients' engines grouped by client, with the client's limits and the
  reason one cannot enter. Entries, standings, crosstable and rounds show the display name.
- The home page and the client list show for each connected client its limits.

### Game start

Unchanged since F02 (ADR 0015): after `assign` each seat's engine is started and its handshake run, and the
server starts the clock only after the `ready` of both seats, within `bestnode.arbiter.ready-timeout`. This
matters more now that every engine loads for every game, and it needs no protocol change.

### Client: playing several seats

The client plays every seat it is assigned with the engine `assign.engine` names, one process per seat as
since F02. Before starting the process it checks the assignment against its own count of loaded and busy
engines with the same cost rules; an assignment that does not fit is answered with `end` ("over the client's
limits"), which the server treats as the engine failing. The server never sends one; the check guards the
machine against a server that does not respect the limits.

### Migrating Peter's clients

Today twelve clients run on one machine, one per engine, and can play up to six games at once on it. After
F09 they become one client (for example `bestnode.server.name` the machine's name) with the twelve engines
in an `application.yml` and the default limits; the old per-engine start scripts are replaced by one. The
dev server keeps running older clients as `loaded` 1, `busy` 1, so server and clients can be updated in any
order. Old entries bind to the new client's engines only if the client name stays; otherwise they are
entered again (the dev server's tournaments are test data). lc0 on the GPU may stay a separate client if
its CPU use is acceptable next to the others; that is a choice for the machine's owner, not the code.

### Where the code lives

Server: `link` (several engines, limits, 4004), `game` (`Lobby` and `Player` per engine, the client's limits
in the lobby), `tournament` (entries per engine, the cost rules in the capability check and the scheduler,
migration), `live` and the frontend (entries and clients per engine). The package dependencies of F04 stay.

Client: `link` (limits in `engines`, all announced engines), `play` (several seats, the limit check).

## Acceptance criteria

1. Protocol: `engines` with and without `limits` round-trips through JSON; 0.4 messages still parse.
2. The server accepts a client with several engines and limits; it closes with 4004 a client with no engine,
   duplicate engine names, more than `max-engines-per-client` engines, or limits out of range. A client
   without `limits` is treated as 1/1.
3. Cost rules (unit tests): one seat costs 1/1; both seats of one client cost 2 loaded and 1 busy without
   ponder, 2 and 2 with ponder.
4. Capability check: a second engine of a client with `loaded` 1 is refused; with `busy` 1 it is refused for
   a pondering tournament and accepted otherwise; turning ponder on while `registering` removes the later
   entry; a reconnect with lower limits or without an entered engine withdraws or removes the later entries
   with the reason.
5. Scheduling (state machine tests): with defaults, a client with four engines in a round robin with two
   other clients never holds more than one game, its own pairings are played, and the tournament finishes;
   with `loaded` 4 / `busy` 2 it holds two games at once but never more; limits hold across two running
   tournaments; an older client (no `limits`) plays one game at a time.
6. Migration: entries from before bind to the only engine, or by `id name`, or are withdrawn as described
   (embedded database test).
7. API and stream: entering and withdrawing by client and engine, 400/404/409/422 as in F04; entries carry
   client and engine; `GET /api/clients` lists limits and engines.
8. Client: announces all engines, or the first `announced`; out-of-range limits stop it naming the property;
   two seats of one game are played by two processes; an assignment beyond `loaded` or `busy` is answered
   with `end` (fake engine).
9. UI logic (Vitest): entering list grouped by client with the new reasons; display names.
10. `./gradlew build` is green in CI in both repositories, ArchUnit rules unchanged or added to, no test
    disabled.
11. By hand, with Stockfish: one client with three engines (Stockfish with different settings) and two
    clients with one engine each; a double round robin without ponder in which the three-engine client
    never plays two games at once and its engines meet each other; a pondering tournament refusing its
    second engine; described in `verification.md` with screenshots, the tournament PGN and the server log
    lines of the game starts.

## Decisions

- Several engines per client, with limits the client declares (ADR 0019, superseding "one engine per
  client" of ADR 0016). Defaults unlimited/2/1, Peter 2026-12-12.
- The server schedules within the limits and the client only guards them: the server is the authority on
  what is played (ADR 0004), and only it sees all tournaments at once.
- A game between two engines of one client costs one busy engine without pondering, two with it; this is
  what lets the defaults hold two engines in memory that may meet without pondering.
- Missing limits mean 1/1, so clients of protocol 0.4 keep F04's behaviour and the update order does not
  matter. A minor protocol version is enough.
- `announced` takes the first engines in configuration order, so a long engine list can be cut without
  editing it.
- Engines are started per game and unloaded at its end (Peter, 2026-12-12); `loaded` bounds concurrent
  processes. The server waits for both engines' `ready` before the clock starts, as since F02.
- The limits are a setting of the client's machine (`bestnode.limits`), not of a server, so that the client
  web UI (its own feature) can keep several servers next to one set of limits.
- The feature is numbered F09 so that the numbers in merged specs (F05 accounts, F06 robustness) stay valid;
  it is built before F05.

## Open questions

1. **Display name.** `<client>/<engine> (<id name>)`, e.g. `ryzen/stockfish-19 (Stockfish 19)`? Recommended
   as written; the alternative `<engine> (<id name>)` alone is shorter but not unique across clients.

Answered by Peter on 2026-12-12: engines are unloaded at the end of every game; the server waits for the
ready signal of both engines at the start of every game.
