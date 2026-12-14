# 0041: The client updates itself, signed, between games, in its own JVM

- **Status:** proposed (F25)
- **Date:** 2026-12-14
- **Decided by:** Peter (F25 spec; "Self Updates sind noch wichtig", 2026-12-14)
- **Amends:** [0039](0039-engine-catalogue-in-the-client.md) (the HTTP client rule of the client)

## Context

Newcomers install the client once and forget it. A server with a newer protocol refuses an older client, and engine
catalogue updates come with client releases. The installers are not code-signed (ADR 0038), install without
administrator rights, and the client starts no programs except its configured engines.

## Decision

- Each release publishes `update.json` (version, Java runtime major, protocol, jar URL, SHA-256, size) signed with
  BestNode's own Ed25519 key; the public key is compiled into the client. Unverified manifests are ignored.
- The client checks at start, every 24 hours and when a server refuses it as too old. The new package `update` may use
  the HTTP client for that, as `catalogue` does for engines; nothing else beyond `link`.
- The installation holds a small launcher that loads the newest verified, not broken jar from `~/.bestnode/app/` in a
  class loader of the same JVM. An update downloads and verifies the jar, waits until no game runs, closes the
  application context and starts the new jar. No process is started and nothing in the installation is written.
- A version that does not start and sign in again within 2 minutes is marked broken and the previous one runs again.
- Automatic installation is on by default (between games, at most once a day) and can be switched off; checking can be
  switched off by configuration.
- A release that needs a newer Java runtime is not installed by the client; it links the new installer (on Linux the
  AppImage file may be replaced and takes effect at the next start).

## Consequences

- Clients stay compatible without their owners' attention; a broken release undoes itself.
- The update key is a secret Peter keeps; losing it means a client release with a new public key, installed by hand.
- The launcher and class-loader restart add code that must leave no thread or engine of the old version behind; the
  restart is tested.
- Old versions of the jar take disk space in `~/.bestnode/app/` (current and previous only).
