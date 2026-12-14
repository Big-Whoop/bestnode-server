# F27: Scheduled update of server and clients

- **Status:** draft
- **Repositories:** server, client, protocol (the spec lives here, in server)
- **Builds on:** F06 (interrupted games, clients reconnect by themselves), F12 (disconnects on the clock), F21
  (auto-join), F24 (admin pause: `freeze`, held games, protocol `hold`), F25 (client self-update, ADR 0041),
  F28 (server self-update, the companion spec of this one).
- **Decision record:** [ADR 0046](../../decisions/0046-scheduled-update.md).

## Goal

An admin wants to install a server update that also needs a client update, without losing games and without
anyone staying up at night. Afterwards it goes as Peter described it (2026-12-14):

1. In the admin area of the server's web UI the admin schedules an update for a time **T**.
2. Before T the scheduler stops assigning games that, by their time control, would probably not end before T:
   no new game after **T − (2 × clock + 120 × increment) − 5 min**.
3. Every client that will get no more game before T is told so. It can go and update now.
4. At T the server tells the clients to update themselves.
5. The server updates itself (F28, or the operator replaces it, see "Who replaces the server").
6. The clients try to reconnect from T + 2 minutes on.
7. The server continues the games.

## Scope

In:

- Server: one scheduled update at a time (version, time T), changed or cancelled until T; the cutoff per time
  control; telling clients; at T holding the games still running (F24 `freeze`), telling clients to update, then
  updating; after the start continuing the held games and assigning games again.
- Protocol 0.15: the server message `maintenance`.
- Client: showing the scheduled update, updating early when it gets no more games, updating at T when the server
  needs a newer client, waiting until T + 2 min before reconnecting.
- Web UI: an "Update" card on the site settings page; a banner for everyone while an update is scheduled; the
  cutoff on the tournament page.

Not in:

- How the server replaces its own code: F28. Without F28, or with self-update switched off, the operator replaces the
  server at T (below); this feature works the same either way.
- Several servers behind one name, rolling updates: BestNode runs one server instance (F06).
- Updating engines (F25 §5 stays as it is).
- Installing every release without a schedule: F28's early access mode, which reuses this feature's client steps
  with a drain instead of a cutoff.
- Recurring maintenance windows ("every Sunday 03:00"). One scheduled update at a time.

## Behaviour

### Words

- **T:** the scheduled moment of the update, chosen by the admin, in the future.
- **Estimate** of a time control: `2 × initial + 120 × increment` (Peter's formula: both whole clocks, plus 60 moves
  per side with their increment). With different time controls per side, the sum of both sides' `initial + 60 ×
  increment`.
- **Cutoff** of a tournament: `T − estimate − margin`, margin 5 min. From the cutoff on, the tournament gets no new
  game before the update.
- **Free client:** a connected client that has no running game and will be assigned none before T.

Examples (T = 03:00):

| Time control | Estimate | Cutoff |
|---|---|---|
| 1 min + 0.6 s | 2 min + 72 s = 3 min 12 s | 02:51:48 |
| 5 min + 3 s | 10 min + 6 min = 16 min | 02:39 |
| 15 min + 10 s | 30 min + 20 min = 50 min | 02:05 |
| 90 min + 30 s | 3 h + 1 h = 4 h | 22:55 the evening before |

### 1. Scheduling

- Admins only. The site settings page gets a card **Update** (see Web UI). The admin picks:
  - **the server version** to install: with F28, the newest release the server found (or one it lists); without it,
    "the operator replaces the server" and an optional version text for the notes;
  - **the client version** the clients need, taken from the server release's manifest (F28: `client`); without F28 a
    field the admin may fill (`0.10.0`) or leave empty ("clients keep their version");
  - **T**, date and time in the admin's time zone, at least 1 minute ahead.
- Before saving, the card shows what it means: per running or registering tournament its cutoff and how many games
  of it are expected to wait ("Bullet Cup: no new game after 02:51, about 14 games wait"), and the tournaments
  whose cutoff is already past.
- The schedule (version, client version, T, by, since, state) is stored, so it outlasts a restart before T.
- Until T the admin can change T or the versions, or **cancel** the update. Cancelling lets every tournament assign
  games again at once and tells the clients (`maintenance` with `phase: "cancelled"`).
- States: `scheduled` → `holding` (at T, waiting for the held games, step 4) → `updating` (the server goes down) →
  `done` or `failed` after the start (step 7); or `cancelled`.

### 2. Cutoff: no new games that would not end before T

- While an update is `scheduled`, the scheduler assigns a **new** game of a tournament only before the tournament's
  cutoff. This applies to every way a game starts: pairings of available opponents, released rounds of round by
  round (F11), due games with an away engine (F12), games of engines auto-joined (F21), parallel games (F20).
- A game assigned before the cutoff plays on, also after it. So do continuations of games that already ran:
  replacement games after a server restart (F06) and held games that continue after an admin's resume (F24). Those
  are held at T if still running.
- Games that wait for their followers (ADR 0025) count as assigned at their `assign`.
- Tournaments still start and fill while an update is scheduled (F21 included); their games wait when their cutoff
  has passed. The tournament page says "No new games until the update at 03:00 (cutoff 02:39)".
- A tournament's cutoff is not a pause (F24): it changes nothing about games already running, and it ends by itself
  after the update.

### 3. Free clients are told

- The server tells a client `maintenance {phase: "free"}` as soon as it is free: it has no running game, and every
  tournament one of its engines is entered in has passed its cutoff (or has no further game for it). A client with
  no entries is free at once when the update is scheduled.
- **Free is final** until the update: the server assigns that client no more game before T and auto-join (F21)
  enters none of its engines, even if a tournament with a short time control would still fit. Without this, a
  client that started updating could be assigned a game meanwhile.
- When the schedule is changed so that the client could play again (T later, or cancelled), the server sends
  `maintenance {phase: "scheduled"}` (or `"cancelled"`) again and the client may get games.
- Every client is told `maintenance {phase: "scheduled", at, client}` when the update is scheduled or changed, and
  at its sign-in while one is scheduled, so that its owner sees it hours ahead.

On the client, a free client:

- shows on the Status tab and in the header: "Server update at 03:00. No more games before it. Update now"
  (with the needed client version, if any);
- with **Install updates automatically** on (F25, default), checks for an update at once and, if a version at least
  as new as `client` is published, installs it now, as F25 §7 does between games (not limited to once a day). The new
  version connects again with `connect-at-start` or the stored reconnect, and stays free (it may be refused by the
  old server if it speaks a newer major protocol; then it waits until `reconnectAt`, step 6);
- with automatic installation off, offers **Update now** in the banner;
- when it already has the needed version, does nothing; it stays connected and waits.

### 4. At T: hold, then tell the clients to update

At T the server:

1. sets a **site-wide `freeze`** of F24 marked as coming from the update (`by: "update"`). Every game still running
   is held once its side to move has made its move; the clocks stand from then on, held seats keep their engines.
   The state is `holding`.
2. waits until the freeze is reached, at most `bestnode.update.hold-timeout` (default 10 min). A game whose side to
   move has not moved by then (a very long think, an away engine) is left running and becomes a replacement game of
   F06 at the shutdown, held before its first `go`.
3. sends every connected client **`maintenance {phase: "update", at, client, reconnectAt}`**, with `reconnectAt` =
   now + 2 minutes (`bestnode.update.reconnect-delay`). When the freeze is reached at once, as usual, that is
   T + 2 minutes, as Peter asked.
4. closes every client connection normally (WebSocket close 1001 "going away"), so that the clients do not count it
   as a lost connection, and goes on with step 5. The state is `updating`.

A client that receives `phase: "update"`:

- **needs a newer version** (its version is older than `client`): it checks for an update at once and installs it
  as F25 §7 does. Its held seats end (their engines quit); that is no failure in F24, the sides get fresh engines when
  the games continue. With automatic installation off it shows "The server needs client 0.10.0 · Update now" and
  waits; it still reconnects (step 6), and the new server decides whether it accepts it. If the needed version is
  not published yet, it checks again every 5 minutes until it is or the server accepts the connection.
- **is current** (or `client` is empty): it keeps its held seats and engines (F24: without a timeout, across the
  server restart) and only waits for `reconnectAt`.
- Either way, the Status tab says "Server update since 03:00 · reconnecting from 03:02".

A client older than 0.15 gets no `maintenance`; its connection ends at step 4 and it reconnects with its usual
backoff (F06). If the new server refuses its protocol, that refusal makes it check for an update (F25).

### 5. The server updates

- With F28 (server self-update on): the server installs the scheduled version as F28 describes and starts again.
- **Who replaces the server** otherwise: the server ends its application context and its JVM normally, with exit
  code 0, and the operator's platform starts the new one (a new image, `bestnode-dev-update`, a restart). The
  site settings card says this when scheduling ("At 03:00 the server holds the games, tells the clients and stops.
  Start the new version then."). If the platform simply restarts the same version, step 7 runs anyway.
- The update's state and the held games are stored before the stop (F24 already stores held games as the same game).

### 6. Clients reconnect from T + 2 min

- A 0.15 client that got `phase: "update"` does not try to connect before `reconnectAt`, then uses its usual
  backoff (at once, 1 s, doubling to 30 s, F06). An updated client does the same after its restart: the reconnect
  time is kept with the stored reconnect of F25.
- A refused or failing connection after `reconnectAt` is retried with the backoff, so a server that takes longer to
  start costs nothing but the wait.

### 7. The server continues the games

After the start, when it finds an update in state `updating`:

- it records the outcome: `done` (the running version is the scheduled one, or the operator replaced it: any start
  counts), or `failed` with the reason when F28 undid the update; the site settings card shows "Updated from 0.10.3 to
  0.11.0 at 03:01" or "Update to 0.11.0 failed and was undone, see the log";
- it lifts the update's freeze; a pause an admin set themselves (F24) stays;
- held games continue as F24's resume says: each one as soon as both of its clients are signed in and ready, with
  the clocks as they stood; updated clients answer with fresh engines, current ones with the engines they kept;
- the cutoffs end: tournaments assign games again; replacement games of games that were still running at the stop
  go first (F06);
- the banner says "Updated at 03:01" for one hour.

Held games whose client does not come back wait as in F24, as long as the tournament runs.

### Protocol 0.15

New server message **`maintenance`**:

| Field | Meaning |
|---|---|
| `phase` | `scheduled`, `free`, `update` or `cancelled` |
| `at` | T (ISO instant); for `cancelled` the T that was cancelled |
| `client` | the client version the update needs, or `null` |
| `reconnectAt` | only with `update`: do not connect before this instant |

The server sends it only to clients of 0.15 or later. The client answers nothing. 0.15 is the next free minor after
F24's 0.14; if another feature takes it first, this one takes the next.

### HTTP API

Admins only (`403` otherwise):

- `PUT /api/site/update` `{at, serverVersion, clientVersion}`: schedule or change; `409` when the update is past
  `scheduled`; `400` for a T less than a minute ahead.
- `DELETE /api/site/update`: cancel (only while `scheduled`).
- `GET /api/site/update/preview?at=…`: the cutoffs and expected waiting games per tournament, for the card.

Read by everyone: `GET /api/site` gains `update: {state, at, serverVersion, clientVersion, outcome}` or `null`
(a finished update stays visible for one hour); the tournament view gains `cutoff` while an update is scheduled.
The site stream (or the tournament list's stream) sends the change so that banners appear without a reload.

### Storage

One Flyway migration: table `site_update` (id, state, at, server_version, client_version, by, created_at,
outcome, reason, finished_at); clients told `free` are not stored: after a restart before T the server works them out
again.

### Web UI (server)

- **Site settings, card "Update"** (admins): the running version; with F28 the newest release and its notes; the
  fields of step 1; the preview table; **Schedule**, then **Change** and **Cancel update**; during `holding` "Holding
  games: 2 still thinking"; the outcome after the start.
- **Banner** for everyone on every page while an update is scheduled: "Server update today at 03:00 (in 2 h 10 min).
  Games that would not end before it start afterwards." During `holding`: "Updating now; games continue in a few
  minutes."
- **Tournament page:** "No new games until the update at 03:00 (cutoff 02:39)" while its cutoff has passed.
- Colours: existing names only. The banner and the cutoff line use **`--color-warning`**, as F24's pause does; no
  palette change.

### Web UI (client)

- Header line and Status tab as in steps 3, 4 and 6.
- The General tab's update section (F25) shows "Server peter@play.bestnode.org needs 0.10.0 from 03:00".

## Acceptance criteria

1. Scheduling, changing and cancelling an update are admins only (`403` otherwise); the schedule outlasts a server
   restart before T.
2. With an update at T, a tournament with time control `initial`/`increment` gets no new game from
   `T − (2 × initial + 120 × increment) − 5 min` on (virtual time), in both round modes, for due games with an away
   engine, auto-joined engines and parallel games; games assigned before go on; replacement games and resumed held
   games go on.
3. A client becomes `free` when its last running game ends after all its tournaments' cutoffs (and at once without
   entries); it is told once and gets no game and no auto-join entry until the update; cancelling or moving T later
   tells it and lets it play again.
4. A 0.15 client told `free` with automatic installation on installs a published newer client at once and connects
   again; with the needed version already installed it does nothing.
5. At T every running game is held after its move (F24), then every connected client gets `phase: "update"` with
   `reconnectAt` = moment of sending + 2 min, and the connections are closed with 1001. A game whose side to move has
   not moved within the hold timeout becomes a replacement game after the restart.
6. A client that needs a newer version installs it and its held seats end without a failure; a current client keeps
   its held seats and engines (same PIDs). Neither tries to connect before `reconnectAt`.
7. After the start the update is `done` (or `failed` with F28's reason), the update's freeze is lifted (an admin's
   own pause stays), held games continue with the clocks as they stood once both clients are ready, and games are
   assigned again.
8. A 0.14 client gets no `maintenance`, is not refused, reconnects with its backoff and its games continue.
9. Without F28 the server stops with exit code 0 at step 5, and a start of any version runs step 7.
10. The banner, the cutoff line and the Update card appear as described, in existing palette names only
    (`palette.test.ts` unchanged).
11. `./gradlew build` green in both repositories; rules unchanged; no test disabled.
12. By hand with Stockfish: two clients on 0.14 → schedule an update 25 min ahead with a 5+3 and a 1+0.6 tournament
    running, see the cutoffs, the free notice, the hold at T, a client update to a test release signed with a test
    key, the reconnect after 2 minutes and the tournaments finishing.

## Decisions

- The cutoff is Peter's formula with fixed factors; the margin (5 min), the reconnect delay (2 min) and the hold
  timeout (10 min) are `bestnode.update.*` properties.
- At T the server uses F24's `freeze` instead of a new mechanism, so held games survive the restart as the same game
  and current clients keep their engines and hash.
- The server never pushes code: `maintenance` only tells a client when and which version is needed; what a client
  installs is still only what the signed manifest of ADR 0041 says.
- A free client stays free until the update, so that nobody updates in the middle of a game.
- Server self-update is the companion spec F28, not part of this one: it is a feature of its own (release workflow,
  signed server manifest, launcher, rollback, schema compatibility), and this feature works without it, with the
  operator replacing the server, for example on the dev server.
- ADR 0046 records the scheduled update and the `maintenance` message.

## Open questions

1. **Client update at T when its owner switched automatic installation off.** Peter wrote "müssen". Recommended: a
   client with automatic installation off is not forced; it shows "The server needs 0.10.0 · Update now" and
   reconnects anyway, since the switch is its owner's choice. Alternatively: a server's `update` installs regardless
   of the switch.
2. **Games still thinking at T.** Recommended: wait for the move under way at most 10 minutes, then go on and let
   those games become replacement games (F06) after the restart. Alternatively: wait without a limit, as F24's
   freeze does.
3. **`reconnectAt`.** Recommended: moment of sending + 2 min, which is T + 2 min whenever the freeze is reached at
   once (the usual case). Alternatively: always exactly T + 2 min, even when holding took longer.
4. **Free is final.** Recommended as above: a client told `free` gets no game before the update, even a short one.
   Alternatively: it may still get games that fit, and is told `free` again later.
5. **Notifying people.** Recommended: banner on the server pages and the client's UI only. Alternatively also an
   e-mail to every owner of a connected client when the update is scheduled (F05 has e-mail).
