# 0038: The client ships as installers with their own Java runtime

- **Status:** accepted (F25)
- **Date:** 2026-12-14
- **Decided by:** Peter (F25 spec)

## Context

The client is a Spring Boot jar that needs Java 25. Few people who would enjoy watching their computer play chess have
Java 25, and fewer want to start a jar from a terminal. BestNode is meant for fun (Peter, 2026-12-13): the first start
must be a download and a double click.

## Decision

- Each client release is offered as an installer per system, built with `jpackage` around a `jlink` runtime that holds
  only the modules the client needs: `.msi` (Windows x86-64, per user, no administrator), `.dmg` (macOS arm64 and
  x86-64), an AppImage and a portable `.tar.gz` (Linux x86-64 and arm64; the AppImage made from jpackage's
  app image with `appimagetool`). The plain jar stays available.
- The jar is built and tested on llmb as every build (the protocol is only reachable there until F08, ADR 0020).
  Packaging runs on GitHub-hosted runners of each system, on release tags only, from that jar.
- v1 is not code-signed; the README and the server's Play page say how to open the client the first time.

## Consequences

- No Java needed; the installers are 60 to 80 MB.
- GitHub-hosted minutes are spent per release (macOS counts tenfold while the repository is private).
- Windows SmartScreen and macOS Gatekeeper warn until the installers are signed; signing is a later decision with
  costs (F25 open question 4).
- The runtime's Java version moves with client releases only; a security fix of Java needs a client release.
