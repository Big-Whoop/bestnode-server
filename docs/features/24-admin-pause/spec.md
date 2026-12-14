# F24: Admin pause

- **Status:** draft
- **Repositories:** server, client, protocol (the spec lives here, in server)
- **Builds on:** F05/F13 (admins), F06 (server restart, replacement games), F11 (round modes), F12 (disconnects on
  the clock, keeping engines across a lost connection), F20/F22 (games per client within its limits), ADR 0025
  (follow).
- **Decision record:** [ADR 0037](../../decisions/0037-admin-pause.md).

## Goal

An admin can pause one tournament or all of them, in one of two modes (Peter, 2026-12-14):

| Mode | Paused once | Meanwhile |
|---|---|---|
| **After running games** | every game that was running has ended (Peter: "wenn alle laufenden Partien beendet sind") | the server assigns no new games |
| **After current moves** | every engine that was to move has made its move | no new games and no new moves; the clocks stand still; the clients keep their engines loaded, even across a lost connection or a server restart |

**Resume** lets the tournament go on: new games are assigned again, and each held game continues as soon as both of
its engines are back (Peter: "Partien werden fortgesetzt, bzw. wenn das spielende Paar wieder da ist").

So the server, a client or the machine under it can be updated or restarted in the middle of a tournament without
losing a game or its engines' hash, and a machine can be freed for a while.

## Scope

In:

- Server: pause and resume of one tournament or of the site (every tournament), in either mode, by admins; the pause
  stored so that it outlasts a restart; held games that outlast a server restart as the same game.
- Protocol 0.14: `hold`.
- Client: a held seat keeps its engine without the reassign timeout, stops pondering, and shows on the Status tab.
- Web UI: pause controls for admins on the site settings page and the tournament page; "Pausing" and "Paused" on the
  tournament list, the tournament page and the game page.

Not in:

- Pausing by tournament owners (open question 1).
- Freezing at once, that is, stopping a search that is under way (open question 2).
- Pausing a single game or a single engine.
- Scheduled pauses ("pause at 02:00").

## Behaviour

### Words

- **Scope** of a pause: one tournament, or the **site**, which covers every tournament, also those started while it
  lasts.
- **Mode:** `drain` (after running games) or `freeze` (after current moves). `freeze` includes `drain`.
- A tournament's **effective pause** is the stronger of the site's pause and its own (none < drain < freeze).
- **Held game:** a game in a frozen tournament whose side to move has made its move (or that has not had its first
  `go`); it gets no `go` until it is resumed.
- **Pausing:** the pause is set but not yet reached: in `drain`, games are still running; in `freeze`, an engine is
  still thinking about the move it was asked for.
- **Paused:** reached. In `drain` no game of the scope is running; in `freeze` every running game is held.

### Pausing after running games (`drain`)

- From the moment it is set, the scope's tournaments assign no new game: no pairing starts, round by round no round
  is released, F12's due games with an away engine do not start, and auto-join still enters engines at a start (F21)
  but their games wait.
- Games that are running play on and end as always, by the board, adjudication, the flag or a failure. That includes
  games that are assigned and waiting for `ready` or for their followers (ADR 0025), and replacement games of a server
  restart (F06), which continue games that were running.
- Paused is reached when no game of the scope is running.

### Pausing after current moves (`freeze`)

Everything of `drain`, and:

- A running game becomes **held** when the side to move delivers its `bestmove`: the move is played and charged as
  always (lag credit, tolerance budget, F12), the game ends if the move ends it (mate, a draw rule, adjudication, a
  tablebase), and otherwise the opponent gets no `go`. Both clocks stand still from then on.
- A game that has not had its first `go` is held at once, before its first `go`.
- When the side to move is away (F12), the move is still waited for: its clock runs and its flag can fall, as
  always (open question 2). Pausing takes as long as the longest move under way.
- The server sends **`hold`** to both seats of a held game. The client stops pondering, keeps the engine and the seat
  (below). A client older than 0.14 gets `stop` for a pondering seat instead.
- Paused is reached when every running game of the scope is held.
- While held, nothing about the game is charged: no clock, no tolerance budget, no F12 away time. A client that loses
  its connection while its games are held loses nothing.

### Resume

- An admin resumes the scope. Tournaments whose effective pause is then none assign games again; round by round
  releases the next round when the current one is done, as always.
- A held game continues when **both** seats are there: their clients are signed in and have answered `ready` to the
  `assign` the server sent them after the sign-in (a client that kept the seat answers at once with its engine; one
  that lost it starts a fresh engine from the start position and the moves, which `go` carries anyway). Then the side
  to move gets `go` with the clocks as they stood. From that `go` on F12 applies again.
- A held game whose client is away waits, with its clocks standing, until the client is back (Peter: "wenn das
  spielende Paar wieder da ist"). The tournament page names the client it waits for. It waits as long as the
  tournament runs; the owner or an admin can withdraw the entry (F04), which loses its remaining games, or cancel
  the tournament (open question 4).
- Changing the mode is allowed at any time: `drain` → `freeze` holds the running games; `freeze` → `drain` lets the
  held games continue (as on resume) but still assigns no new ones.

### Held seats on the client

A seat gets `hold` → it is **held** until the server sends `go`, `end`, or `assign` again after a sign-in
(followed by `hold` again while the game is still held).

- The client stops the engine's pondering and keeps the process with its hash. A held seat counts against the
  client's limits as before (F22: its threads and memory), so that nothing is started on top of a game that will go
  on.
- A held seat outlasts a lost connection **without** the 30 s reassign timeout of F12: it waits for its `assign`
  as long as it takes, across reconnects, also when the server restarts (open question 3).
- It ends, and its engine quits, only when: the server sends `end` (game aborted, tournament cancelled, entry
  withdrawn); the owner releases it on the Status tab; the owner disconnects from the server in the web UI (the
  dialog says that held engines will be unloaded and start fresh later); the client stops; the engine exits.
- A held seat that ends on the client's side sends `end` as today. For a held game this is **not** a failure: the
  game stays held, and its side gets a fresh engine when it continues.
- Status tab: a held seat shows "held: paused by the server since 03:12, engine kept loaded" with a Release button.

### Server restart while paused

- The pause (scope, mode, since, by) is stored and applies again after the start.
- **Held games stay the same game** (same id, same PGN, no interrupted part): the running game row is marked held
  when the game becomes held, so a crash keeps it too. After the start the server assigns both seats again
  (`assign` with the same `gameId` and `color`, then `hold`), and the clients answer `ready` with the engines they
  kept.
- Games that were still running (pausing not yet reached) are interrupted as in F06 and continued by replacement
  games. In `freeze` the replacement game is held before its first `go`; in `drain` it plays on.

### Interaction with other features

- **F11 round modes:** progress counts held games as running; a round is done only when its held games have ended.
- **F12:** applies to every move that is asked for; never to a held game.
- **F15/F16 adjudication:** decided on the move that is played, before the game is held; counts carry over unchanged.
- **F19 books:** book moves are played before the first `go`; a game held before its first `go` has them already.
- **F20/F22:** held seats count in use; a fresh engine for a held game must fit the client's limits like any
  game; until it fits, the game waits like one with an away client.
- **F21 auto-join:** tournaments still start and fill while the site is paused; their games wait.
- **Follow (ADR 0025):** a held game has not ended, so a page on it does not follow on; its banner says it is
  paused. A page that waits for the next game shows "Tournament paused" in its dialog and waits. The follow wait
  starts only when a game would really start.
- **Cancel:** cancelling a paused tournament ends its held games as `aborted` (`end` to both seats).
- **PGN:** a held game gets a comment at the move where it was held: `{Paused 03:12–05:40}`. Paused time counts in
  no clock and in no game duration.

### HTTP API

Admins only (`403` otherwise):

- `PUT /api/site/pause` `{mode: "drain" | "freeze"}`, `DELETE /api/site/pause` (resume).
- `PUT /api/tournaments/{id}/pause` `{mode}`, `DELETE /api/tournaments/{id}/pause`. Only while `running` or
  `registering` (`409` otherwise).

Read by everyone who may see the tournament:

- `GET /api/site` gains `pause: {mode, since, by, reached}` or `null`.
- Tournament view and summary gain `pause: {mode, scope: "site" | "tournament", since, reached, running, held,
  waitingFor: [client]}` (the effective pause), or `null`.
- Game view and game stream gain `held: {since}` or `null`; the stream sends `held` and `resumed` events.

### Protocol 0.14

- New seat message **`hold {gameId, color}`**: "the game is paused: keep this seat and its engine, without a timeout,
  until `go`, `end` or `assign`". The client answers nothing.
- The server sends `hold` only to clients of 0.14 or later; an older client gets `stop` for a pondering seat and
  keeps F12's 30 s reassign timeout, so its engine may be unloaded and start fresh. It is not refused.
- 0.14 is the next free minor after F22's 0.13; if another feature takes it first, this one takes the next.

### Storage

One Flyway migration: `site_settings.pause_mode`, `pause_since`, `pause_by`; the same three on `tournament`;
`running_game.held_since`.

### Web UI (server)

- **Site settings** (admins): a card "Pause" with the state ("Running", "Pausing: 3 games still running",
  "Paused since 03:12 by peter") and the buttons **Pause after running games**, **Pause after current moves**,
  **Resume**. Buttons that would not change anything are hidden.
- **Tournament page** (admins): the same three buttons next to Cancel. Everyone sees the badge **Pausing** or
  **Paused** next to "Running", with "after running games" / "after current moves", "site-wide" when the pause is the
  site's, and after resume the clients held games wait for.
- **Tournament list:** the badge on the tournament's row; a site-wide pause also shows a line above the list.
- **Game page:** a held game shows "Paused by an admin since 03:12 · continues when resumed and both engines are
  back" above the board, both clocks standing (not blue).
- Colour: paused and pausing use the existing **`--color-warning`** (amber), as "away since" does. No palette
  change.

### Web UI (client)

- Status tab: held seats as above, with **Release**.
- Disconnect dialog: "2 engines are held for paused games. Disconnecting unloads them; their games continue later
  with fresh engines."

### Mockups

Made with a throwaway prototype of the server's web UI on a local tournament of two Stockfish clients (the pause
state faked from `?pause=`; patch in the project files, `bestnode/f24/prototype-server-ui.patch`). Only existing
palette names: paused is `--color-warning`.

| Screen | File |
|---|---|
| Site settings, nothing paused (light) | [01](screenshots/01-site-settings-running-light.png) |
| Site settings, site paused after current moves (dark) | [02](screenshots/02-site-settings-paused-dark.png) |
| Tournament list with a site-wide pause (light) | [03](screenshots/03-tournaments-site-paused-light.png) |
| Tournament pausing after current moves (dark) | [04](screenshots/04-tournament-pausing-dark.png) |
| Tournament paused, games held (light) | [05](screenshots/05-tournament-paused-light.png) |
| Tournament pausing after running games (light) | [06](screenshots/06-tournament-drain-pausing-light.png) |
| Held game (dark, light) | [07](screenshots/07-game-paused-dark.png), [08](screenshots/08-game-paused-light.png) |
| Resumed, one game waits for its client (dark) | [09](screenshots/09-tournament-resumed-waiting-dark.png) |

The client's Status tab and disconnect dialog have no mockup; their texts are above.

## Acceptance criteria

1. `drain` on a tournament: no game starts after it is set; running games end normally; the state goes from Pausing
   to Paused when the last one ends; resume starts games again. Round by round: no round is released while paused.
2. `drain` on the site covers every running tournament and one started during the pause.
3. `freeze`: after the side to move's `bestmove` the move is played and charged, the opponent gets no `go`, both
   seats get `hold`, the clocks stand still for any length of pause (virtual time); a move that ends the game ends
   it. A game before its first `go` is held at once.
4. `freeze` with an away side to move: its clock runs and its flag can fall; the game is held only after its move.
5. Resume of a held game sends `go` with the clocks as they stood, once both seats are `ready`; with one client
   away it waits with standing clocks and continues when the client is back, also hours later.
6. Client: `hold` stops pondering and keeps the engine; a held seat survives a lost connection longer than 30 s and
   a server restart, and answers the new `assign` with `ready` at once with the same process.
7. Server restart while frozen: held games continue as the same game id with no interrupted part and no
   replacement game; the pause still applies after the start; games still running at the shutdown become
   replacement games, held before their first `go` in `freeze`.
8. A held seat released on the client sends `end`; the game is not lost; on resume the side gets a fresh engine
   and the game continues from its position.
9. A 0.13 client gets no `hold`, gets `stop` for pondering and is not refused; its held game continues after resume.
10. Only admins can pause and resume (`403` for others, buttons hidden); the state shows on the site settings page,
    the tournament list, the tournament page and the game page, in `--color-warning`.
11. Cancelling a paused tournament aborts its held games and frees the held seats.
12. `./gradlew build` green in both repositories; rules unchanged; no test disabled; `palette.test.ts` unchanged.
13. By hand with Stockfish: pause after current moves during a tournament, restart the server, see the clients keep
    their engines (same PIDs), resume, the games continue and the tournament finishes.

## Decisions

- Two modes, `drain` and `freeze`, per tournament or site-wide; the stronger one applies (Peter, 2026-12-14).
- Freeze waits for the move under way, as Peter worded it; the search is never thrown away.
- A held game continues only when both engines are back; until then no clock runs (Peter: "wenn das spielende Paar
  wieder da ist"). This differs on purpose from F12, where an away engine's clock runs.
- Held games are the same game across a server restart, not replacement games, so that the engines keep their hash.
- A new seat message `hold` instead of a flag on `stop`, so that an older client is not misled.
- ADR 0037 records the pause and the held seat.

## Open questions

1. **Who may pause?** Recommended: admins only, as asked. Alternative: also a tournament's owner for their own
   tournament.
2. **An engine that thinks long or is away when freezing:** recommended: wait for its move (or its flag), as asked.
   Alternative: an extra "Pause now" that stops the search and repeats the half-move after resume with the clocks of
   its `go`, as F06 does for a server restart.
3. **How long does a client hold a seat?** Recommended: without a limit, visible on the Status tab with Release.
   Alternative: a client setting, for example 24 h.
4. **A held game whose client does not come back after resume:** recommended: it waits as long as the tournament
   runs; the owner or an admin withdraws the entry if needed. Alternative: after resume F12 applies at once (its
   clock runs).
5. **Dev server updates:** today no thread updates the dev server while a tournament runs. Recommended: once F24 is
   built and verified, "every tournament Paused (reached)" counts as "no tournament running", in either mode; the
   thread does not pause by itself, only an admin does.
