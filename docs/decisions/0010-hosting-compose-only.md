# 0010: The repositories ship an image and a Compose proposal, nothing more

- **Status:** accepted
- **Date:** 2026-12-11
- **Decided by:** Peter

## Context

Anyone should be able to host BestNode. Peter hosts his own instance in his homelab and later on a VPS,
managed from his `nixos-infra` repository.

## Decision

- The repositories ship a container image (built with Jib), configuration through environment variables,
  and a `docker-compose.yaml` proposal (server and PostgreSQL, with a Caddy example).
- No Kubernetes manifests and no Peter-specific hosting here. Peter's instances live only in `nixos-infra`.

## Consequences

- Whether guests may spectate is a setting of the site operator.
