# 0002: Java 25, Spring Boot 4.2, WebFlux, no Spring Modulith

- **Status:** accepted
- **Date:** 2026-12-11
- **Decided by:** Peter

## Context

PIUS, where the working rules come from, uses Spring Modulith. BestNode is much smaller and wants to give
agents more latitude.

## Decision

- Java 25, Spring Boot 4.2, WebFlux on Netty, Gradle with the Kotlin DSL.
- No Spring Modulith. Packages are plain packages; the few boundaries that matter (only `link` talks to
  clients, no processes in the server) are ArchUnit rules.
- Server-side Spring application events are not used to report upwards; streams are composed directly.

## Consequences

- Fewer rules and less ceremony; boundaries are added as ArchUnit rules when a real one appears.
