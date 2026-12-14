# 0049: Container images from a Containerfile, signed, on ghcr.io, for server and client

- **Status:** accepted (F31)
- **Date:** 2026-12-14
- **Decided by:** Peter, by approving the F31 spec ("sowohl für den Server als auch für den Client ebenso simple
  Installation auf Docker … Podman soll auch gehen", 2026-12-14)

## Context

ADR 0010 planned one server image built with Jib and a Compose proposal; ADR 0013 says images are built with Jib
because the runners on llmb have no Docker. Neither was built (F07). Peter now wants containers for the server and
the client, with Docker and rootless Podman, for users who care about security. The client image runs engines, which
need system libraries (glibc, libstdc++, libnuma, libgomp) that Jib cannot install into an image. Both repositories
are public, so GitHub-hosted runners, arm64 included, cost nothing.

## Decision

- Both repositories ship a `container/Containerfile`, built with Buildx on GitHub-hosted runners (amd64 and arm64
  natively) from the jars that the release's jar job built on llmb; no image is built on llmb. This amends ADR 0010
  ("built with Jib") and ADR 0013 ("images are built with Jib").
- Images `ghcr.io/big-whoop/bestnode-server` and `ghcr.io/big-whoop/bestnode-client`, base
  `eclipse-temurin:25-jre-noble` pinned by digest, user 10001, read-only root file system expected; tags `X.Y.Z`,
  `X.Y`, `X`, `latest`, pre-releases `X.Y.Z-suffix` and `early-access`; `X.Y.Z` never moves.
- Each image is signed with cosign keyless and carries an SBOM and a provenance attestation. A release without images
  is not published.
- The repositories ship Compose files and Quadlet units as proposals; still no Kubernetes files and nothing of Peter's
  instances (ADR 0010 stands there).
- Self-update (ADR 0041, 0047) stays available in containers, into the volume; a newer image always wins.

## Consequences

- A cautious user can read the `Containerfile`, rebuild it, and verify signature and SBOM.
- Releases depend on GitHub-hosted runners and `ghcr.io` in addition to llmb.
- Base image fixes reach users with the next release (Dependabot on the digest, nightly releases).
