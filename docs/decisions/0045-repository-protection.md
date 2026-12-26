# 0045: Both repositories are protected by rulesets, and fork pull requests stay off the runners

- **Status:** accepted
- **Date:** 2026-12-14
- **Decided by:** Peter (asked for the usual branch protection once the repositories went public)

## Context

The repositories are public. Their CI runs on self-hosted runners on llmb in Peter's LAN (ADR 0013), and a build
runs the code of the pull request, its build scripts included. Peter is the only human: he merges spec pull
requests, agents merge implementation pull requests themselves through the API once CI and the review are green,
and the client's release workflow creates the tag `vX.Y.Z` from main with `GITHUB_TOKEN`.

## Decision

- **Ruleset `main`** ([`docs/github/ruleset-main.json`](../github/ruleset-main.json)) on the default branch of both
  repositories: no deletion, no force push, changes only through pull requests, squash only, linear history, and the
  check `build` of GitHub Actions green. `build` reports on every pull request, a spec pull request too (it skips the
  build steps, not the job). No approving review is required, because nobody could give it, and nobody bypasses the
  ruleset, so an agent's merge through the API cannot skip a red build either. The branch need not be up to date with
  main before merging, so parallel pull requests do not have to rebase each other.
- **Ruleset `release tags`** ([`docs/github/ruleset-release-tags.json`](../github/ruleset-release-tags.json)) on
  `refs/tags/v*`: a release tag is never moved or deleted. Creating one stays open, so the release workflow keeps
  creating it with `GITHUB_TOKEN`.
- **Fork pull requests never reach the runners.** `ci.yml` picks a GitHub-hosted runner for a pull request whose head
  is in another repository and fails there with an explanation. A maintainer who wants the change pushes it to a
  branch here. Since a fork can change `ci.yml` as well, GitHub asks for approval before any workflow of an outside
  contributor runs; Peter approves none whose `.github/` changed.
- **Settings:** squash merge only; secret scanning with push protection; Dependabot alerts; private vulnerability
  reports; the workflow token reads only unless a workflow asks for more and approves no pull requests; only
  GitHub's own actions run.

Agents' tokens may not change rulesets or settings, so Peter applies them with
[`docs/github/apply-protection.sh`](../github/apply-protection.sh); the JSON files here are what is meant to be live.

## Consequences

- A pull request from a fork shows `build` waiting for approval, and red once approved; it cannot be merged as it is.
- Creating a `v*` tag stays open to everyone with write access (Peter and the agents), as before; such a tag starts the
  client's release, which runs on llmb and gets the update key. Agents do not push tags (they dispatch the release).
- Pushing straight to main is refused for everyone. In an emergency Peter switches the ruleset off and on again.
- (Replaced by [0069](0069-ready-for-new-vulnerabilities.md).) Dependabot security updates are not switched on: their pull requests would build on llmb and need an agent to
  handle them. Gradle dependencies show in the alerts only once the dependency graph gets them submitted.
