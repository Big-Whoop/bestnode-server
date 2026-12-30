# F53: Every update pauses the games and takes nothing from them

- **Status:** built ([verification](verification.md))
- **Repositories:** server, client (the spec lives here, in server); play.bestnode.org's part is a plan in `nixos-infra`
- **Builds on:** F24 (admin pause, held games), F27 (scheduled update), F28 (server self-update), F12 (clocks and
  disconnects), F06 (interrupted games).
- **Decision record:** [ADR 0070](../../decisions/0070-updates-pause-games.md).

## Goal

Every planned update goes the same way (Peter, 2026-12-26): running games are held after the move under way, the update
is installed, and the same games go on with the same clocks. This holds for a new server version, for an update an admin
scheduled, and for updates of the machine under the server: system, Java, PostgreSQL, Caddy.

**The condition above all others (Peter):** no engine that plays loses time by an update, let alone the game. Where this
condition and speed disagree, the update waits.

## Scope

In:

- Server: one update pause for the self-update (F28), the scheduled update (F27) and maintenance of the machine; the
  rules that keep the clocks whole when games go on; a way for the machine to ask for the pause.
- Client: held engines stay loaded across a server update, also when the client looks for updates of its own.
- Web UI: the notice.

Not in:

- Restarts nobody announced (a crash, a power cut, `systemctl restart` by hand): F06 as today, a replacement game from
  the clocks before the interrupted half-move. No time is lost there either, but the engine's work on that move is.
- The nightly update of play.bestnode.org itself: a plan in `nixos-infra` that uses this feature.

## Behaviour

### 1. The update pause

- It is F24's *after current moves* on the whole site, set by the server itself: the side to move finishes its move on
  its own clock as always, then no clock runs. No new game and no round starts.
- It is stored apart from an admin's pause. Lifting it never lifts an admin's, and an admin's Resume does not lift it.
- It is **reached** when every running game is held **and** every held game is written to the database. Nothing stops
  before that.
- If it is not reached within 60 minutes (`bestnode.update.hold-limit`), it is lifted, the games go on, and the update
  is tried again after 6 hours. A move is never cut off.
- An admin sees it on the site settings page and can put it off (**Skip**, as today in early access).

### 2. The three users of it

| Update | Today | From now on |
|---|---|---|
| New server version, early access (F28) | no new games, waits until every game has ended | clients too old for it finish their games (§5), then pause, install, go on |
| Scheduled for T (F27) | no new games from a cutoff before T; games still running at T are replaced | the same, from T on |
| Machine (system, Java, PostgreSQL, Caddy) | games are interrupted, or clocks run while clients are cut off | pause, update or reboot, go on |

- F27's cutoff and its preview table go: nothing has to end before T any more.
- Order at every update: no client too old for the new version plays any more (§5) → pause reached → clients get
  `maintenance {phase: "update"}` → connections closed (1001) → the update → the server is up and has proven itself
  (F28 §5) → clients come back → the pause is lifted → games go on.
- `reconnectAt` becomes the moment the server goes down plus 30 s (`bestnode.update.reconnect-delay`, today T + 2 min).
  A server that takes longer is found by the clients' usual backoff.
- **An update that is undone** (F28 §5) goes the same way: the pause stays through the failed start and the return to
  the previous version, which then lifts it. A version that has not proven itself never lets a game go on.

### 3. Going on without a loss of time

A held game goes on only when all of this is true:

1. the pause is lifted;
2. both clients are signed in again and both engines have answered `ready` (F24), so loading an engine costs no time;
3. the server has measured the round trip of both connections, so that the lag credit (ADR 0014) is there from the
   first move.

Then `go` carries the clocks exactly as they stood, and:

- **First move of each side after a hold:** what the server measures beyond the engine's own time is not charged, up to
  5 s, and is not taken from the tolerance budget; the flag falls 5 s later than usual. A server that has just started
  answers its first messages more slowly, and nobody pays for that.
- **Time per move** (F35) gets the same allowance.

### 4. Clients that do not come back

A client that runs keeps its engines loaded and is normally back within a minute or two. The tournament waits **10
minutes** (`bestnode.update.return-limit`), counted from the moment the pause is lifted, for every client that was
connected when the pause began:

- **Held games** wait with standing clocks. If one of the two clients is still not connected after the 10 minutes, the
  game ends as a **draw** with the reason "not continued after an update". It counts in the tournament and not for Elo.
  Nobody loses by the update, and the game is not continued later.
- **Games that would start next** wait too. After the 10 minutes they start as today, and the clock of a client that is
  away runs (F12). The 15 minutes of ADR 0059 stay for restarts nobody announced.
- Everything else in the tournament goes on meanwhile.
- A client that is back within the limit but whose engine does not get ready, or that is lost again after `go`, is
  treated by the existing rules (F24, F12).

### 5. The client, and clients that are too old

- A held seat keeps its engine and hash across the update, as in F24.
- An automatic update of the client never starts while a seat is held.
- **A new server version that would refuse connected clients as too old** does not interrupt their games, because such a
  client has to restart and its engines would lose their hash:
  1. As soon as the update is due, those clients get no new game. A game between one of them and a current client does
     not start either. All others play on as usual, also new games.
  2. A client among them whose running games have all ended is told so (`maintenance {phase: "free"}`, F27). With
     automatic installation on it updates itself then, and once it is back with a version that is new enough, it gets
     games again.
  3. When none of them has a running game any more, the pause begins (§1). The update waits for that without a limit of
     its own; the longest running game of such a client decides.
- To know them before the update, the signed `update.json` of a server release names the oldest protocol it accepts
  (`minimumProtocol`). Without that field, or in a scheduled update whose version the server does not know, nobody
  counts as too old.
- A client with automatic installation off finishes its games too. The new server refuses it until its owner updates it
  (F27), and §4 applies to its games not yet started.
- Maintenance of the machine (§6) changes no version, so this never happens there.
- The minimum protocol becomes 0.14, because older clients do not know `hold`.

### 6. Maintenance of the machine

The machine's updater asks the server for the pause:

- `PUT /api/site/maintenance` `{until}` sets it or moves `until` (at most 2 hours ahead); `GET` answers
  `{reached, running, held, until}`; `DELETE` lifts it.
- It needs a token from `bestnode.maintenance.token` in a header. Without that property the paths do not exist (`404`).
  The proxy in front of the server does not pass them on, so they are not reachable from the internet.
- The pause outlasts any number of restarts, of the server and of the machine. When `until` passes and nobody lifted it,
  a running server lifts it itself, so that a failed updater does not stop the site.
- Only one update at a time: from the pause for the server's own update until its end, `PUT` answers `409`, and the
  other way round the server's own update waits.

### 7. What people see

The yellow notice at the top centre (F27): "Short pause for an update. All games go on in a few minutes, with the same
clocks." Before a scheduled update: "Update today at 03:00: all games pause for a few minutes." Held games show F24's
"Paused" with this reason. Texts in every language file; existing palette names only.

## Acceptance criteria

1. Self-update, scheduled update and maintenance each hold the running games, stop only once all are held and written,
   and go on with the same game ids, moves and clocks to the millisecond. No replacement game appears.
2. A move under way when the pause begins is played and charged as always; a move longer than the limit makes the update
   wait and the games go on.
3. After the update no `go` is sent before both engines are ready and both round trips are measured.
4. With the server's answers delayed by 4 s at the first move after a hold, neither clock nor budget is charged for it,
   for a game with 100 ms left and for time per move.
5. A client back after 9 minutes finds its held game with the same clocks. With one that is not back after 10 minutes the
   game ends as a draw that no ranking counts, and its games not yet started start with its clock running. The other
   games go on meanwhile. An unannounced restart keeps ADR 0059's 15 minutes.
6. A new version that does not start is undone and the held games go on under the previous one with the same clocks.
7. An admin's pause outlasts an update pause and the other way round.
8. Maintenance: `404` without the property, `403` with a wrong token, `409` during a self-update; outlasts two restarts;
   lifted by itself after `until`.
9. The client keeps the same engine process across a server restart and starts no update of its own while a seat is held.
   Before an update that raises the minimum protocol, a client below it finishes its running game, gets no new one,
   updates itself and gets games again; the others play on until then; the pause begins only after the last such game.
10. `./gradlew build` green in both repositories; rules unchanged; no test disabled; `palette.test.ts` unchanged.
11. By hand, before play uses it: a tournament of Stockfish against Stockfish at 10 s + 0.1 s with 20 games at once.
    During it, one self-update, one undone update, one restart each of PostgreSQL and Caddy, and one reboot of the
    machine. No game lost on time, no clock changed by a hold, the same engine processes. The numbers go into
    `verification.md`.

## Decisions

- One pause for every update replaces F28's wait for the end of all games and F27's cutoff with replacement games. Both
  were Peter's decisions of 2026-12-14; he replaced them on 2026-12-26.
- An engine that was pondering when its game is held loses the pondering that had not ended, not its hash or its clock.
  The other side cannot gain time from it.
- The 5 s allowance trusts the engine time a client reports, for one move per side and update.
- Clients that are too old finish their games instead of updating in a held one, and a client that does not come back
  is waited for 10 minutes only (Peter, 2026-12-26). Both keep the pause simple: no game stays open while the tournament
  goes on without it. The price is that who stood better in such a game gets half a point.
- Until this is built, updates behave as today.

## Open questions

None.
