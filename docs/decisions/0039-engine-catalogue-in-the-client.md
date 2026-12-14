# 0039: A curated engine catalogue ships with the client, which downloads engines from their projects

- **Status:** accepted (F25)
- **Date:** 2026-12-14
- **Decided by:** Peter (F25 spec)
- **Amends:** the client's ArchUnit rule `ONLY_LINK_TALKS_TO_THE_SERVER`

## Context

A newcomer should not have to find an engine, pick the build for their processor and unpack it. The client could
download engines for them. But the client starts only programs from its own configuration and never runs what a server
sends (ADR 0004, client ADR 1003), and only `link` may use an HTTP client.

## Decision

- The client contains a **catalogue** (`catalogue/engines.yaml`): free engines with a licence that allows passing on
  unmodified binaries, each with a pinned version, per system and instruction set the exact release URL on the
  project's own releases page, its SHA-256 and size. It changes only by a reviewed pull request, so a newer catalogue
  arrives only with a newer client.
- No server, website or link decides what the client downloads. A server page may only fill in its own address in the
  setup wizard.
- An engine is downloaded only at the user's click, from hosts in `bestnode.catalogue.allowed-hosts`, checked against
  its SHA-256, unpacked without leaving its folder, and written into the client's configuration **before** it is
  started for the first time. "The client starts only programs from its own configuration" holds unchanged.
- The rule becomes: only `link` talks to the server, only the new package `catalogue` downloads engines, nothing else
  uses an HTTP client. Reviews check that `catalogue` requests only catalogue URLs.
- BestNode does not mirror engines; the client links each engine's licence and source.

## Consequences

- Newcomers get strong engines in the right build with a few clicks.
- Each engine release that should reach users needs a catalogue pull request and a client release.
- If a project deletes a release, its catalogue entry fails with a checksum or download error until the next client
  release; a mirror would then have to offer the source as well (GPL/AGPL).
- The client now reaches hosts other than its servers (GitHub), which a firewall-minded user should know: the README
  lists them.
