# F10: The client's web UI

- **Status:** built
- **Repositories:** client (the spec lives here, in server); no change to the server or the protocol
- **Builds on:** F09 (several engines per client, the limits `bestnode.limits.announced/loaded/busy`,
  protocol 0.5). F10 is built only after F09 is merged; where this spec relies on F09, it relies on its spec
  as approved.

## Goal

Whoever runs the client sets it up and runs it from a browser instead of a YAML file and a command line.
The client starts offline and opens the default browser on `http://localhost:8357`. There the user adds,
edits, enables, disables and removes engines (local UCI executables picked with a file selector), changes
each engine's UCI options in a form built from the options and defaults the engine itself reports, keeps
several servers with their parameters, connects to one of them, sets how many engines may be loaded and
busy at once, and sees what the client is playing. Everything is saved in one YAML file.

## Scope

In:

- Client: a web UI on port 8357, on the loopback interface or, with a start parameter, on all interfaces
  for a browser on another machine; protected against other web pages and unwanted hosts; opening the
  default browser at startup.
- Engines: list, add, edit, enable/disable, remove; a file selector for the executable (and for options
  that name a file or folder); reading the engine's UCI options and defaults; a dynamic options form.
- Servers: list, add, edit, remove; connect to one, disconnect; connection state.
- General settings: the limits `loaded` and `busy` of F09.
- Status: connection state, the games the client is playing, the last log lines that concern the user.
- Saving all of it as YAML in the client's settings file, which is also its configuration on the next start.
- The client starts offline; connecting is always done by hand in the UI.
- The frontend stack of the server (ADR 0009: React, TypeScript, Vite, Tailwind, shadcn/ui), built by Gradle
  into the client jar.

Not in:

- Changes to the protocol or the server. The two behaviours Peter named for game start and end hold already
  and stay as they are (see "Engines per game").
- Warm engines (kept loaded between games): not planned; Peter decided that the client unloads its engines
  after every game.
- Self-play (F01) from the UI: self-play stays a command-line mode and does not start the UI.
- TLS for the UI, accounts or passwords for the UI (beyond loopback the start key is the only credential).
- Reordering engines in the UI (the order of the file decides `announced`, F09); `announced` is not shown in
  the UI and stays a file setting.
- Reconnecting automatically after a lost connection: F06.

## Behaviour

### Start

`java -jar bestnode-client.jar` (or the start script) loads the settings file, starts the web UI and opens
the default browser on the UI. It does not connect to any server. The log shows the UI's address at INFO
(with the start key when bound beyond loopback, below), so it can be opened by hand when no browser can be opened (a machine
without a desktop: start it with `--bestnode.ui.address=0.0.0.0` and open the logged address from another
machine, or keep loopback and use `ssh -L 8357:localhost:8357 host`).

- `bestnode.ui.port` (default 8357).
- `bestnode.ui.address` (default `127.0.0.1`): the address the UI binds to. Given as a start parameter,
  `--bestnode.ui.address=0.0.0.0` (or one of the machine's addresses) makes the UI reachable from other
  machines, so the browser can run elsewhere (Peter, 2026-12-12). It is not shown or changeable in the UI.
  When it is not a loopback address, the client logs at WARN that the UI is reachable from the network over
  plain HTTP, and logs one address per network interface (`http://<host name or address>:8357/?key=...`).
- `bestnode.ui.open-browser` (default `true`): opens the default browser through `java.awt.Desktop`; where
  that is not supported, the client only logs the address.
- If the port is taken and the client that holds it is a BestNode client with the same settings file (it
  holds the file lock `ui.lock` next to it), the new start opens the browser on the running client and
  exits with 0. Otherwise it stops with an error naming `bestnode.ui.port`.
- With `bestnode.selfplay.enabled` the client runs the self-play game as since F01, without the UI.

### Protecting the UI

The UI can make the client start programs, so a web page the user visits must not be able to use it, and
nothing but the user's own browser may reach it:

- By default it listens on `127.0.0.1` only; other machines reach it only with `bestnode.ui.address`
  (see "Bound beyond loopback" below).
- **On loopback there is no key** (Peter, 2026-12-12, amending the approved spec): `http://localhost:8357`
  opens the UI directly, also in a second browser or after the browser was closed. Whoever can open
  connections to the machine's loopback interface, that is every program and every user on this machine,
  can use the UI; a web page in the browser cannot, because of the `Host` and `Origin` checks below. The
  file `ui-key` next to the settings file then holds the address without a key, for a second start.
- Every request needs an allowed `Host` header (against DNS rebinding); every request that changes
  something needs an `Origin` whose host and port equal the `Host`; otherwise 403. On loopback the allowed
  hosts are `localhost:<port>` and `127.0.0.1:<port>`.
- The API takes and returns JSON only; no request with another content type changes anything.

**Bound beyond loopback.** With `bestnode.ui.address` not a loopback address:

- Each start creates a random key (32 bytes, URL-safe Base64) and writes the address with it to `ui-key`
  next to the settings file, readable only by the user (POSIX permissions where the file system has them).
  The browser is opened on `http://localhost:8357/?key=<key>`; the client answers with a session cookie
  (`HttpOnly`, `SameSite=Strict`, path `/`, named with the port) and redirects to `/` without the key.
- Every request except `GET /` with the key needs the cookie, from every address including loopback;
  without it the API answers 401 and the page says to open the logged address. The browser on the other
  machine opens the logged address with the key once.
- Every check above holds unchanged.
- The allowed hosts are, in addition to the loopback names, the machine's host name, every address of its
  network interfaces, and the names in `bestnode.ui.allowed-hosts` (for a DNS name or a name behind a port
  forwarding); each with the port. A request with another `Host` is refused with 403, which keeps a rebound
  foreign DNS name out.
- Wrong keys are limited: after 10 requests with a wrong key within a minute from one address, that address
  gets 429 for a minute.
- The UI runs over plain HTTP. Whoever can read the traffic between browser and client can take the key or
  cookie and with it make the client start the programs in its settings and add new ones. This is meant
  only for a trusted network (home LAN, a VPN such as WireGuard or Headscale); the WARN line and the README
  say so. TLS for the UI is not in this feature.
- The file selector lists the files of the client's machine, not of the browser's.

### Settings file

All settings the UI edits live in one YAML file, `bestnode.settings-file`, default
`~/.bestnode/client.yaml`. It uses the client's own property names, so it is read on start like any
Spring configuration file (`spring.config.import: optional:file:...`) and can still be written by hand:

```yaml
bestnode:
  engines:
    - name: stockfish-18            # unique; shown to the server (F09)
      enabled: true                 # new: a disabled engine is neither announced nor started
      command: /usr/games/stockfish
      arguments: []
      working-directory:
      options:                      # only the values that differ from the engine's defaults
        Hash: 256
        Threads: 4
  limits:                           # F09
    announced:
    loaded: 2
    busy: 1
  servers:                          # new; replaces bestnode.server of F02
    - id: homelab                   # unique, chosen by the user
      url: wss://bestnode.example.org/ws/client
      name: ryzen                   # the client name on this server
      token:                        # optional, at least 32 characters
      connect-timeout: 10s
```

- The UI writes the whole file on every save, atomically (a temporary file, then a move) and readable only
  by the user, because it may hold tokens. Comments written by hand are not kept; the UI says so on the
  settings page.
- A save is checked first with the same rules as at startup (unique names, commands set, URLs `ws://` or
  `wss://`, tokens of 32 characters, `busy` ≤ `loaded`, ...); a save that breaks one is refused with 400 and
  the property and reason, and nothing is written.
- `bestnode.server` (one server, F02) is replaced by `bestnode.servers`. An existing `bestnode.server.url`
  is taken over once as a server with the id `default` and written to the settings file; the client does not
  connect to it.
- What the UI changes takes effect without a restart, as described per section below. Technical settings
  (`bestnode.uci.*`, `bestnode.process.*`, `bestnode.info-interval`, `bestnode.ui.*`) stay in
  `application.yml` and are not shown in the UI.

### Engines page

A table of the engines: name, `id name` and `id author` as last read, command, enabled switch, and actions
edit and remove. "Add engine" and "Edit" open a form:

1. **Executable.** Name, command, arguments (one per line), working directory (optional). Command and working
   directory have a file selector (below). Saving this step writes the engine to the settings file.
2. **Options.** "Read options" starts the saved engine, runs the UCI handshake, reads `id` and the `option`
   lines with their defaults, and quits it (as F01 describes engines; the handshake timeout applies). A
   failing start or handshake is shown with the engine's last lines of output. The form then shows every
   option the engine reported, in the engine's order:

| UCI type | Field |
|---|---|
| `check` | switch |
| `spin` | number field with the engine's `min` and `max` |
| `combo` | select with the engine's `var` values |
| `string` | text field; with a file selector when the name ends in `File`, `Path` or `Dir` (e.g. `EvalFile`, `SyzygyPath`) |
| `button` | not shown (a button has no value to keep) |

   Each field shows the engine's default and has a reset to it. Options the client sets itself per game,
   `MultiPV`, `Ponder` and `UCI_ShowWDL` (F04, protocol 0.4), are listed read-only with the note "set by
   the tournament". Saving writes only the values that differ from the defaults. A configured option the
   engine no longer reports is shown as "unknown to the engine" and can be removed.

The options and defaults read last are kept in memory, not in the file; when the form is opened without
them, the client reads them again. Engines are read one at a time, each with a process started only for
this and quit right after it; the client counts these processes against `loaded` like games, so reading
options while the client is playing waits until a slot is free and the UI shows "waiting for a free engine
slot".

- Enable and disable take effect at once for new games; a disabled engine is not announced.
- Removing an engine asks for confirmation. A game already running with the engine plays to its end with the
  settings it started with; every change applies from the next game on.
- While connected, the server learns about added, removed, enabled, disabled or changed engines when the
  client connects next. The UI shows "Reconnect to announce the changes" with a button that disconnects
  and connects again (after the running games end, see below).

### File selector

A browser does not reveal the path of a file it opens, so the file selector is the client's own dialog: it
lists folders and files of the local machine through the API, starting in the folder of the current value
or in the user's home, with a path field to type into, the parent folder, and for executables a filter
"executables only" (the executable bit, or `.exe` on Windows). It only lists: it never reads, starts or
changes a file. The client starts only programs that are in its settings file, as before.

### Servers page

A table of the servers: id, URL, client name, whether a token is set (the token itself is never sent back to
the browser; editing leaves it unchanged unless a new one is typed), and the state of the one that is
connected. Actions: add, edit, remove, connect, disconnect.

- Only one server can be connected. "Connect" is offered for one server at a time; while a server is
  connected or connecting, the others show "Connect" disabled.
- States: `offline`, `connecting`, `connected` (with the protocol version and since when), `refused` (the
  close code and reason, e.g. 4001 unknown token, 4003 name in use), `lost` (the connection ended; with the
  reason). After `refused` or `lost` the client stays offline until the user connects again.
- "Disconnect" while games run asks how: **after the running games** (the client answers every new
  `assign` with `end` "client is disconnecting" and disconnects when the last game ended) or **now** (the
  running games are lost by abandonment, as F02 describes a closed connection). Without running games it
  disconnects at once.
- The connected server cannot be removed; it can be edited, and the change applies at the next connect.

### General page

`loaded` and `busy` of F09 as number fields with their rules (`loaded` ≥ 1, 1 ≤ `busy` ≤ `loaded`) and an
explanation of each. A change applies at once to the client's own guard (F09: an assignment beyond the limits
is answered with `end`) and is announced to the server at the next connect, with the same reconnect hint as
for engines. The page also shows the settings file's path and the UI port.

### Status

A header on every page shows the connection state. The **Status** page (the start page) shows:

- the connection, as above;
- the games the client plays: engine, colour, opponent, time control, move number and both clocks as the
  server last sent them, and a link to the game page on the server (the server URL with `ws` → `http` and
  `wss` → `https` and the path `/games/<gameId>`);
- the engines loaded and busy now, against `loaded` and `busy`;
- the last 200 log events at INFO and above from the client's own packages, newest first.

The UI is kept current over one Server-Sent Events stream `GET /api/events` (connection, games, load, log);
the pages fetch the rest with plain JSON requests.

### Engines per game

As before, and as Peter restated for this feature:

- The client starts an engine for every game and unloads it (`quit`, then ended after `quit-timeout`) when
  the game ends, however it ends.
- At the start of every game the server waits for the `ready` of both seats before it sends the first `go`
  and starts any clock (F02, ADR 0015). The client sends `ready` only after the handshake, the options,
  `ucinewgame` and `isready`/`readyok`.

### HTTP API of the UI

All under `/api`, JSON, with the protection above:

| Method and path | Does |
|---|---|
| `GET /api/ping` | 204; used by a second start |
| `GET /api/settings` | engines (without tokens), servers, limits, file path |
| `POST /api/engines`, `PUT /api/engines/{name}`, `DELETE /api/engines/{name}` | add, change, remove an engine |
| `POST /api/engines/{name}/enabled` | `{enabled}` |
| `POST /api/engines/{name}/options/read` | starts the engine, returns `id` and its options with types, defaults and bounds |
| `PUT /api/engines/{name}/options` | the option values to keep |
| `POST /api/servers`, `PUT /api/servers/{id}`, `DELETE /api/servers/{id}` | add, change, remove a server |
| `POST /api/servers/{id}/connect` | 202; 409 when another server is connected or connecting |
| `POST /api/disconnect` | `{when: "now" \| "after-games"}` |
| `PUT /api/limits` | `{loaded, busy}` |
| `GET /api/files?path=...&executables=...` | the entries of a folder: name, folder or file, executable, size |
| `GET /api/events` | the SSE stream |

Errors: 400 with the property and reason for invalid settings, 404 for an unknown engine or server, 409 for
a conflict (removing the connected server, connecting while connected, a name in use).

### Where the code lives

- `settings` (new): the settings as records, the settings file (reading, checking, writing through
  `LocalMachine`), the current settings for the rest of the client. `EngineProperties` and `ServerProperties`
  are bound once at startup and only seed it; everything else reads the current settings.
- `link`: connects to the server it is given; the connection runs as long as its subscription. A new
  `Lifecycle` subscribes, in its `start`, to the stream of the user's connect and disconnect commands and
  switches to a new connection for each connect (`switchMap`), so that a disconnect is a cancel that reaches
  every engine process, as the working rules require.
- `play`: the guard of F09 reads the current limits; "after the running games" refuses new assignments.
- `ui` (new): the WebFlux controllers, the SSE stream, the key, cookie, `Host` and `Origin` checks, and the
  start of the browser (through `LocalMachine`).
- `reactive.LocalMachine` additionally lists folders, writes the settings and key files and opens the browser
  (ADR 1002 allows reading and writing local files there without a new ADR; opening the browser is added by
  ADR 1003).
- The frontend in `src/main/frontend`, built and tested by Gradle with the Node plugin as in the server
  (`npm ci`, `vite build`, Vitest in `check`), bundled as static resources.

The client's `CLAUDE.md` changes "It never accepts a connection" to "It accepts connections only for its web UI,
on the loopback interface, or from a browser holding the start key when started with `bestnode.ui.address`
(ADR 1003)", and "Subscribe only in a
Lifecycle" gains "or is returned to WebFlux" as in the server. A new ArchUnit rule keeps the web
controllers (`org.springframework.web.bind.annotation`, `ServerResponse`, `ServerWebExchange`) in `ui`.

## Acceptance criteria

1. The client starts offline: with servers in the settings file it opens no connection until connect is
   called (application test with the fake server of F02).
2. By default the UI listens on 127.0.0.1:8357 only and needs no key: the browser is opened on
   `http://localhost:8357/` and the API answers without a cookie; with `open-browser: false` only the address
   is logged. With
   `--bestnode.ui.address=0.0.0.0` it is reachable on a non-loopback address of the machine, the WARN line
   and one address per interface are logged, a request with the machine's address as `Host` and the cookie
   is served, a `Host` not in the allowed list gets 403 even with a valid cookie, a name in
   `bestnode.ui.allowed-hosts` is served, and the 11th wrong key within a minute gets 429.
3. Protection (WebTestClient): with a wrong `Host` 403; a changing request with a foreign or missing
   `Origin` 403; beyond loopback without the cookie 401, `GET /?key=` with a wrong key 401, with the right
   key a cookie and a redirect. A second start while one runs opens the browser on it and exits with 0; a port taken by
   something else stops the client naming `bestnode.ui.port`.
4. Settings file: a save writes YAML that the client reads back to the same settings on the next start;
   options equal to the defaults are not written; invalid settings are refused with 400 naming the property
   and leave the file unchanged; the file is written atomically and with owner-only permissions; a
   `bestnode.server.url` of F02 is taken over once as server `default`.
5. Engines API: add, change, enable/disable, remove; read options with a fake engine returns every option
   with type, default, bounds and vars; a fake engine that fails its handshake returns the error and its last
   output; reading options counts against `loaded`.
6. Servers and connecting: connect, a second connect 409, disconnect now (a running game's engine process is
   ended), disconnect after games (a new `assign` is answered with `end`, the connection closes after the
   last game), refused (4001) and lost states, each on the SSE stream.
7. A disabled engine is not announced at the next connect; a game running while its engine is changed or
   removed plays to its end with the old settings.
8. Files API: lists a folder, marks executables, refuses a path that is not a folder with 400; it reads no
   file contents.
9. UI logic (Vitest): the options form for each UCI type, defaults and reset, only changed values saved,
   read-only client options, the "unknown to the engine" case, the disconnect dialog, the limits rules.
10. `./gradlew build` is green in CI, the ArchUnit rules unchanged or added to, no test disabled.
11. By hand, with Stockfish and a local BestNode server, recorded in `verification.md` with screenshots
    (light and dark, desktop and phone width): the browser opens on start; Stockfish is added with the file
    selector, its options are read and Hash, Threads and Skill Level are changed and saved; the YAML file is
    shown; a second Stockfish is added and disabled; two servers are added and one is connected; the
    client plays a tournament game, visible on the status page with a working link to the game page;
    disconnect after the game; the client is restarted and comes up offline with the same settings.

## Decisions

- The client gets a web UI and accepts connections from a browser, by default only on the loopback interface
  and there without a key (Peter, 2026-12-12: "Mach das Secret auf http://localhost:8357 weg"); a start
  parameter binds it to all interfaces for a browser on another machine (Peter, 2026-12-12), and then a key
  of this start and an allow list of host names are needed; this changes the client's "never accepts a connection" (client
  ADR 1003, written in the build pull request and accepted by approving this spec).
- The client starts offline and connects only when the user says so, every time (Peter, 2026-12-12); a lost
  connection is not reconnected (F06 may add that as an option).
- One settings file in the client's own property format, written by the UI and readable and writable by
  hand; tokens stay in it, protected by file permissions.
- The file selector is a listing of the local file system served by the client, because browsers do not
  reveal paths. It lists only; the client still starts only programs from its settings file.
- Only option values that differ from the engine's defaults are kept, so a new engine version brings its
  own new defaults.
- `MultiPV`, `Ponder` and `UCI_ShowWDL` stay under the tournament's control and are not editable.
- Engines are unloaded after every game and the server waits for both `ready` before the first `go`
  (Peter, 2026-12-12): both hold since F02 and need no change.
- The same frontend stack as the server (ADR 0009), without chessground (the client shows no board).

## Open questions

1. **Settings file location.** `~/.bestnode/client.yaml` by default, with `bestnode.settings-file` to put it
   elsewhere (e.g. one per client on a machine that runs several)? Recommended as written.
2. **Machines without a desktop.** Connecting stays manual there too: after a restart someone opens the UI
   from another machine (`--bestnode.ui.address=0.0.0.0` or an SSH tunnel) and connects. Recommended as
   written, as Peter asked; the alternative is a `--connect <server id>` start option for headless machines.
3. **Language of the UI.** English, like the server's UI and the code? Recommended: English.
