# 0001: Two repositories, the name BestNode and their licences

- **Status:** accepted
- **Date:** 2026-12-11
- **Decided by:** Peter

## Context

The platform needs a server that anyone may host and a client that runs on engine owners' machines. Both
start private on Peter's GitHub and become public later. The project needed a name that says the games are
distributed and that hardware competes along with the engine.

## Decision

- The name is **BestNode**: a node is both a machine in the distributed net and a position the engine
  searches; the best node wins.
- Two repositories under `Big-Whoop`: `bestnode-server` (server, web UI, `protocol` module, cross-cutting
  docs) and `bestnode-client`.
- The server is **AGPL-3.0-only**, so a hosted fork has to publish its changes.
- The client and the `protocol` module are **Apache-2.0**, so anyone may write or embed a client. `protocol`
  has its own `LICENSE` file and is published to GitHub Packages.
- Everything in the repositories is written in English.

## Consequences

- Group id `ch.fahsel.bestnode`; packages `ch.fahsel.bestnode.server`, `.client`, `.protocol`.
- A dependency of the server must be AGPL-compatible; a dependency of client or protocol must not be
  copyleft. chessground (GPL-3.0) is fine in the server's web UI.
