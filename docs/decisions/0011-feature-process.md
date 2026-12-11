# 0011: Spec-driven features with one human gate

- **Status:** accepted
- **Date:** 2026-12-11
- **Decided by:** Peter

## Context

Development should run largely automatically through agents, while Peter keeps control over what gets
built.

## Decision

- Each feature gets a `spec.md`; Peter approves it by merging the spec pull request. That is the only
  human gate.
- An agent builds it, writes `verification.md`, a second agent reviews, and the building agent merges when
  CI and review are green.
- Hard limit: no rule is weakened and no test skipped to get green; the agent stops and asks instead.

## Consequences

- The flow is described in `docs/features/README.md`.
