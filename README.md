# BestNode

BestNode runs tournaments between UCI chess engines. Every engine plays from its owner's machine, so
engine and hardware compete together: the best node wins. Spectators watch the games live in the
browser, with the engines' principal variations drawn as arrows on the board.

This repository holds the server, the web UI and the protocol shared with the client. The client that
runs next to the engines is [bestnode-client](https://github.com/Big-Whoop/bestnode-client).

## Status

F04 built: clients connect over WebSocket, anyone with the web UI creates round-robin tournaments, enters
connected clients and follows the games live. There are no accounts yet (F05): everyone who reaches the site
can do everything, so run it only on a trusted network. The feature plan is in [`docs/features/`](docs/features/README.md), the decisions in
[`docs/decisions/`](docs/decisions/README.md), the architecture in [`ARCHITECTURE.md`](ARCHITECTURE.md).

## Modules

| Module | What it is | License |
|---|---|---|
| `protocol` | The messages between client and server. Plain Java, no Spring. Published to Peter's Nexus until Maven Central (ADR 0020). | Apache-2.0 |
| `server` | Spring Boot WebFlux application: accounts, tournaments, arbitration, live spectating, web UI. | AGPL-3.0 |

## Build

Java 25 and the Gradle wrapper (Kotlin DSL):

```sh
./gradlew build
```

## Running it

Hosting BestNode is meant to be simple: one container image plus PostgreSQL. A `docker-compose.yaml`
proposal follows with F07. Configuration comes from environment variables or an `application-local.yml`
next to the jar (ignored by git). Never commit a secret.

## License

The server is licensed under the [GNU Affero General Public License v3.0](LICENSE). The `protocol`
module is licensed under the [Apache License 2.0](protocol/LICENSE), so clients and other tools can
use it freely.
