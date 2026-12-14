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
  rankings of setups and users. A user runs one tournament at a time and queues the next, which starts by itself;
  admins run several at once.
- **Games**: the server owns clocks, legality and results; clients compensate for lag, keep playing across a lost
  connection and resume after a server restart; an admin can pause one or all tournaments.
- **Spectating**: live boards with clocks, evaluation graph and MultiPV arrows, a grid of up to 12 running games,
  following a tournament from game to game.
- **Accounts**: registration with e-mail confirmation, clients signed in by device authorization, tournament owners
  and visibility.

The feature plan and every spec are in [`docs/features/`](docs/features/README.md), the decisions in
[`docs/decisions/`](docs/decisions/README.md), the architecture in [`ARCHITECTURE.md`](ARCHITECTURE.md).
Not built yet: a container image and Compose file (F07), and what going public needs (F08), among it the protocol on
Maven Central.

## Running a server

The server is one Spring Boot application with PostgreSQL. Until F07 brings a container image and a
`docker-compose.yaml` proposal (ADR 0010), run the jar:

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
| `bestnode.access.guest-spectating` | | `true` | `false`: guests see only the account pages and `/play` |
| `bestnode.tablebases.syzygy-paths` | `BESTNODE_SYZYGY_PATHS` | none | directories with Syzygy WDL files (`*.rtbw`), comma-separated |
| `bestnode.tablebases.download.folder` | `BESTNODE_TABLEBASE_FOLDER` | `~/.bestnode-server/syzygy` | where the server keeps the Syzygy tables an admin has it download on *Site settings* (3 to 5 pieces: 378 MiB, 3 to 6: 68.2 GiB); empty: downloads off |
| `bestnode.client-download.url` | | the client's latest GitHub release | where `/play` links the installers |
| `bestnode.client-download.setup-url` | | `http://localhost:8357/#/setup` | the client's setup on the visitor's computer, opened from `/play` |
| `bestnode.client-download.source-url` | | the server's GitHub repository | where the start page's "Open source on GitHub" links |
| `bestnode.account.yolo` | | `false` | `true`: no sign-in, everyone is one admin; only for local tests, refused with users |

The server listens on port 8080 (`server.port`). Behind a reverse proxy that terminates TLS:

- pass WebSocket upgrades on `/ws/client`; clients connect to `wss://<host>/ws/client`;
- do not buffer `text/event-stream` responses (the live streams under `/api/.../events`); the server sends a
  heartbeat every 30 s, so idle timeouts above that are enough;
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
