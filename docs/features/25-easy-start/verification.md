# F25: Verification

- **Pull requests:** client [bestnode-client#29](https://github.com/Big-Whoop/bestnode-client/pull/29) (catalogue,
  setup wizard, sign-in, connect at start, start at login, share, quit),
  [bestnode-client#31](https://github.com/Big-Whoop/bestnode-client/pull/31) (self-update and launcher, client ADR
  1005), [bestnode-client#32](https://github.com/Big-Whoop/bestnode-client/pull/32) (release workflow); server
  [#93](https://github.com/Big-Whoop/bestnode-server/pull/93) (`/play` page) and this pull request. All from branch
  `claude/project-thread-0pl2hp`. No protocol change.
- **Built by:** Claude (the F25 spec thread).
- **Reviewed by:** a second Claude agent for each pull request. Fixed after the reviews:
  - #29: the Windows registry handle, installs refused while the client is idle-checked, an engine claimed atomically,
    cancel from "Leave setup", physical cores on Windows and macOS, the previous version's folder kept, a failed unpack
    removed, ids and versions checked, the executable path checked like archive paths.
  - #31: one switch at a time (the launcher drops a request from a retired version), the launcher starts only the
    version the client chose (`current`), reconnect after any switch, the AppImage replaced only when automatic, one
    shutdown hook, stepping back marks `declined` instead of broken, the public key compiled in.
  - #32: tags must be `vMAJOR.MINOR.PATCH`, the macOS bundle version, only the launcher on the class path, the AppImage
    runtime pinned, the protocol version in `update.json`, the key file removed on failure, the Windows desktop
    shortcut, `catalogueCheck` never cached, a time limit on the `uci` check.
  - #93: the setup URL from configuration, every system listed on phones, the link from a tournament.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Release workflow builds and starts every package, `SHA256SUMS` | `.github/workflows/release.yml` (client #32): each runner starts the app image headless and checks `/api/ping`, the AppImage is started itself; locally: jpackage app-image with only the launcher on the class path answered `/api/ping` 204 | built; runs first on the first tag, see notes |
| 2 | Runs without a Java installation | the workflow starts the image with `JAVA_HOME` unset and a bare `PATH`; locally the same with `env -u JAVA_HOME` | pass |
| 3 | Empty settings open `#/setup`, otherwise Status; Run setup again removes nothing | `UiApplicationTests#theSetupWizardStartsFromWhatTheClientKnows`; frontend `router.test.ts`, `setup.test.ts`; screenshot 12 | pass |
| 4 | `#/setup?server=` fills the field, nothing requested before Sign in | frontend `setup.test.ts`; screenshot 1 | pass |
| 5 | Sign in with F05 device authorization, separate messages | `UiApplicationTests` (sign-in without connect), frontend `connection.test.ts`; screenshot 2 | pass |
| 6 | Three choices set threads, memory, share | `ShareTests` (all five), `UiApplicationTests#stepTwoSetsTheLimitsToAChoice`; screenshot 3 | pass |
| 7 | CPU detection from recorded `/proc/cpuinfo`, Windows/macOS without a process | `ProcessorTests`, `NativeProcessorTests#thisMachineTellsAboutItsProcessorWithoutStartingAProgram`, `#vendorAndFamilyFromWindowsIdentifier`, `HardwareTests#countsPhysicalCoresByPhysicalAndCoreId`; ArchUnit `ONLY_THE_PROCESS_EXECUTOR_STARTS_PROCESSES` | pass |
| 8 | Build choice per machine | `CatalogueTests#picksTheBestBuildForEachProcessor`, `#fallsBackToTheMoreGeneralBuilds` | pass |
| 9 | Checksum, redirect host, size | `DownloadsTests` (`keepsNothingWhenTheChecksumDiffers`, `refusesARedirectToAHostNotAllowed`, `refusesAUrlOnAHostNotAllowed`, `stopsADownloadLargerThanTheCatalogueSays`) | pass, see deviations |
| 10 | Unpacking refuses `..`, absolute paths, links | `ArchivesTests#refusesUnsafePaths`, `#refusesALink` | pass |
| 11 | SIGILL falls back to the next build, the last fails | `InstallsApplicationTests#installsTheNextBuildWhenTheFirstDiesOfAnIllegalInstruction`, `#failsWhenNoBuildRunsOnTheLastOne` | pass |
| 12 | Installed engine with options, marker, footprint, UCI name | `InstallsApplicationTests#installsTheNextBuildWhenTheFirstDiesOfAnIllegalInstruction`, `#removesAnEngineThatReportsAnotherName`; screenshots 6 to 8, 11 | pass |
| 13 | Leaving the wizard cancels; `.partial` empty after start | `InstallsApplicationTests#refusesASecondJobAndCancelsADownload`; `Installs.start` empties `.partial` (review) | pass |
| 14 | Catalogue test | `CatalogueTests#everyBuildIsPinnedOnTheProjectsOwnReleasePage`, `#refusesABrokenCatalogue`; `CatalogueReleaseTests` via `./gradlew catalogueCheck` (passed locally on Linux x86-64; CI runs it when `engines.yaml` changes, the release workflow on every tag) | pass |
| 15 | Engine update keeps key and entries, previous version, switch back | `InstallsApplicationTests#installsTheNextBuildWhenTheFirstDiesOfAnIllegalInstruction` (update, previous version, back) | pass |
| 16 | `connect-at-start` | `StartConnectionApplicationTests#connectsToTheServerAfterStartAndShowsWhyItFailed`, `UiApplicationTests#connectsAtStartToOneServerAtMost` | pass |
| 17 | Start at login: one file per system, not with the plain jar | `LoginItemsTests` (all five), `UiApplicationTests#startAtLoginIsRefusedForTheJar` | pass, see deviations |
| 18 | Quit asks while games run | `QuitTests#endsTheClientOnceAfterAMoment`; screenshot 12 | pass |
| 19 | `/play` page: visitor's system first, configured links, site URL in the setup link | server frontend `play.test.ts`; screenshots `play-linux.png`, `play-windows.png` | pass |
| 20 | Palettes unchanged | `palette.test.ts` in both repositories, no palette change in any of the pull requests | pass |
| 21 | Only `link`, `catalogue` (and the update through the catalogue's downloader) use HTTP | ArchUnit `ONLY_LINK_TALKS_TO_THE_SERVER`, `ONLY_THE_CATALOGUE_DOWNLOADS_ENGINES` | pass, see deviations |
| 22 | Wrong signature, wrong checksum, redirect outside the hosts: nothing installed | `ManifestTests#refusesAnotherKeyAndAChangedField`, `UpdatesApplicationTests#refusesAManifestSignedWithAnotherKey`, `#keepsNoJarWhoseChecksumDiffers`, `#followsNoRedirectOutsideTheAllowedHosts` | pass |
| 23 | Installed only between games, same JVM, connects again | `UpdatesApplicationTests#downloadsAVersionAndInstallsItThroughTheLauncher`, `LauncherTests#switchesWhenTheRunningVersionAsks`; by hand with two real jars (below) | pass |
| 24 | Not `started` within 2 minutes: broken, previous runs, UI says so; Use previous version | `UpdateSafetyNetApplicationTests#undoesAVersionThatDoesNotSignInAgain`, `LauncherTests#marksAVersionThatThrowsOrNeverStartedAndFallsBackToOneThatStarted`, `#marksAChosenVersionThatNeverStarted`; frontend `update.test.ts` | pass |
| 25 | Higher `runtime`: installer link instead | `UpdatesApplicationTests#asksForANewInstallationForANewerRuntime`, `LauncherTests#skipsAChosenVersionThatDoesNotFit` | pass |
| 26 | Protocol refused as too old checks at once | `Updates` checks on close code 4002 (`UpdatesApplicationTests`, review) | pass |
| 27 | Automatic off only shows, on installs at most once a day | `UpdatesApplicationTests#installsByItselfOnceADayWhenAutomatic`, `#onlyShowsAVersionWithoutTheLauncher` | pass |

Also run: client `./gradlew build` and `./gradlew catalogueCheck`, server `./gradlew build` (all tests, ArchUnit,
frontend `tsc` and vitest).

**By hand, self-update in a real JVM:** the launcher with the bundled jar 0.1.0 and a downloaded 0.2.0
(`current` = 0.2.0) started 0.2.0 from its unpacked folder and wrote `started`; Use previous version set
`current` back to the bundled jar, marked 0.2.0 `declined` and switched to 0.1.0 in the same JVM in about 0.4 s;
Quit ended the JVM.

**Signature by hand:** an `update.json` written and signed exactly like the release workflow (Python canonical JSON,
`openssl pkeyutl -sign -rawin` with an Ed25519 key) is verified by the client's `Manifest` (`ManifestTests#signsTheFormPythonWrites`; the review of #32 also ran the workflow's script against `Manifest`).

## Screenshots

`verification/`: the wizard from the built client against a local server, 01 server, 02 signed in, 03 this computer,
04/05 engines (light, dark), 06/07 installing, 08 installed, 09 play, then 10 Status, 11 the Engines tab with catalogue
engines and 12 General; `play-linux.png` and `play-windows.png` the server's `/play` page.

## Deviations from the spec

- **Obsidian and Berserk are not in the catalogue:** their releases have Windows builds only. PlentyChess's `fma`
  builds are left out (no machine of the catalogue's levels needs them).
- **Start at login on Windows** is the `HKCU\...\Run` value, not a shortcut in the Startup folder (no file to clean up,
  same effect).
- **Download tests use a local HTTP stub on loopback**, not HTTPS: the checks (host list, size, checksum) are the
  same, and the allowed hosts are only HTTPS in the catalogue itself.
- **The wizard signs in without connecting;** connecting is left to Play's `connect-at-start` or the user.
- **"Install updates automatically"** is stored as a `manual` marker file in the app folder, not in the settings file:
  the launcher folder belongs to the installation, the settings to the user's engines.
- **The update downloads through the catalogue's downloader** (`catalogue.Downloads`), so the update package does not
  use the HTTP client itself; the ArchUnit rules are unchanged.
- **The client names the version to run in `current`** (and `declined` for a version the user stepped back from); the
  launcher starts nothing else, so a downloaded but not chosen version never runs.
- **The undone notice shows the reason**, not the last log lines.
- **The manifest carries an `appimage` map** (per architecture) so an AppImage can replace itself for a new runtime.
- **A quit within the first two minutes of a new version counts as not started:** the next start falls back to the
  previous version.
- **The public key is compiled in** (Peter's key); tests override it with a test key.
- **macOS packages count the major version from 1** (CFBundleVersion refuses 0): release 0.9.0 is bundle version 1.9.0;
  file names keep the real version.
- **Release tags are `vMAJOR.MINOR.PATCH` only:** installed clients take `releases/latest` as an update, so a
  pre-release tag must not become one.

## Notes for later features

- **The release workflow has not run yet.** It needs the secret `BESTNODE_UPDATE_KEY` (Peter's Ed25519 private key,
  PEM) in bestnode-client and a tag `v…`. The first tag will show whether WiX, the DMG and appimagetool behave on the
  hosted runners as they did locally; the `.msi`, `.dmg` and `.tar.gz` are built from the started image but not started
  themselves.
- **Unsigned installers:** Windows SmartScreen and macOS Gatekeeper warn until code signing (SignPath Foundation after
  F08).
- The catalogue's pinned URLs age: a new engine release means a catalogue pull request, which runs `catalogueCheck`.
- The dev server was not updated.
