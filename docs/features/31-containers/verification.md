# F31: Verification

- **Pull requests:** server [#121](https://github.com/Big-Whoop/bestnode-server/pull/121), client
  [#44](https://github.com/Big-Whoop/bestnode-client/pull/44), both on branch `claude/project-thread-hixsg5`.
- **Built by:** Claude (the F31 spec thread), after F28 and F32.
- **Reviewed by:** a second Claude agent; its findings are fixed in the commits "F31: review findings" of both PRs.
- **Where:** a Linux container with Docker 28 and rootless Podman 4.9.3 (podman-compose 1.0.6, Ubuntu 24.04), no
  systemd, no access to GitHub from inside containers (a TLS proxy). The release jobs run for the first time with
  the next release.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Public images with the tags, an index for amd64 and arm64 | `release.yml` `image` (native amd64 and arm64 runners, push by digest) and `tags` jobs in both repositories | open: first release; GHCR may make a new package private, then Peter sets it public once |
| 2 | `cosign verify`, SBOM and provenance | `tags` signs (`--recursive`) and verifies with the README's identity; buildx `--sbom=true --provenance=mode=max` | open: first release |
| 3 | UID 10001, read-only root, no capabilities, no secret | both smoke tests: `id -u`, `ReadonlyRootfs`, `CapEff` 0 in `/proc/1/status`, `/opt/bestnode` not writable, the database password not in `inspect`; the `Containerfile`s hold no secret | pass (Docker and Podman) |
| 4 | A failed image job: no release, no tag moves | `release` needs `image`; `tags` needs `release` | pass (by reading); first release |
| 5 | Server + PostgreSQL 18 with Docker and rootless Podman; password only as a file; initial password in the log | server `container/smoke-test.sh docker` and `podman`: liveness, initial admin signs in over `/api/session`, `/run/secrets/BESTNODE_DATABASE_PASSWORD` readable, data survives down and up | pass |
| 6 | HTTPS through Caddy with WebSocket and SSE | `compose.https.yaml` starts; not checked with a public name | open: by hand on a host with a public name |
| 7 | Client with Docker and rootless Podman; key link in the log; 401 without it | client `container/smoke-test.sh docker` and `podman`: `The web UI is at http://localhost:8357/?key=…`, `/api/settings` 401 without the key, the key link lets the script in | pass |
| 8 | No tray, browser or login item; device authorization shows link and code | container mode: tray and browser off, `loginItem` unavailable with "the container's restart policy starts the client"; the smoke test signs in by the logged code (`Approve this client on … with the code …`) | pass |
| 9 | `cpus: 2`, `mem_limit: 4g`: 2 CPUs and 4 GB, automatic 2 threads and 3 GB, 3 threads refused | by hand: machine view `logicalCpus 2, memoryMb 4096, threads 2, limitMemoryMb 3072, container true`; `HardwareTests#inAContainerTheMachineIsWhatTheContainerAllows`; `footprint.test.ts`; `Settings.checkLimits` refuses `threads: 3` | pass |
| 10 | An engine over the container's memory is killed, the client lives and reports it | by hand: Stockfish with `Hash` 8192 in a 4 GB container, `oom_score_adj` 1000 (the JVM 0); the kernel killed Stockfish, the client logged "was killed from outside (SIGKILL), most likely … memory"; `ReactiveProcessTests#aStartedProcessIsTheFirstToGoWhenMemoryRunsOut` | pass (with a real engine, not a fake one) |
| 11 | Catalogue downloads, settings and the update folder survive down and up | settings and engines: client smoke test ("settings and engines survive down and up"); catalogue downloads in the smoke test without `BESTNODE_ENGINE`, which `release.yml` runs on GitHub's runners | pass for settings; catalogue: first CI run (the sandbox cannot reach GitHub from containers) |
| 12 | A newer image wins over the folder's version | server `LauncherTests#aNewerImageWinsOverTheVersionOfTheFolder`, `SelfUpdateTests#saysWhenAVersionOfTheFolderRunsInsteadOfTheInstallationsOwn`; client: the launcher already prefers a newer bundled jar (`LauncherTests`, F25) | pass |
| 13 | A scheduled update in the Compose setup installs into the volume; with `BESTNODE_UPDATE_FOLDER=` the server stops | the image sets the folder on the volume, the launcher is the entrypoint (F28's path, verified there by hand); `restart: unless-stopped` starts it again | open: with the first two releases that have images |
| 14 | Smoke tests green on Docker and rootless Podman; Quadlet dry-run | both repositories, both engines, the client's with a two-game tournament at 10+0.1 against a server from the server's Compose file (results e.g. `1/2-1/2, 0-1`); `podman-system-generator --user --dryrun` for both sets of units; `container.yml` runs them on every change of `container/` | pass |
| 15 | `/play` section, README sections | `PlayPage.tsx` "With Docker or Podman instead" with the commands and a link to the client README; server README "With Docker or Podman", client README "With Docker or Podman" | pass |

`./gradlew build` is green in both repositories (the client once had `DesktopPortalTests` fail on a D-Bus disconnect
race, untouched by F31, green three times alone and on main).

## Deviations from the spec

- **HTTPS is a second Compose file** (`compose.https.yaml`) instead of a profile: podman-compose 1.0.6 ignores
  profiles and started Caddy always.
- **No Quadlet `.pod`:** Podman 4.9 (Ubuntu 24.04) has none; the units use two networks instead.
- **Fully qualified image names** (`docker.io/library/postgres:18`), because Podman does not resolve short names
  without a registry configuration.
- **`latest` is the default tag in the repositories' Compose files**; the release's copies name the release's version.
- **The client UI uses the same port inside and outside** (`BESTNODE_UI_PORT`), because it answers only to the host
  and port the browser uses (ADR 1003); a published port of its own would be refused.
- **`/play` gets `compose-url` and `container-docs-url`**, not `container-image`: the page never shows the image name.
- **The login item is shown as unavailable** in a container, with the reason, rather than hidden.
- **`oom_score_adj` is written by `ReactiveProcess`** right after the start, not through `LocalMachine` (client ADR
  1009 amends 1002 for it): it must be set before the engine gets its first `setoption`.
- **The OOM message does not name the container's limit**, and it also appears for an exit code 137 an engine passes
  on itself.
- **The client's update card** says it runs in a container and that a new runtime needs a new image, not which
  version the image has next to the folder's.
- **cosign identity of the client** accepts the tag and main refs (`release.yml@refs/(heads/main|tags/v…)`), because
  the client also releases on a pushed tag.
- **Init in the client container** (`init: true`, `RunInit=true`), so that what engines leave behind is reaped.

## Not checked here

- arm64 (the release builds and smoke-tests it on `ubuntu-24.04-arm`), Caddy with a certificate, cosign and GHCR.
- `podman compose` through the docker-compose provider: the sandbox has no systemd, so Podman's health checks never
  turn healthy and `depends_on: service_healthy` waits forever; podman-compose was used instead. GitHub's runners
  have systemd.
