# 0069: The update key belongs to main, dependencies are checked daily, installations learn of an outdated Java

- **Status:** accepted
- **Date:** 2026-12-26
- **Decided by:** Peter ("dann setzen wir 1-3 um", 2026-12-26)
- **Amends:** [0041](0041-client-updates-itself.md), [0045](0045-repository-protection.md),
  [0047](0047-server-updates-itself.md)

## Context

In autumn 2026 vulnerabilities came out several times faster than the year before, among them one in Java itself
(CVE-2026-114938, "Java4Shell"), and stolen CI credentials were used to push workflows that read secrets. BestNode had
three gaps: the update key was a repository secret, which a workflow on any pushed branch can read; nothing told us of
new versions of the Java libraries; and a client's self-update replaces the jar but never the Java beside it.

## Decision

- **The update key is a secret of the environment `release`**, which only `main` may use, in both repositories. The
  jobs that sign name that environment. The client is released only by a dispatch from main, no longer by a pushed tag.
- **Server and client trust a list of public keys**; a manifest counts when one of them signed it. The first signs, the
  second is a backup key, whose private half only Peter has, offline (made 2026-12-26). It allows changing the signing
  key without every client being installed again by hand.
- **Dependabot proposes updates daily** for the libraries (Gradle), the web UIs (npm) and the base images, after a
  cooldown of 7 days (images 2), in which a manipulated package is usually found. **A daily security check** by an
  agent ([`security-check.md`](../security-check.md)) merges them when they are green, and takes a release that fixes a
  vulnerability concerning BestNode at once. This replaces 0045's "Dependabot security updates are not switched on".
- **npm runs no install scripts** (`.npmrc`): no package of ours needs one, and they are the usual way in.
- **`update.json` of the client names the Java its installations bring along** (`runtimeVersion`, the oldest among the
  packages and images). An installation whose own Java is older says so in its web UI: an AppImage with automatic
  updates replaces itself for the next start, once the release's jar runs in it, the others link the installer or ask for the new image. This happens
  also when the client itself is current. Packages are built with exactly
  the JDK files whose SHA-256 is pinned in the client's repository (amended 2026-12-29, after the break-in at Temurin:
  Peter approved releasing with pinned files that are older than an incident instead of waiting for its all-clear).

## Consequences

- Whoever can merge into main can still release: no approving review is required (0045). The environment closes the
  way over a branch, not that one.
- Dependabot's pull requests build on llmb like every branch of this repository, that is, code of a new library version
  runs there before anyone read it; the cooldown is the protection.
- A new Java release makes a client release worthwhile without a change in the code; the daily check dispatches it.
- Clients before this decision ignore `runtimeVersion` and stay silent until they updated themselves.
- A client that skipped every release between two key changes trusts neither key and is installed again by hand.
