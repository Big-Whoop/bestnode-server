# 0013: CI on self-hosted runners in Peter's homelab

- **Status:** accepted
- **Date:** 2026-12-11
- **Decided by:** Peter

## Context

Peter runs GitHub Actions runners as ARC scale sets on llmb. They are unprivileged and have no Docker
socket.

## Decision

- Each repository has its own runner scale set: `bestnode-server-bld` and `bestnode-client-bld`.
- Tests need no Docker: embedded PostgreSQL instead of Testcontainers; images are built with Jib.
- Before a repository goes public, fork pull requests must not reach these runners (F08; done in ADR 0045).

## Consequences

- The scale sets are defined in `nixos-infra`, not here.
