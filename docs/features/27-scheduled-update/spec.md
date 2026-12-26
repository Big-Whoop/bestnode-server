# F27: Scheduled update of server and clients

- **Status:** built
- **Repositories:** server, client, protocol (the spec lives here, in server)
- **Builds on:** F06 (interrupted games, clients reconnect by themselves), F12 (disconnects on the clock), F21
  (auto-join), F24 (admin pause: `drain`), F25 (client self-update, ADR 0041),
  F28 (server self-update, the companion spec of this one).
- **Decision record:** [ADR 0046](../../decisions/0046-scheduled-update.md).
- **Changed by:** [F53](../53-updates-pause-games/spec.md): no cutoffs and no replacement games any more; the running games are held at T and go on afterwards.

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
  control; telling clients; at T telling clients to update and updating at once, the games still running continued
  as replacement games (F06); refusing clients whose protocol is too old; after the start assigning games again.
- Protocol 0.15: the server message `maintenance`.
- Client: showing the scheduled update, updating early when it gets no more games, updating at T when the server
  needs a newer client, waiting until T + 2 min before reconnecting.
- Web UI: an "Update" card on the site settings page; a yellow notice at the top centre for everyone while an update
  is scheduled; the cutoff on the tournament page.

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
- States: `scheduled` → `updating` (at T, the server goes down) →
  `done` or `failed` after the start (step 7); or `cancelled`.

### 2. Cutoff: no new games that would not end before T

- While an update is `scheduled`, the scheduler assigns a **new** game of a tournament only before the tournament's
  cutoff. This applies to every way a game starts: pairings of available opponents, released rounds of round by
  round (F11), due games with an away engine (F12), games of engines auto-joined (F21), parallel games (F20).
- A game assigned before the cutoff plays on, also after it. So do continuations of games that already ran:
  replacement games after a server restart (F06) and held games that continue after an admin's resume (F24). If still
  running at T, they become replacement games like any other (step 4).
- Games that wait for their followers (ADR 0025) count as assigned at their `assign`.
- Tournaments still start and fill while an update is scheduled (F21 included); their games wait when their cutoff
  has passed. The tournament page says "No new games until the update at 03:00 (cutoff 02:39)".
- A tournament's cutoff is not a pause (F24): it changes nothing about games already running, and it ends by itself
  after the update.

### 3. Free clients are told

- The server tells a client `maintenance {phase: "free"}` as soon as it is free: it has no running game, and every
  tournament one of its engines is entered in has passed its cutoff (or has no further game for it). A client with
  no entries is free at once when the update is scheduled.
- **Free is final** until the update (Peter, 2026-12-14: "ja"): the server assigns that client no more game before T and auto-join (F21)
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
  version connects again with `connect-at-start` or the stored reconnect, and stays free (if the old server refuses
  it, it waits until T + 2 min, step 6);
- with automatic installation off, offers **Update now** in the notice;
- when it already has the needed version, does nothing; it stays connected and waits.

### 4. At T: tell the clients, no waiting

At T the server waits for nothing (Peter, 2026-12-14: "Replacement Game, no wait"):

1. it sends every connected client **`maintenance {phase: "update", at, client, reconnectAt}`**;
2. it closes every client connection normally (WebSocket close 1001 "going away"), so that the clients do not count it
   as a lost connection; the state is `updating`;
3. games still running are interrupted as at any server restart (F06): stored with their position and the clocks
   before the interrupted half-move, and continued after the start as **replacement games**, first, with fresh
   engines. Nothing is held and no client keeps an engine across the update.
4. it goes on with step 5.

A client that receives `phase: "update"`:

- **needs a newer version** (its version is older than `client`) and has automatic installation on: it checks for an
  update at once and installs it as F25 §7 does (no game runs any more, so it need not wait). If the needed version
  is not published yet, it checks again every 5 minutes until it is or the server accepts it.
- **needs a newer version** with automatic installation off: it is not forced. It shows "The server needs client
  0.10.0 · Update now" and still tries to reconnect (step 6); the new server refuses it if its protocol is too old
  (below).
- **is current** (or `client` is empty): it only waits for `reconnectAt`.
- Either way, the Status tab says "Server update since 03:00 · reconnecting from 03:02".

A client older than 0.15 gets no `maintenance`; its connection ends at step 2 and it reconnects with its usual
backoff (F06), and is refused if its protocol is too old.

### Refusing clients that are too old

Peter, 2026-12-14: "Clients, die keine ausreichende Protokollversion sprechen, werden abgewiesen. Hinweis in der
Oberfläche."

- The server has a **minimum client protocol**: `bestnode.clients.minimum-protocol` (default: its own minor, for
  example `0.15`), which a server release sets when its clients must follow (F28's `client`). A client whose `hello`
  speaks an older protocol, or another major, is refused with the close code of F02 and a reason naming the needed
  protocol and client version.
- A refusal makes the client check for an update at once (F25). Its web UI shows, in the header and on the Servers tab:
  "play.bestnode.org needs client 0.10.0 or newer · Update now" (or "· Updating…" when automatic installation runs).
  It retries with its backoff; once updated it is accepted.
- The server's page of that client shows "Refused: client too old (protocol 0.14, needs 0.15)".

### 5. The server updates

- With F28 (server self-update on): the server installs the scheduled version as F28 describes and starts again.
- **Who replaces the server** otherwise: the server ends its application context and its JVM normally, with exit
  code 0, and the operator's platform starts the new one (a new image, `bestnode-dev-update`, a restart). The
  site settings card says this when scheduling ("At 03:00 the server tells the clients and stops.
  Start the new version then."). If the platform simply restarts the same version, step 7 runs anyway.
- The update's state and the interrupted games are stored before the stop (F06's shutdown).

### 6. Clients reconnect from T + 2 min

Peter, 2026-12-14: clients that went to update early and users who update by hand do not know when the server comes
back, so the rule is simply **the scheduled time + 2 min**.

- `reconnectAt` is always **T + 2 min** (`bestnode.update.reconnect-delay`), whatever the moment `update` is sent.
  It is in every `maintenance` message (`scheduled`, `free` and `update`), and a client keeps it, also across its
  own update (with F25's stored reconnect), so a client that updated early knows it too.
- A 0.15 client does not try to connect between T and `reconnectAt`, then uses its usual backoff (at once, 1 s,
  doubling to 30 s, F06). Before T it may connect to the old server as usual.
- A client started by hand between T and T + 2 min (an owner who updated manually) also waits for its stored
  `reconnectAt`; one that knows none simply connects with its backoff and is refused or accepted.
- A refused or failing connection after `reconnectAt` is retried with the backoff, so a server that takes longer to
  start costs nothing but the wait.

### 7. The server continues the games

After the start, when it finds an update in state `updating`:

- it records the outcome: `done` (the running version is the scheduled one, or the operator replaced it: any start
  counts), or `failed` with the reason when F28 undid the update; the site settings card shows "Updated from 0.10.3 to
  0.11.0 at 03:01" or "Update to 0.11.0 failed and was undone, see the log";
- the cutoffs end: tournaments assign games again; the replacement games of the games interrupted at T go first
  (F06), once both of their clients are back;
- a pause an admin set themselves (F24) stays, and so do games held by it (F24 keeps them across the restart);
- the notice says "Updated at 03:01" for one hour.

### Protocol 0.15

New server message **`maintenance`**:

| Field | Meaning |
|---|---|
| `phase` | `scheduled`, `free`, `update` or `cancelled` |
| `at` | T (ISO instant); for `cancelled` the T that was cancelled |
| `client` | the client version the update needs, or `null` |
| `reconnectAt` | T + 2 min: do not connect between T and this instant |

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
The site stream (or the tournament list's stream) sends the change so that the notice appears without a reload.

### Storage

One Flyway migration: table `site_update` (id, state, at, server_version, client_version, by, created_at,
outcome, reason, finished_at); clients told `free` are not stored: after a restart before T the server works them out
again.

### Web UI (server)

- **Site settings, card "Update"** (admins): the running version; with F28 the newest release and its notes; the
  fields of step 1; the preview table; **Schedule**, then **Change** and **Cancel update**; the outcome after the
  start.
- **Notice** for everyone on every page while an update is scheduled (Peter: "Gelber Hinweis oben Mitte"): a yellow
  box at the top centre, under the header: "Server update today at 03:00 (in 2 h 10 min). Games that would not end
  before it start afterwards." From T on, as long as the page is still open: "Updating now; back at about 03:02."
- **Tournament page:** "No new games until the update at 03:00 (cutoff 02:39)" while its cutoff has passed.
- Colours: existing names only. Yellow is the existing **`--color-warning`** (as F24's pause and "away since" use
  it), for the notice and the cutoff line; no palette change.

### Web UI (client)

- Header line and Status tab as in steps 3, 4 and 6, in the same yellow `--color-warning` notice at the top centre;
  the refusal notice of "Refusing clients that are too old".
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
5. At T, without waiting, every connected client gets `phase: "update"` with `reconnectAt` = T + 2 min and the
   connections are closed with 1001; every game still running is interrupted and continues after the start as a
   replacement game (F06) from its position and clocks.
6. A client that needs a newer version installs it with automatic installation on; with it off it is not forced and
   shows the notice. No 0.15 client tries to connect between T and T + 2 min; a client that updated early still knows
   T + 2 min.
7. After the start the update is `done` (or `failed` with F28's reason), the replacement games go first and games are
   assigned again; an admin's own pause stays.
8. A client below `bestnode.clients.minimum-protocol` (a 0.14 client against a server needing 0.15) is refused with a
   reason, checks for an update and shows the refusal in its UI; a 0.14 client against a server that still accepts
   0.14 gets no `maintenance`, reconnects with its backoff and plays on.
9. Without F28 the server stops with exit code 0 at step 5, and a start of any version runs step 7.
10. The yellow notice at the top centre, the cutoff line and the Update card appear as described, in existing palette names only
    (`palette.test.ts` unchanged).
11. `./gradlew build` green in both repositories; rules unchanged; no test disabled.
12. By hand with Stockfish: two clients on 0.14 → schedule an update 25 min ahead with a 5+3 and a 1+0.6 tournament
    running, see the cutoffs, the free notice, the replacement games at T, a client update to a test release signed with a test
    key, the reconnect after 2 minutes and the tournaments finishing.

## Decisions

- The cutoff is Peter's formula with fixed factors; the margin (5 min) and the reconnect delay (2 min after T) are
  `bestnode.update.*` properties.
- At T nothing waits: games still running become replacement games (F06), which already exist for any restart.
  The cutoff keeps their number small.
- Clients whose protocol is too old are refused, with a notice in their UI; owners who switched automatic
  installation off are not forced.
- The server never pushes code: `maintenance` only tells a client when and which version is needed; what a client
  installs is still only what the signed manifest of ADR 0041 says.
- A free client stays free until the update, so that nobody updates in the middle of a game.
- Server self-update is the companion spec F28, not part of this one: it is a feature of its own (release workflow,
  signed server manifest, launcher, rollback, schema compatibility), and this feature works without it, with the
  operator replacing the server, for example on the dev server.
- ADR 0046 records the scheduled update and the `maintenance` message.

## Answers

Peter, 2026-12-14: (1) clients whose protocol is too old are refused, with a notice in the UI; (2) games still running
at T become replacement games, no waiting; (3) reconnect at the scheduled time + 2 min, since clients that updated
early and owners who update by hand know nothing else; (4) free is final, yes; (5) a yellow notice at the top centre.

## Open questions

None.
