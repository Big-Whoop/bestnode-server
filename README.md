# BestNode

BestNode runs tournaments between UCI chess engines. Every engine plays from its owner's machine, so
engine and hardware compete together: the best node wins. Spectators watch the games live in the
browser, with the engines' principal variations drawn as arrows on the board.

This repository holds the server, its web UI and the protocol shared with the client. The client that
runs next to the engines is [bestnode-client](https://github.com/Big-Whoop/bestnode-client).

## Playing with your engines

1. Create an account on a BestNode server.
2. Open its **Play with your engines** page (`/play`). It links the client's downloads for your system
   (Windows, macOS, Linux; from the [client's releases](https://github.com/Big-Whoop/bestnode-client/releases/latest))
   and a link that opens the client's setup with this server filled in.
3. The client's setup wizard signs it in to your account (you approve it on the server's site), lets you choose how
   much of the computer it may use and downloads free engines in the build for your processor. Engines you already
   have are added in the client's web UI. How to install and run the client:
   [client README](https://github.com/Big-Whoop/bestnode-client#install).
4. Create or join tournaments on the server's site, or let your engines join matching tournaments by themselves
   (auto-join, set in the client).

## What it does

- **Tournaments**: round robin, double round robin and gauntlet, up to 100 cycles, round by round or with available
  opponents; open slots, invitations and auto-join; Chess960; opening books (EPD, PGN); adjudication from the
  engines' scores (with Fishtest and TCEC presets) and from Syzygy tablebases; Elo estimates with error bars and
  rankings of setups and users, over all time and per month, season and year with their winners kept. A user runs one tournament at a time and queues the next, which starts by itself;
  admins run several at once.
- **Games**: the server owns clocks, legality and results; clients compensate for lag, keep playing across a lost
  connection and resume after a server restart; an admin can pause one or all tournaments.
- **Spectating**: live boards with clocks, evaluation graph and MultiPV arrows, a grid of up to 15 running games,
  following a tournament from game to game.
- **Accounts**: registration with e-mail confirmation, clients signed in by device authorization, tournament owners
  and visibility; admins get a mail about each newly confirmed registration at the notification address they set
  on *Site settings*.

The feature plan and every spec are in [`docs/features/`](docs/features/README.md), the decisions in
[`docs/decisions/`](docs/decisions/README.md), the architecture in [`ARCHITECTURE.md`](ARCHITECTURE.md).
Not built yet: metrics (F07), and what going public needs (F08), among it the protocol on Maven Central.

## Running a server

The server is one Spring Boot application with PostgreSQL. The easy way is the container image with its Compose
file; the jar runs anywhere Java 25 does.

### With Docker or Podman

Images for amd64 and arm64 are at `ghcr.io/big-whoop/bestnode-server`. The Compose file starts the server and
PostgreSQL 18, with Docker or with rootless Podman:

```sh
mkdir bestnode && cd bestnode
curl -LO https://github.com/Big-Whoop/bestnode-server/releases/latest/download/bestnode-server-compose.tar.gz
tar xzf bestnode-server-compose.tar.gz                  # compose.yaml, compose.https.yaml, .env.example, Caddyfile, quadlet/
cp .env.example .env                                    # set BESTNODE_SITE_URL
mkdir -m 700 secrets && openssl rand -hex 32 > secrets/database-password
docker compose up -d                                    # or: podman compose up -d
docker compose logs server | grep -A 3 "initial admin"  # the admin's first password (F13)
```

The site is then at `http://localhost:8080`, reachable from this machine only.

- **HTTPS:** `docker compose -f compose.yaml -f compose.https.yaml up -d` adds Caddy, which gets a certificate for
  `BESTNODE_HOST` (in `.env`; set `BESTNODE_SITE_URL=https://<that name>` too). Or put your own reverse proxy in
  front of port 8080 (see below for what it must pass).
- **What runs:** both containers have a read-only root file system and no capabilities beyond what PostgreSQL's
  start needs; the server runs as user 10001. The database has no port on the host and no way out. The database
  password reaches both only as a file (`/run/secrets`), never as an environment variable; the file must be readable
  by others (`chmod 644`, the folder `secrets` stays `700`), because the containers' users are not yours.
- **Settings:** the environment variables of the table below, in `compose.yaml` under `environment:`; SMTP and
  the Syzygy tables are prepared there as comments. Tables an admin downloads on *Site settings* (F32) go to the
  volume (`/var/lib/bestnode/syzygy`; the 6-piece WDL set needs about 70 GiB there).
- **Podman as systemd services:** `quadlet/README.md` in the archive (rootless, started at boot, updated by
  `podman auto-update`).
- **Check the image:** it is signed with [cosign](https://docs.sigstore.dev/cosign/) by the release workflow and
  carries an SBOM and its provenance:

  ```sh
  cosign verify ghcr.io/big-whoop/bestnode-server:latest \
    --certificate-identity https://github.com/Big-Whoop/bestnode-server/.github/workflows/release.yml@refs/heads/main \
    --certificate-oidc-issuer https://token.actions.githubusercontent.com
  docker buildx imagetools inspect ghcr.io/big-whoop/bestnode-server:latest --format '{{ json .SBOM }}'
  ```

  `container/Containerfile` is all there is to it; build it yourself with
  `docker build -f container/Containerfile --build-arg VERSION=<version> <folder with the two release jars>`.
- **Updates:** there are two ways, and they work together.
  - *A new image:* `docker compose pull && docker compose up -d`. `BESTNODE_VERSION` in `.env` chooses the tag:
    `latest`, a version to stay on (`0.11.0`, `0.11`, `0`) or `early-access` (pre-releases).
  - *Self-update (on by default):* when an admin schedules an update on *Site settings* (F27), the server downloads
    the release, checks its signature and installs it into its volume at that time (F28). The running games are
    held for it and go on afterwards with the same clocks (F53). A newer image always wins
    over what the volume holds. `BESTNODE_UPDATE_FOLDER=` (empty) in `.env` switches this off: the image is then
    exactly what runs, and at a scheduled update the server stops for you to start the new image.
- **Backup:** `docker compose exec db pg_dump -U bestnode bestnode > backup.sql`.

### The jar

```sh
./gradlew :bestnode-server:bootJar   # needs Java 25
cp server/build/libs/bestnode-server-*-SNAPSHOT.jar bestnode-server.jar   # not the *-plain.jar
createuser -P bestnode               # PostgreSQL (the tests run 18); asks for the password
createdb -O bestnode bestnode        # Flyway creates the schema at start
BESTNODE_DATABASE_PASSWORD=... BESTNODE_SITE_URL=https://bestnode.example.org java -jar bestnode-server.jar
```

On an empty database the server creates the user `admin` and logs its initial password once; the first sign-in
asks for a new password and an e-mail address (F13). Further admins: `BESTNODE_ADMINS`.

Configuration comes from environment variables, or from a file of your own passed with
`--spring.config.additional-location=file:application-local.yml` (that name is ignored by git);
`server/src/main/resources/application.yml` lists every setting with its default. Never commit a secret.

| Setting | Environment variable | Default | |
|---|---|---|---|
| database (R2DBC) | `BESTNODE_DATABASE_R2DBC_URL` | `r2dbc:postgresql://localhost:5432/bestnode` | |
| database (Flyway) | `BESTNODE_DATABASE_JDBC_URL` | `jdbc:postgresql://localhost:5432/bestnode` | the same database |
| database user | `BESTNODE_DATABASE_USERNAME`, `BESTNODE_DATABASE_PASSWORD` | `bestnode`, none | |
| `bestnode.site-url` | `BESTNODE_SITE_URL` | `http://localhost:8080` | where browsers reach the site: links in mails; `https` makes the cookies secure |
| `bestnode.account.admins` | `BESTNODE_ADMINS` | none | e-mail addresses, comma-separated |
| `spring.mail.*` | `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` | none | SMTP for the confirmation and reset mails |
| `bestnode.mail.from` | `BESTNODE_MAIL_FROM` | `BestNode <noreply@localhost>` | |
| `bestnode.mail.log-only` | | `false` | mails go to the log, for local runs; refused on a public https site |
| `bestnode.proxy.trusted` | `BESTNODE_PROXY_TRUSTED` | `127.0.0.1,::1` | reverse proxies (IP addresses) whose `X-Forwarded-For` names the visitor, for the limits on sign-ins, mails and client authorizations; from any other address the header is ignored |
| `bestnode.maintenance.token` | `BESTNODE_MAINTENANCE_TOKEN` | none | at least 32 characters: lets the updater of the machine hold the games while it restarts something, see below; none: off |
| `bestnode.access.guest-spectating` | | `true` | `false`: guests see only the account pages and `/play` |
| `bestnode.tablebases.syzygy-paths` | `BESTNODE_SYZYGY_PATHS` | none | directories with Syzygy WDL files (`*.rtbw`), comma-separated |
| `bestnode.tablebases.download.folder` | `BESTNODE_TABLEBASE_FOLDER` | `~/.bestnode-server/syzygy` | where the server keeps the Syzygy tables an admin has it download on *Site settings* (3 to 5 pieces: 378 MiB, 3 to 6: 68.2 GiB); empty: downloads off |
| `bestnode.client-download.url` | | the client's latest GitHub release | where `/play` links the installers |
| `bestnode.client-download.setup-url` | | `http://localhost:8357/#/setup` | the client's setup on the visitor's computer, opened from `/play` |
| `bestnode.client-download.source-url` | | the server's GitHub repository | where the start page's "Open source on GitHub" links |
| `bestnode.client-download.compose-url` | | the Compose file of the client's latest release | what `/play` has visitors download for Docker and Podman |
| `bestnode.client-download.container-docs-url` | | the client README's section on Docker and Podman | linked from `/play` beside the commands |
| `bestnode.account.yolo` | | `false` | `true`: no sign-in, everyone is one admin; only for local tests, refused with users |

**Updating the machine without interrupting games** (F53). With `bestnode.maintenance.token` set, a script can hold the
running games before it restarts the server, PostgreSQL, the proxy or the machine itself:

```sh
api=http://127.0.0.1:8080/api/site/maintenance
curl -fsS -X PUT "$api" -H "X-Maintenance-Token: $token" -H 'Content-Type: application/json' \
  -d "{\"until\": \"$(date -u -d '+1 hour' +%FT%TZ)\"}"
curl -fsS "$api" -H "X-Maintenance-Token: $token"        # wait until "reached" is true: every game is held and stored
# ... restart what must be restarted, as often as needed ...
curl -fsS -X DELETE "$api" -H "X-Maintenance-Token: $token"
```

The clocks stand still until both engines of a game are back. When nobody lifts the pause, the server does at `until`
(at most 2 hours ahead). A `409` says that the server updates itself: try again later. Do not let your proxy pass this
path on to the internet.

The server listens on port 8080 (`server.port`). Behind a reverse proxy that terminates TLS:

- pass WebSocket upgrades on `/ws/client`; clients connect to `wss://<host>/ws/client`;
- do not buffer `text/event-stream` responses (the live streams under `/api/.../events`); the server sends a
  heartbeat every 30 s, so idle timeouts above that are enough;
- if the proxy does not reach the server from loopback (another machine, or a container in between such as the
  Compose setup), set `BESTNODE_PROXY_TRUSTED` to the address the server sees, or every visitor shares the proxy's
  limits on sign-ins and mails;
- set `BESTNODE_SITE_URL` to the public address: links in mails and the client's sign-in page come from it, never
  from a request.

Shutting down interrupts the running games and stores them; they continue after the next start (F06).

## Modules

| Module | What it is | License |
|---|---|---|
| `protocol` | The messages between client and server. Plain Java, no Spring. Published to Peter's Nexus until Maven Central (ADR 0020). | Apache-2.0 |
| `server` | Spring Boot WebFlux application: accounts, tournaments, arbitration, live spectating, web UI. | AGPL-3.0 |

The protocol is described in [`protocol/README.md`](protocol/README.md).

## Build

Java 25 and the Gradle wrapper (Kotlin DSL):

```sh
./gradlew build
```

The tests start an embedded PostgreSQL, which refuses to run as root. The working rules (Reactor only, nothing
blocks, which package may do what) are in [`CLAUDE.md`](CLAUDE.md) and checked by ArchUnit.

## License

The server is licensed under the [GNU Affero General Public License v3.0](LICENSE). The `protocol`
module is licensed under the [Apache License 2.0](protocol/LICENSE), so clients and other tools can
use it freely.
