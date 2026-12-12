# 0020: The protocol artifact on Peter's Nexus until Maven Central

- **Status:** accepted
- **Date:** 2026-12-12
- **Decided by:** Peter
- **Supersedes:** "published to GitHub Packages" in ADR 0001

## Context

`bestnode-protocol` was published to GitHub Packages. GitHub Packages needs a token with `read:packages` even
to read a package, so every build of the client needed one: CI a classic token as a secret, a developer one in
`~/.gradle/gradle.properties`, or the protocol built locally with `-Pbestnode.local-protocol`. Maven Central
comes with F08.

## Decision

- Until Maven Central, the protocol is published to the hosted repository `maven-releases` on Peter's Nexus in
  the homelab (`http://truenas.lan.fahsel.ch:8081`) and read through the group `maven-public`, which anyone in
  the LAN reads without a login.
- The `protocol` workflow publishes with the homelab's existing agent login for Nexus, given as the repository
  secrets `NEXUS_USER` and `NEXUS_PASSWORD`. A version is published once; the repository refuses it a second time.
- The client resolves the protocol from there without credentials. `-Pbestnode.local-protocol` (mavenLocal)
  stays for builds outside the LAN.

## Consequences

- The self-hosted runners reach the Nexus on port 8081 only (nixos-infra plan
  `2026-12-12-bestnode-protocol-nexus`).
- Nobody outside Peter's LAN can download the protocol until F08; they build it with
  `./gradlew :bestnode-protocol:publishToMavenLocal`.
- Plain HTTP inside the LAN, as for Nexus's other repositories.
- The client takes only the group `ch.fahsel.bestnode` from `maven-public`; everything else still comes from
  Maven Central directly.
