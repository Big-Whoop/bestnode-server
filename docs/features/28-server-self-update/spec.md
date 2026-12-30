# F28: Server self-update

- **Status:** built (Peter's instance: nixos-infra plan follows)
- **Repositories:** server
- **Builds on:** F25 §7 and ADR 0041 (the client's self-update, which this one mirrors), F27 (scheduled update, which
  decides *when* the server updates), F06 (restart, replacement games), F24 (held games across a restart).
- **Decision record:** [ADR 0047](../../decisions/0047-server-updates-itself.md).
- **Changed by:** [F53](../53-updates-pause-games/spec.md): early access no longer waits until no game runs; it holds the running games.

## Goal

Step 5 of Peter's scheduled update (F27): "Server datet sich up". Today the server has no version and no releases;
it is updated by whoever runs it, by building a ref or replacing an image. Afterwards a server that is set up for it
installs a newer BestNode server release by itself at the time an admin scheduled, checks it, starts it in the same
JVM, and goes back to the previous version when the new one does not come up.

A server in **early access** mode (Peter, 2026-12-14: "Server nimmt jedes Release (GitHub Releases Page) und
installiert es sobald alle Spiele ausgelaufen sind") needs no admin for that: it takes every new release, pre-releases
included, lets the running games end and then installs it. Peter's instance runs in this mode.

## Scope

In:

- Server **releases**: a version, a release workflow that publishes the server jar and a signed `update.json`.
- **Checking** for new releases and showing them to admins.
- A **launcher** that starts the newest verified server jar from a folder, in the same JVM, and falls back to the
  previous one.
- **Installing** a release at the update of F27, and the **safety net** when it does not start.
- **Early access** mode: every new release, installed once no game runs, without an admin's schedule.
- A rule for **database migrations** so that the previous release still runs on the new schema.

Not in:

- When the server updates, and everything about clients and games: F27.
- The container image and the Compose proposal: F07, which will use the launcher as its entry point.
- Manifests, Kubernetes files or a Compose file for Peter's instances in these repositories (ADR 0010). His instance's
  change is made in `nixos-infra` as part of building this feature (§8), not here. The dev server, which builds a Git
  ref, keeps doing so and uses F27 with the operator replacing the server.
- Backups: a server starts no processes and cannot run `pg_dump`; backups stay the operator's (Peter's nightly
  `bestnode-pg-dump`).

## Behaviour

### 1. Versions and releases

- The server gets a version, `MAJOR.MINOR.PATCH`, independent of the client's. It is in the jar's manifest, in the
  server's `hello` (`software: "bestnode-server 0.11.0"`), on the site settings page and in `/actuator/info`.
- A workflow `release.yml` (dispatched with a version from `main`, like the client's, since agents cannot push tags)
  runs `./gradlew build` on the self-hosted runner, then publishes a GitHub release `vX.Y.Z` with the server jar, the
  launcher jar and `update.json`:

```json
{ "product": "server", "version": "0.11.0", "published": "2026-12-20T10:00:00Z", "runtime": 25,
  "protocol": "0.15", "client": "0.10.0",
  "jar": { "url": "https://github.com/Big-Whoop/bestnode-server/releases/download/v0.11.0/bestnode-server-0.11.0.jar",
           "sha256": "…", "size": 61234567 },
  "notes": "https://github.com/Big-Whoop/bestnode-server/releases/tag/v0.11.0",
  "signature": "<Ed25519 over the canonical JSON without this field>" }
```

- `client` is the client version this server release needs (F27 takes it as the update's client version); the
  release workflow derives it: the oldest client release whose protocol the server accepts
  (`bestnode.link.minimum-protocol`); without one the release fails until a client speaking it is released (Peter,
  2026-12-14: "Sie müssen die gleiche Protokollversion sprechen. Also kann ein Build Prozess das auch automatisch").
- `product: "server"` keeps a client manifest from ever being taken for a server one and the other way round.
- Signed with BestNode's update key (ADR 0041), the same key as the client's: the private half becomes a secret of
  this repository's release workflow too (Peter sets it), the public half is compiled into the server.

### 2. Checking

- At start and every 24 hours (`Flux.interval`), and on **Check now** in the Update card, the server fetches
  `bestnode.update.url` (default the latest release's `update.json`; redirects only to
  `bestnode.update.allowed-hosts`). A manifest whose signature or `product` does not verify is ignored with a WARN.
- The site settings card shows the running and the newest version with its notes. In the default mode a newer
  release is never installed by this: only an update scheduled in F27 installs. In early access mode see §7.
- `bestnode.update.check: false` switches checking off.

### 3. The folder and the launcher

- **Self-update is on when `bestnode.update.folder` is set** (for example `/var/lib/bestnode/app`, a persistent volume)
  and writable; otherwise F27 runs with the operator replacing the server. The card says which.
- The release's launcher jar is the server's entry point (`java -jar bestnode-server-launcher.jar`). It is plain Java in
  a source set of its own, outside the server's ArchUnit rules, like the client's launcher (client ADR 1005): its main
  thread may wait for the switch between versions.
- The launcher starts the newest jar under `<folder>/<version>/` that is verified, needs at most the running Java
  major version and is not marked `broken`, else the server jar it was released with. It loads it in its own class
  loader and starts it in the same JVM (Spring Boot's `JarLauncher`). **No process is started.**
- Without a folder the launcher simply starts its own server jar, so an operator who runs the launcher loses nothing.

### 4. Installing (F27 step 5)

1. **When the update is scheduled** (F27 step 1), the server downloads the jar of the chosen version to
   `<folder>/.partial/`, checks size and SHA-256 from the verified manifest and moves it to `<folder>/<version>/`.
   The card shows "Downloaded and verified" or the error; an update whose jar is not verified cannot be scheduled
   with self-update.
2. **At step 5 of F27**, after the clients were told: the server writes `<folder>/next` (the version), stores the
   update as `updating`, closes its application context (Lifecycles stop, the shutdown of F06 runs, the database
   pool closes) and hands back to the launcher.
3. The launcher makes sure the old version left nothing behind (its non-daemon threads ended within 30 s), then
   starts the new jar in a fresh class loader. If threads are left, it ends the JVM with exit code 75 and the platform's
   restart starts the new version (the launcher prefers `next`).
4. The new version runs its Flyway migrations and starts; F27 step 7 continues the games.

### 5. Safety net

- The new version writes `started` into its folder once it has migrated, listens and its Lifecycles have started.
- If it does not get there within `bestnode.update.start-timeout` (default 3 min), or ends with an error before, the
  launcher marks it `broken`, closes it and starts the previous version, which records the update as `failed` with
  the log lines (F27 step 7: "Update to 0.11.0 failed and was undone").
- The previous version is kept; older ones are deleted after a successful start.
- **Schema rule (ADR 0047):** a release's migrations only add (tables, nullable columns, columns with defaults,
  indexes). Dropping or renaming what the previous release reads happens at the earliest one release after the
  release that stopped reading it. Flyway ignores migrations it does not know (`*:future`), so the previous release
  starts on the newer schema. A check in the build compares the migrations of a pull request with this rule
  (no `drop`, `rename` or `not null` without default in a new migration unless the migration says
  `-- contract: <release that stopped using it>`).

### 6. A new Java runtime

When `runtime` is higher than the running JVM's, the release is not offered for self-update; the card says
"0.12.0 needs Java 26: replace the server's image or runtime". F27 can still schedule it with the operator replacing
the server.

### 7. Early access mode

`bestnode.update.mode`: `scheduled` (default: installs only at an update an admin scheduled in F27) or
`early-access` (Peter's instance). Early access needs self-update (a folder, §3).

- **What counts as a release:** every release on the server's GitHub Releases page, pre-releases included, not only
  the one GitHub calls latest. The server lists them through the GitHub REST API
  (`bestnode.update.releases`, default `https://api.github.com/repos/Big-Whoop/bestnode-server/releases`, no token,
  with `If-None-Match`, so the hourly limit of 60 unauthenticated calls is far away), takes the highest version newer
  than its own, and reads that release's `update.json`. Only a manifest that verifies (signature, `product`,
  runtime) counts; a release without one is skipped with a WARN. Drafts are not listed by GitHub and so never count.
- **Checking:** every 15 minutes (`bestnode.update.early-access-interval`) besides the checks of §2.
- **Installing:** a release found this way starts an update in the sense of F27, without a T chosen by an admin:
  1. the jar is downloaded and verified (§4.1); the update is stored as `scheduled` with `trigger: "early-access"`;
  2. a site-wide F24 **`drain`** of its own (`by: "update"`): no new game anywhere, running games end as always
     (Peter: "sobald alle Spiele ausgelaufen sind"). Clients get `maintenance {phase: "scheduled"}` and, as their
     last game ends, `free` (F27 §3), so they may update early;
  3. when the drain is reached (no game runs), F27's step 4 runs at once without a freeze (there is nothing to
     hold): `maintenance {phase: "update", client, reconnectAt}`, connections closed, then §4.2 to §4.4;
  4. after the start, F27's step 7: the drain is lifted, games are assigned again.
- A newer release that appears while draining replaces the pending one (downloaded and verified first); the drain
  goes on.
- A version marked `broken` (§5) is not taken again; the server waits for the next release.
- An admin can still schedule an update by hand (F27), for example to an older version; while one is scheduled, early
  access does not start another. **Skip this version** on the card cancels a pending early-access update and lifts the
  drain; that version is then left out until a newer one comes.
- A drain can take as long as the longest running game. The card and the banner say "Early access: installing 0.11.0
  once the 3 running games have ended".

### 8. Peter's instance

Building this feature includes switching play.bestnode.org to it (Peter, 2026-12-14: "Direkt machen"): a written plan
in `nixos-infra` (its rules), then the change: the server started by the launcher from a release, a persistent app
folder, `bestnode.update.mode: early-access`. The plan states the instance's current setup, the volume and the
rollback; Peter's answer counts as the confirmation that `nixos-infra` asks for, and the change is not deployed while
a tournament runs. The dev server stays on Git refs.

### Web UI (server)

Inside F27's Update card: running version, newest release with **What's new** and **Check now**, last check, "Self-update:
on (folder /var/lib/bestnode/app)" or "off: the operator replaces the server", the download state, and after an update
**Use previous version** (schedules a return to the kept version through F27, so that clients and games go the same
way); in early access mode "Mode: early access, every release", the pending version and **Skip this version**.
Existing palette names only.

## Acceptance criteria

1. `release.yml` dispatched with `0.11.0` publishes the server jar, the launcher jar and an `update.json` that verifies
   with BestNode's public key; the server reports its version in `hello`, the site settings page and `/actuator/info`.
2. A manifest with a wrong signature, `product: "client"` or a host outside the allowed ones is ignored with a WARN.
3. Without `bestnode.update.folder` the launcher starts its own server jar and the card says the operator replaces the
   server.
4. Scheduling an update with self-update downloads and verifies the jar; a wrong SHA-256 is refused.
5. At F27's step 5 the server closes its context and the launcher starts the new version in the same JVM (same PID),
   which migrates, continues the held games and records `done`.
6. A new version that fails to start within the timeout is marked `broken`, the previous one starts on the newer
   schema and records `failed`.
7. The migration check fails a pull request whose new migration drops a column without a `contract` note.
8. A release needing a newer Java is not offered for self-update.
9. `./gradlew build` green; server rules unchanged except the launcher's own source set, as in the client; no test
   disabled.
10. Early access: a new release (also a pre-release) found by the check sets a drain, no new game starts, running
    games end, then clients get `update`, the server installs and continues assigning games; a release without a
    verifying manifest is skipped; a `broken` version is not taken again; Skip lifts the drain.
11. play.bestnode.org runs from the launcher in early access mode (plan and change in `nixos-infra`).
12. By hand: two releases built with a test key, a scheduled update from the first to the second with a running
    tournament (F27 criterion 12), and one with a second release that throws at start, which is undone.

## Decisions

- The server mirrors the client's update (ADR 0041, client ADR 1005): signed manifest, launcher, same JVM, rollback.
  One mechanism to understand and test, and it needs no platform that restarts processes.
- By default the server installs only an update an admin scheduled (F27); in early access mode it takes every
  release with a verifying manifest by itself, after the running games (Peter, 2026-12-14).
- Self-update is opt-in by configuring a folder; images and Compose (F07) set it, an operator who manages versions
  elsewhere leaves it out.
- Migrations are expand-only per release, so that an undone update finds a schema it can run on.
- ADR 0047 records this.

## Answers

Peter, 2026-12-14: questions 1 to 3 as recommended (same update key with `product`; in the same JVM with exit code 75
as fallback; the server's own version line from `0.10.0`). Question 4: do it directly, his instance runs early access
mode (§7, §8); early access added on his request.

## Open questions

None.
