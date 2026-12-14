# F31: Docker and Podman

- **Status:** built
- **Repositories:** server, client
- **Builds on:** F07 (operation: this feature takes over its image and Compose part, ADR 0010), F16 (Syzygy volume),
  F22 (hard limits, measured footprints), F25 (setup wizard, engine catalogue, client self-update, ADR 0041), F27/F28
  (scheduled update, server launcher and self-update, ADR 0046, 0047), the nightly releases (server PR 116, client
  PR 42).
- **Decision record:** [ADR 0049](../../decisions/0049-container-images.md) (accepted); client ADR 1009 (container
  mode).
- **Verification:** [verification.md](verification.md)

## Goal

Peter, 2026-12-14: "Ich möchte für die sicherheitsbewussten User jetzt sowohl für den Server als auch für den Client
ebenso simple Installation auf Docker ermöglichen. Podman soll auch gehen."

Afterwards a user who prefers containers runs a BestNode **server** (with PostgreSQL) or a BestNode **client** (with
its engines inside the container) from one Compose file and two or three commands, with Docker or with rootless
Podman, on amd64 or arm64. The engines run in a container that sees no file of the user's home, runs as a user
without privileges and can use only the CPUs and memory it was given. The images are public on `ghcr.io`, signed,
and come with an SBOM, so that the user can check what runs.

## Scope

In:

- **Two images**, `ghcr.io/big-whoop/bestnode-server` and `ghcr.io/big-whoop/bestnode-client`, for `linux/amd64` and
  `linux/arm64`, non-root, built from the released jars by the release workflows (and so also by the nightly
  releases), signed with cosign (keyless) and with SBOM and provenance.
- **Server Compose file**: server, PostgreSQL 18, secrets as files, optional Caddy for HTTPS, the commented read-only
  Syzygy volume of F16.
- **Client Compose file**: the client with its settings, downloaded engines and updates in one volume, the web UI on
  `localhost:8357`, an optional read-only folder with the user's own engines, CPU and memory limits.
- **Podman**: the same Compose files work with `podman compose` rootless; Quadlet units for running both as
  systemd services, rootless, with `podman auto-update`.
- **The client in a container** (container mode): UI behind the start key, no tray, no browser, no login item, hard
  limits within the container's limits, engines killed before the client when memory runs out.
- **Updates in containers**: how self-update (ADR 0041, 0047) and image tags fit together.
- **Smoke tests** on GitHub-hosted runners with Docker and with rootless Podman.
- **Docs**: README sections in both repositories, a "Docker or Podman" part on the server's `/play` page.

Not in:

- **Metrics** (F07 keeps them), backups (stay the operator's; the Compose file shows a `pg_dump` command), Kubernetes
  manifests and Helm charts (ADR 0010), Peter's own instances (`nixos-infra`; play.bestnode.org and the dev server do
  not change).
- **Docker Desktop specifics**: the client image runs there too (in its Linux VM, with Linux engines), but on Windows
  and macOS the installers of F25 stay the recommended way; the docs say so.
- **GPU engines** (Lc0 with CUDA and the like): no GPU in the client container. Later, if wanted.
- **Windows containers.**
- Images on Docker Hub (only `ghcr.io`, see open question 4).

## Behaviour

### 1. The images

| | server | client |
|---|---|---|
| name | `ghcr.io/big-whoop/bestnode-server` | `ghcr.io/big-whoop/bestnode-client` |
| base | `eclipse-temurin:25-jre-noble` (Ubuntu 24.04, glibc), pinned by digest | the same, plus `libnuma1`, `libgomp1` (engines of the catalogue need them, F25 PR 33) |
| content | server jar + launcher jar (F28) | client jar + launcher jar (F25) |
| entry point | `java -XX:MaxRAMPercentage=75 -jar bestnode-server-launcher.jar` | `java -Xmx512m -Djava.awt.headless=true -jar bestnode-client-launcher.jar` |
| user | `bestnode`, UID/GID 10001, no shell login, no sudo | the same |
| port | 8080 | 8357 |
| volumes | `/var/lib/bestnode` (`app/`: self-update folder; `syzygy/`: F32 downloads) | `/home/bestnode/.bestnode` (settings, start key, `engines/`, `app/`) |
| set by the image | `BESTNODE_UPDATE_FOLDER=/var/lib/bestnode/app` | `BESTNODE_CONTAINER=true`, `BESTNODE_UI_ADDRESS=0.0.0.0` |
| health | `HEALTHCHECK` on `/actuator/health` (liveness) | `HEALTHCHECK` on the UI's port (a plain TCP check, no key needed) |

- The images are built from a `Containerfile` in each repository (`container/Containerfile`), readable and buildable
  by anyone with `docker build` or `podman build` from a checkout and the released jar. Labels follow OCI
  (`org.opencontainers.image.version`, `.revision`, `.source`, `.licenses`).
- Nothing in the image is writable but `/tmp` (expected as tmpfs) and the volume; the Compose files run both with a
  read-only root file system.
- **Tags:** a release `X.Y.Z` gets `X.Y.Z`, `X.Y`, `X` and `latest`; a pre-release `X.Y.Z-suffix` gets only that tag
  and `early-access`. Every tag is a multi-arch index (amd64, arm64). `X.Y.Z` is never moved: base image fixes come
  with the next release (Dependabot proposes base digest updates, the nightly release ships them).
- **Signature and SBOM:** every image is signed with cosign keyless (GitHub OIDC, Sigstore's public log); Buildx
  attaches an SPDX SBOM and a provenance attestation. The README shows the `cosign verify` command with the expected
  identity (`https://github.com/Big-Whoop/bestnode-<x>/.github/workflows/release.yml@refs/heads/main`).

### 2. Building in the release workflows

- `release.yml` of both repositories gets a job `image` after the jar job: on GitHub-hosted runners (`ubuntu-24.04`
  for amd64, `ubuntu-24.04-arm` for arm64, both free for public repositories; no QEMU, no Docker on llmb, ADR 0013
  stays true for llmb), it takes the jars from the jar job, builds per architecture with Buildx, pushes by digest,
  then merges the index and signs it. Permissions: `packages: write`, `id-token: write`, only in this job.
- Order: images are pushed by digest **before** the GitHub release is created; the tags (`latest`, `X`, `X.Y`) move
  only after the release was created. A failed image job fails the release; no GitHub release without images.
- The release also attaches the Compose files: `bestnode-server-compose.tar.gz` (server: `compose.yaml`,
  `.env.example`, `Caddyfile`, `quadlet/`) and `compose.yaml` (client), with the release's version as the default
  tag, so that the README's `releases/latest/download/...` links work.
- The nightly workflows (server PR 116, client PR 42) dispatch `release.yml`, so nightly releases get images without
  a change there.
- A workflow `container.yml` runs the smoke tests (§8) on pull requests that touch `container/**`, `Containerfile`,
  the Compose files or the workflow, and in `release.yml` before anything is pushed. The client's jar for it comes
  from the jar job on llmb (only there the protocol is reachable, ADR 0020), the server's is built on the
  GitHub-hosted runner.

### 3. The server with Compose

`container/compose.yaml` in the server repository (with `container/.env.example`, `container/Caddyfile`, and the
README section "Running a server with Docker or Podman"):

```sh
mkdir bestnode && cd bestnode
curl -LO https://github.com/Big-Whoop/bestnode-server/releases/latest/download/bestnode-server-compose.tar.gz
tar xzf bestnode-server-compose.tar.gz      # compose.yaml, .env.example, Caddyfile
cp .env.example .env                        # set BESTNODE_SITE_URL, optional SMTP
mkdir -p secrets && openssl rand -hex 32 > secrets/database-password
docker compose up -d                        # or: podman compose up -d
docker compose logs server | grep "initial password"   # F13: sign in as admin
```

- **Services:** `db` (`postgres:18`, named volume on `/var/lib/postgresql`, the path the 18 image uses; no port on
  the host; health check `pg_isready`), `server` (starts once `db` is healthy; port `127.0.0.1:8080:8080` by default,
  so that only a reverse proxy on the host reaches it), and `caddy` in the profile `https` (ports 80 and 443,
  certificates from Let's Encrypt for the host name in `.env`, WebSocket upgrades on `/ws/client`, SSE without
  buffering, as the README's reverse proxy notes say).
- **Secrets as files**, never in environment variables or the image: the database password (also for PostgreSQL
  through `POSTGRES_PASSWORD_FILE`) and, if set, the SMTP password are Compose secrets mounted under `/run/secrets/`;
  the server reads them through Spring's `configtree` import (`spring.config.import: optional:configtree:...`). The
  same works with Podman secrets in the Quadlet units.
- **Hardening** in the Compose file: `read_only: true`, `tmpfs: /tmp`, `cap_drop: [ALL]`,
  `security_opt: [no-new-privileges:true]`, a `pids_limit`; for `db` only the capabilities its entry point needs. The
  networks: `db` only on an internal network without a route out; the server needs one out for mail and self-update.
- **Syzygy** (F16): a commented read-only volume `./syzygy:/syzygy:ro` and `BESTNODE_SYZYGY_PATHS=/syzygy`, with the
  sizes from F16. If F32 (tablebase download) is built, the image sets `BESTNODE_TABLEBASE_FOLDER=/var/lib/bestnode/syzygy`
  on the server's volume, next to `app/` and separate from it, so that downloaded tables survive a new image.
- **Version:** `image: ghcr.io/big-whoop/bestnode-server:${BESTNODE_VERSION:-latest}`; the README shows pinning to a
  version or a digest.
- **Backup:** a comment with `docker compose exec db pg_dump -U bestnode bestnode > backup.sql`.

### 4. The client with Compose

`container/compose.yaml` in the client repository:

```sh
mkdir bestnode-client && cd bestnode-client
curl -LO https://github.com/Big-Whoop/bestnode-client/releases/latest/download/compose.yaml
docker compose up -d                        # or: podman compose up -d
docker compose logs client | grep "web UI"  # http://localhost:8357/?key=...
```

The link opens the client's web UI; from there everything is as with the installers: the setup wizard (F25) signs it
in to a server, takes the share of the computer, downloads engines from the catalogue into the volume and switches
auto-join and connect at start on. The server's `/play` page (§9) gives the same three lines.

- **One volume** `bestnode-client` on `/home/bestnode/.bestnode`: `client.yaml`, the start key, `engines/` (catalogue
  downloads), `app/` (self-update). A named volume, so that Docker and rootless Podman give it to UID 10001 without
  `chown` (§6).
- **Own engines:** a commented bind mount `./engines:/engines:ro,z`; in the UI the user adds `/engines/<file>` like
  any engine. The engines must be Linux builds for the architecture; the README explains how to add a missing
  library with a two-line `Containerfile` `FROM ghcr.io/big-whoop/bestnode-client`.
- **Port:** `127.0.0.1:8357:8357`: only this machine reaches the UI. Changing it to `8357:8357` makes it reachable
  from the network, behind the start key and over plain HTTP, as ADR 1003 says.
- **Limits:** `cpus:` and `mem_limit:` commented in the file with an example ("give BestNode 8 CPUs and 16 GB"); the
  client takes them over (§5).
- **Hardening** as for the server; the engines run as UID 10001 like the client, with `no-new-privileges` and no
  capabilities. The container needs outbound HTTPS (server, catalogue downloads, updates) and nothing inbound but the
  UI.
- `restart: unless-stopped` replaces "start at login".

### 5. Container mode of the client

The image sets `BESTNODE_CONTAINER=true` (`bestnode.container`, a property of `StartProperties` or its own record;
withheld from engines like every `BESTNODE_*` variable). In container mode:

- **Web UI:** bound to `0.0.0.0` inside the container, so the start key of ADR 1003 is needed. The client logs the
  UI's address as `http://localhost:<port>/?key=…` (the published port), not the container's own addresses, which no
  browser reaches. The key stays new at every start (ADR 1003).
- **No tray** (F29), **no browser opening**, **no login item**: the tray is off, `open-browser` is false, the General
  tab and the wizard hide "Start at login" and say "The container's restart policy starts the client.". Device
  authorization (F25) shows its link and code to click instead of opening a browser.
- **Hard limits within the container:** the machine the Play tab shows is the container: CPUs =
  `Runtime.availableProcessors()` (Java takes `cpu.max` and the cpuset into account), memory = the container's memory
  limit (`memory.max`, which the JVM's `OperatingSystemMXBean` reports). The automatic thread limit is the smaller of
  the physical cores and those CPUs (today it is the physical cores, which in a container with `cpus: 4` on a 16-core
  host would be 16). The automatic memory limit is the smaller of 75 % of that memory and that memory minus 1 GB for
  the client's JVM. A limit set above what the container allows is refused with "The container allows 4 CPUs and
  16 GB". The Play tab shows "Container: 4 CPUs, 16 GB" next to the host's cores.
- **Out of memory:** the engines and the JVM share the container's memory. So that the kernel kills an engine and not
  the client when the limit is reached, the client raises every engine process's `oom_score_adj` to 1000 right after
  starting it (a file write through `LocalMachine`, ADR 1002, allowed without privileges). An engine killed this way
  ends like any crashed engine (its game is lost on time or by the crash, as today), and the client logs
  "engine X was killed for lack of memory (container limit 16 GB)". This applies on every Linux, not only in
  containers.
- **Updates:** see §7.

### 6. Podman

- **Rootless with Compose:** `podman compose up -d` with the same files (tested with Podman's Compose provider and
  `podman-compose`). Named volumes avoid the UID mapping problem of rootless Podman: the image's directories are owned
  by 10001 and Podman copies that to a new named volume. Bind mounts (own engines, Syzygy) need only to be readable by
  others; on SELinux hosts (Fedora, RHEL) the `z` option in the file relabels them.
- **Quadlet:** `container/quadlet/` in both repositories with `.container`, `.volume` and `.network` units (and a
  `.pod` for server and database) for `~/.config/containers/systemd/`; `systemctl --user daemon-reload && systemctl
  --user start bestnode-server`. They set `AutoUpdate=registry`, so that `podman auto-update` (its timer) pulls a new
  image of the tag and restarts the service; secrets as Podman secrets (`podman secret create`). The README shows
  `loginctl enable-linger` for a service that runs without a login.
- **Rootful Podman and Docker rootless** work the same; they are not tested separately.

### 7. Updates in containers

Two ways exist side by side, and the user chooses with one setting:

- **Image updates** (always possible): a new image tag, pulled by `docker compose pull && docker compose up -d`,
  `podman auto-update`, or a tool like Renovate. Both launchers start the image's own jar whenever it is newer than
  every version in the update folder (they already do: a folder version runs only if it is newer than the bundled
  one), so a pulled image always wins over an older self-update.
- **Self-update into the volume** (default **on**, recommended in open question 1): the server's launcher has its
  folder on the volume (`/var/lib/bestnode/app`) and installs only at an update an admin schedules (F27/F28, mode
  `scheduled`), so the operator still decides when; the client installs signed releases into `~/.bestnode/app` as
  with the installers (ADR 0041), between games. This keeps F27 working unchanged (at T the server updates itself and
  clients that the server would refuse update themselves), which a pinned image cannot do by itself: a server whose
  update is off stops at T with exit code 0, and `restart: unless-stopped` starts the same image again.
- **Off:** `BESTNODE_UPDATE_FOLDER=` (server) or `BESTNODE_UPDATE_CHECK=false` (client) in `.env`. The image is then
  exactly what runs; the server at T stops as F27 describes for "the operator replaces the server", the client shows
  "A newer client is needed: pull the new image" where it would install.
- A release that needs a newer Java runtime than the image has (F25 §7, F28 §6) is not installed into the volume; the
  UI says "Pull the new image" instead of linking the installers.
- The site settings card (F28) and the client's General tab say "Running 0.11.2 from the update folder; the image has
  0.11.0" when the two differ.

### 8. Smoke tests

On GitHub-hosted `ubuntu-24.04` (Docker and Podman are installed there), for each of Docker and rootless Podman:

1. Build both images locally from the jars and the `Containerfile`s.
2. Start the server Compose file with a generated secret; wait for health; read the initial admin password from the
   log (F13); sign in over the API.
3. Start two clients with the client Compose file (two projects, ports 8357 and 8358), open their UI with the logged
   key, have each download Stockfish from the catalogue (F25), sign in by device authorization through the API, and
   connect.
4. Run a 2-game tournament at 10+0.1 and check that both games end with a result.
5. Check the containers: user 10001, read-only root, no capabilities (`docker inspect` / `podman inspect`).

Arm64 is checked by building on `ubuntu-24.04-arm` and starting the server and one client's UI there.

### 9. The `/play` page and docs

- `/play` (F25) gets a second tab or section "Docker or Podman" next to the installers: the three lines of §4 and a
  link to the client README's container section. `bestnode.client-download.container-image` (default
  `ghcr.io/big-whoop/bestnode-client:latest`) and the Compose file's URL are configuration, like the other download
  links.
- Server README: "Running a server with Docker or Podman" replaces "Until F07 brings a container image"; client
  README: "Install with Docker or Podman" next to the installers, with when to prefer which (containers: Linux
  servers, headless machines, isolation from the home folder; installers: desktops, Windows, macOS).
- Both READMEs: how to verify the signature, how to pin a version, how to turn self-update off.

## Acceptance criteria

1. `ghcr.io/big-whoop/bestnode-server` and `ghcr.io/big-whoop/bestnode-client` exist publicly with tags `X.Y.Z`,
   `X.Y`, `X`, `latest` for a release and `X.Y.Z-suffix`, `early-access` for a pre-release; each is an index with
   `linux/amd64` and `linux/arm64`.
2. Each image verifies with `cosign verify` against the release workflow's identity and has an SBOM and a provenance
   attestation.
3. Both images run as UID 10001, start with a read-only root file system and `cap_drop: ALL`, and contain no
   secret (checked in the smoke test and by reading the `Containerfile`s).
4. A release whose image job fails creates no GitHub release and moves no tag.
5. The server Compose file starts server and PostgreSQL 18 with Docker and with rootless Podman (`podman compose`);
   the database password reaches both only as a file; the initial admin password is in the log.
6. The `https` profile serves the site through Caddy with WebSocket and SSE working (checked by hand once on a host
   with a public name, written in `verification.md`).
7. The client Compose file starts the client with Docker and with rootless Podman; the log shows
   `http://localhost:8357/?key=…`; that link opens the UI; without the key the UI refuses every request (ADR 1003).
8. In container mode the tray, browser opening and "Start at login" are absent; device authorization shows link and
   code.
9. With `cpus: 2` and `mem_limit: 4g` the Play tab shows the container's 2 CPUs and 4 GB, the automatic limits are
   2 threads and 3 GB, and a limit of 3 threads is refused.
10. An engine that exceeds the container's memory is killed while the client keeps running and reports it (test with
    a fake engine allocating memory, on Linux).
11. Catalogue downloads land in the volume and survive `docker compose down && docker compose up -d`; so do settings
    and the update folder.
12. A pulled image newer than the folder's self-updated version runs the image's version (launcher test, both
    repositories).
13. With self-update on, a scheduled update (F27) in the Compose setup installs the new server version into the
    volume and the server comes back on it; with `BESTNODE_UPDATE_FOLDER=` it stops with exit 0 and restarts on the
    image's version.
14. The smoke test of §8 is green on Docker and rootless Podman; the Quadlet units pass
    `/usr/lib/systemd/system-generators/podman-system-generator --user --dryrun`.
15. `/play` shows the Docker/Podman section; both READMEs have the container sections of §9.

## Decisions

- **Containerfile and Buildx instead of Jib** (ADR 0049, amends ADR 0010 and 0013): the client image needs system
  libraries for engines, which Jib cannot install; one way for both images; the file is what a cautious user reads.
  Built on GitHub-hosted runners (native arm64, free for public repositories), not on llmb.
- **`eclipse-temurin:25-jre-noble`** as base: glibc, because the catalogue's Linux engines are glibc builds (no
  Alpine); a full JRE, because a jlinked runtime saves little next to the engines and complicates the base updates.
- **Self-update on in the images, image always wins when newer** (open question 1).
- **The start key stays** for the client UI in the container rather than a host network or a fixed key: published on
  `127.0.0.1` only, behind the key also against other containers on the same network.
- **`oom_score_adj` for engines** on every Linux, because the JVM must outlive an engine that takes too much memory.

## Open questions

1. **Self-update in containers.** Recommended: **on by default** in both images (server only at an admin-scheduled
   update, client as with the installers), with one setting to turn it off, and a newer image always wins. The
   alternative is **off by default** (the usual container way: the image is exactly what runs, updates only by pulling
   or `podman auto-update`); then F27's step 5 needs the operator for every server update, and clients that the server
   refuses after an update stay offline until their owner pulls. Which default?
2. **Jib or Containerfile.** Recommended: Containerfile for both (ADR 0049). The alternative keeps Jib for the server
   (as ADR 0010 says) and uses a Containerfile only for the client.
3. **Client data in a named volume or a folder next to `compose.yaml`?** Recommended: named volume (works with rootless
   Podman without `chown` or `keep-id`); a folder (`./data`) is easier to look into and back up, but needs
   `userns_mode: keep-id:uid=10001,gid=10001` on Podman and `chown 10001` on Docker.
4. **Registry:** only `ghcr.io` (recommended: free, next to the releases, same identity for signatures), or also
   Docker Hub (more familiar, but another account, rate limits, a secret)?
5. **Feature number:** this spec is F31 and takes over F07's image and Compose part, F07 keeps metrics. Or should it
   be F07 itself (the backlog row then grows by the client and Podman)? Recommended: F31, as here.
