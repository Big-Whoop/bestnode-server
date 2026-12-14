# F28: Verification

- **Pull request:** server, branch `claude/project-thread-k8xhen` (link in the PR description). No client change:
  the client already updates itself (F25); a server manifest carries `product: "server"`, which the server requires.
- **Built by:** Claude (the F27/F28 spec thread), on main after F27 (#111); the migration is
  `V21__site_update_trigger.sql`.
- **Reviewed by:** a second Claude agent (see the pull request).

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | `release.yml` publishes both jars and an `update.json` that verifies; the version in `hello`, the site settings and `/actuator/info` | `release.yml` signs like the client's and verifies the manifest with the compiled-in public key before it publishes; `ManifestTests`; by hand: clients logged `Connected … (bestnode-server 0.10.1)`, `GET /api/site/release` showed `0.10.1`; `/actuator/info` from `buildInfo` | pass (workflow: first dispatch will tell) |
| 2 | A wrong signature, `product: "client"` or a host outside the allowed ones is ignored with a WARN | `ManifestTests` (other key, client product, missing product, tampered), `Releases` allowed hosts and redirects | pass |
| 3 | Without a folder the launcher starts its own jar; the card says the operator replaces the server | `LauncherTests#startsOnlyItsOwnJarWithoutAnAppFolder`; `SelfUpdate` view note "not started by its launcher" / "no bestnode.update.folder" | pass |
| 4 | Scheduling with self-update downloads and verifies; a wrong SHA-256 is refused | `SelfUpdateTests#downloadsAndVerifiesTheVersionBeforeAnUpdateToItAndHandsOverAtTheUpdate`, `#refusesAWrongChecksumANewerJavaAnotherVersionAndAnUndoneOne`; by hand: `PUT /api/site/update` with 0.10.2 downloaded and verified it first | pass |
| 5 | At T the context closes and the launcher starts the new version in the same JVM, which migrates, continues the games and records `done` | by hand: PID 25529 ran 0.10.1, at 19:11:33 switched to 0.10.2 (started 19:11:39, same PID), update `done`, the interrupted game continued as a replacement game at 19:13:41 once both clients were back; `LauncherTests` | pass |
| 6 | A version that does not start is `broken`, the previous one starts and records `failed` | by hand: early access installed 0.10.3 (its main throws); the launcher marked it broken, started 0.10.2 in the same PID, which recorded `failed` ("0.10.3 did not start: IllegalStateException …"); `LauncherTests`, `ScheduledUpdateTournamentsTests#anUndoneVersionFailsTheUpdateAndAPendingEarlyAccessUpdateGoesOnAfterAStart` | pass |
| 7 | The migration check fails a migration that drops without a `contract` note | `MigrationRulesTests` (from V20 on) | pass |
| 8 | A release needing a newer Java is not offered | `SelfUpdateTests#refusesAWrongChecksumANewerJavaAnotherVersionAndAnUndoneOne` | pass |
| 9 | `./gradlew build` green; rules unchanged except the launcher's source set; no test disabled | `./gradlew build` (3008 tests); ArchUnit analyses `ch.fahsel.bestnode.server` only, the launcher is `ch.fahsel.bestnode.launcher` | pass |
| 10 | Early access: drain, update once no game runs; unverifiable release skipped; broken not taken again; Skip lifts the drain | `ScheduledUpdateTournamentsTests#earlyAccessDrainsEveryTournamentAndUpdatesOnceNoGameRuns`, `#anUpdateAnAdminScheduledGoesBeforeEarlyAccessAndANewerReleaseReplacesThePendingOne`, `SelfUpdateTests#earlyAccessLeavesOutSkippedUndoneAndOlderVersions`; by hand: pre-release 0.10.3 found, drain with 1 running game, update once none ran, not taken again after it was undone | pass |
| 11 | play.bestnode.org runs from the launcher in early access | nixos-infra plan, after this PR (not while a tournament runs) | open |
| 12 | By hand: two releases with a test key, a scheduled update with a running tournament, a release that throws at start | this file's rows 5, 6, 10: test key, releases served from a local HTTP server, Postgres 16, two Stockfish clients | pass |

## Deviations from the spec

- **No "Use previous version" button:** an admin schedules the kept version through F27 like any other version
  (it is still verified in the app folder), which is the same path the button would take.
- **The early-access drain** uses F27's cutoffs (every tournament past its cutoff at once) instead of an F24 pause
  row: one mechanism, and an admin's own pause stays untouched.
- **Skip** is kept as a `skipped` file in the app folder, not in the database: it belongs to the installation,
  like `broken`.
- **The release list** is read without an ETag; early access asks every 15 minutes, well inside GitHub's
  unauthenticated limit.
- **The previous version's shutdown hook** stays registered in the JVM after a switch; it closes an already closed
  context, which does nothing.
- **Pre-releases** are dispatched with `prerelease: true` and a version with a suffix (`0.11.0-rc.1`); they sort
  before their release and only early access takes them.
- **The chosen version's file** is `current` (written aside and moved atomically), as in the client's launcher,
  not `next`.
- **Cancel of an early-access update** skips its version, like Skip; otherwise early access would schedule it again
  at its next look.
- **A version older than the installed jar** is never started from the app folder, even when chosen, so that a newer
  image wins; an update to such a version is recorded as failed ("the server still runs …"). The same holds for any
  update after whose start another version than its target runs.
- **A version that ran before** and does not start (database down, port taken) is not marked broken: the launcher
  ends with an error and the platform starts it again.
- **The client version** in `update.json` is derived by `release.yml` from the client releases (the oldest whose
  `update.json` protocol is at least the server's `minimum-protocol`) instead of a `gradle.properties` property
  (Peter, 2026-12-14). Checked against the real client releases: minimum 0.13 or 0.14 gives 0.9.1, 0.15 fails with
  "release a client first".
- **Nightly releases** (Peter, 2026-12-14): `nightly.yml` (03:30 UTC, also *Actions → nightly → Run workflow*, with
  a dry run) releases main through `release.yml` when it changed since the last release in more than documentation;
  the minor goes up when the protocol's `MAJOR.MINOR` changed, else the patch. The client's runs at 01:07 UTC, so
  that a server needing a newer client finds it.
