# The daily security check

An agent runs this once a day (ADR 0069). It keeps BestNode's dependencies, base images and bundled Java free of known
vulnerabilities. It reports to Peter only when something needs him or when a vulnerability concerned BestNode; a day
without either ends silently.

## 1. What is new

- Open Dependabot pull requests in both repositories.
- Advisories since the last run, by web search and the projects' own pages, for what BestNode runs on: Spring
  (Boot, Framework, Security), Netty and Reactor Netty, Jackson, PostgreSQL and its drivers, Java 25 (Temurin), Caddy,
  Node.js, Vite, React, and the rest of `gradle/libs.versions.toml` and the `package.json` files.
- Vulnerability databases lag behind for Maven packages (OSV did not know Netty's CVE-2026-142450 weeks after its
  publication): "no finding" there is no all-clear.
- The Java patch version: `runtimeVersion` in the latest client release's `update.json` against Temurin's newest.
- The state of the suppliers themselves: an incident at Temurin, npm, Maven Central or GitHub is a reason to wait.

## 2. What to do

| Finding | Action |
|---|---|
| A fixed vulnerability that BestNode's configuration can reach | Raise the version at once, without the cooldown, in a pull request with tests; merge when green; dispatch the nightly workflow instead of waiting for the night. Tell Peter |
| A fixed vulnerability that BestNode does not reach | Raise the version the same day; the nightly releases it |
| A Dependabot pull request, cooldown over, build green | Read the release notes, merge |
| A Dependabot pull request that is red | Fix it on a branch of our own if it is small, else leave it open and note why |
| A newer Java patch than the client's `runtimeVersion` | Raise the five checksums in the client's `.github/actions/pinned-java/temurin.sha256` (its `docs/releasing.md`) and the image's digest in `container/Containerfile` to that Java first (else `runtimeVersion`, the oldest of all, stays where it is), merge, then dispatch `release.yml` with the next patch version, once per Java version |
| A vulnerability without a fix that BestNode reaches | Tell Peter at once, with a way to mitigate it. Nothing about it in public places |
| A supplier with an open incident | Nothing new from it until it gives the all-clear: no pin moves to a file published after the incident began. Releases with files pinned before go on (ADR 0069) |

The rules for every change apply: architecture rules stay, no test is disabled, the review is done by a second agent.
A major version, a new dependency or a change of a rule goes to Peter. The live site gets updates through its own
self-update (F28), never by hand; it holds the running games and lets them go on afterwards (F53).

Never in a public place, that is, in an issue, a pull request, a commit or a branch name: that BestNode is vulnerable
to something not yet fixed on play.bestnode.org. "Raise Netty to 4.2.22" is enough.

## 3. The update key

The private half that signs is the secret `BESTNODE_UPDATE_KEY` of the environment `release` in both repositories; the
backup key exists only offline with Peter. It protects only the installations that run a release with its public half in
`BESTNODE_KEYS`; older ones trust the signing key alone. [`github/update-key.sh`](github/update-key.sh) makes keys and
puts them in place; only Peter runs it.

**Changing the signing key** (planned, or when it is lost or leaked): the new public half joins `BESTNODE_KEYS` in the
server's `ReleaseProperties` and the client's `UpdateProperties`; a release signed with a key that is already trusted
carries it to the installations; only then `update-key.sh protect` makes the new key the signing one (the release
workflows refuse a signature that the release before does not trust). When the old key leaked, that release is signed
with the backup key and drops the leaked one at the same time.
