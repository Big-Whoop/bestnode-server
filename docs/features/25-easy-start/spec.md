# F25: Easy start: installers, setup wizard and engine downloads

- **Status:** draft, all open questions answered (Peter took every recommendation, 2026-12-14)
- **Repositories:** client (most of it), server (one page, one link)
- **Doc:** https://claude.ai/artifact/FjbgYDi8tNJdLvoVCoVnKf
- **Builds on:** F05 (device authorization), F10 (client web UI), F20 (hardware), F21 (auto-join), F22 (hard limits,
  footprint measurement, Play tab), F23 (display names).
- **Decision records:** [ADR 0038](../../decisions/0038-client-installers-with-their-own-runtime.md) (installers with
  their own Java runtime), [ADR 0041](../../decisions/0041-client-updates-itself.md) (the client updates itself),
  [ADR 0039](../../decisions/0039-engine-catalogue-in-the-client.md) (a curated engine
  catalogue in the client; changes the rule "only `link` makes HTTP calls" of the client).

## Goal

Today a newcomer needs Java 25, a jar built from source, a UCI engine they found, downloaded and unpacked themselves,
the right build of it for their processor, a server URL and an idea of what `loaded`, `busy`, `Threads` and `Hash`
mean. That is fine for Peter and a handful of engine people. It is not "Hahnenkämpfe ohne Tierquälerei" for anyone who
just wants to watch their computer play.

Afterwards someone who has never heard of UCI:

1. clicks **Play with your engines** on a BestNode server's page and downloads the installer for their system,
2. installs and starts it (no Java needed), and the client's web UI opens with a **setup wizard**,
3. signs in (one click, approve in the browser), says **how much of the computer** BestNode may use,
4. ticks the **engines** they want from a short list of free engines; the client downloads the right build for this
   processor, checks it, tests it and measures it,
5. switches on **"join tournaments by themselves"** and is playing.

About ten clicks and no typing except an account on the server. Everything the wizard sets stays visible and
changeable on the normal tabs.

## Scope

In:

- **Installers** for Windows (x86-64), macOS (Apple Silicon and Intel) and Linux (x86-64, arm64), each with its own
  Java runtime (jlink), built by a release workflow of the client (ADR 0038).
- **First-run wizard** in the client's web UI, `#/setup`, four steps: Server, This computer, Engines, Play.
- **CPU detection**: processor name, cores, memory and the instruction sets that pick an engine build.
- **Engine catalogue**: a reviewed list of free engines with pinned versions, download URLs and SHA-256 checksums,
  shipped inside the client (ADR 0039). Download, verify, unpack, test, measure; replace a build the processor cannot
  run by a more general one.
- **Engine updates** from a newer catalogue (that is, a newer client), offline only.
- **Connect at start** and **start at login** as two opt-in settings.
- **Self-update** of the client: it checks for new releases, verifies them with BestNode's own signature, and
  switches to them between games, by itself when the user allows it (ADR 0041).
- Server: a **Play with your engines** page with the download buttons and a link that opens the client's wizard with
  this server filled in.

Not in:

- Signed installers (Windows Authenticode, Apple notarization): open question 4; v1 is unsigned and says how to open it.
- Self-update of the bundled Java runtime: a release that needs a new Java major version asks for the new installer
  (rare; see section 8).
- Lc0 and other engines that need a GPU or a separate network file; engines with commercial licences.
- A Docker image for headless Linux machines (F07 territory), package repositories (winget, Homebrew, apt, AUR).
- A phone layout (the client runs on a real computer, Peter 2026-12-14).
- Installers downloadable by the public: the client repository is private until F08; until then the release lives
  there and only invited people can download it.

## Behaviour

### 1. Installers (ADR 0038)

| System | File | Installs to | Start |
|---|---|---|---|
| Windows 10/11 x86-64 | `BestNode-Client-<version>.msi`, per-user (no administrator) | `%LOCALAPPDATA%\Programs\BestNode Client` | Start menu "BestNode Client", optional desktop shortcut |
| macOS 13+ arm64 / x86-64 | `BestNode-Client-<version>-arm64.dmg`, `-x64.dmg` | `/Applications` (drag) | Launchpad / Applications |
| Linux x86-64, arm64 | `BestNode-Client-<version>-x86_64.AppImage`, `-aarch64.AppImage` (one file, no root, any distribution); a portable `.tar.gz` | wherever the user puts the file (for example `~/Applications`) | double click after "Allow executing as program"; on the first start the client offers to add a menu entry |

- Built with `jpackage` from the client's jar and a `jlink` runtime holding only the modules the client needs (`jdeps`
  decides; the browser start needs `java.desktop`). Expected size 60 to 80 MB.
- The launcher has no console window. It starts the client, which opens the browser as today (F10); a second start
  opens the browser on the running client and exits (F10), so the menu entry is also "open BestNode".
- A **Quit client** button in the header of the web UI (asks first while games run, as Disconnect does) ends it, since
  a client without a window cannot be closed otherwise.
- The launcher passes `--enable-native-access=ALL-UNNAMED` for the CPU detection on Windows and macOS (below).
- Settings stay in `~/.bestnode/` (F10); uninstalling leaves them and the downloaded engines.
- The plain jar stays a release asset for people with their own Java.

**The Linux AppImage.** `jpackage --type app-image` builds the application folder with its runtime; `appimagetool`
(pinned version and SHA-256 in the workflow) packs it with a `.desktop` file and the icon into one AppImage with the
current static type-2 runtime, which needs no `libfuse2` (only the kernel's FUSE and `fusermount`, present on common
desktop distributions). Without FUSE it runs with `--appimage-extract-and-run`; the README says so. The client knows it
runs from an AppImage by the `APPIMAGE` environment variable (the file's path), which start at login and the menu entry
use, because the mounted path changes on every start. The menu entry is a `.desktop` file in
`~/.local/share/applications` written on the user's click ("Add BestNode to the menu" on General), never by itself.
The AppImage is not updated in place (no zsync) in v1.

**Release workflow** (client repository, on a tag `v*`): the jar is built and tested on llmb as today (only there the
protocol is reachable, ADR 0020); jobs on GitHub-hosted runners (`windows-latest`, `macos-latest` arm64, an Intel macOS image
while GitHub still offers one, `ubuntu-24.04`, `ubuntu-24.04-arm` for the AppImages) take the jar as an artifact, run `jpackage`, start the packaged client once
headless with `--bestnode.ui.open-browser=false` and check that `/api/ping` answers, and attach the files to a GitHub
release with a `SHA256SUMS` file. Pull requests do not run these jobs.

Unsigned in v1: the client's README and the server's Play page say, per system, how to open it the first time
(Windows SmartScreen: "More info", "Run anyway"; macOS: System Settings, Privacy & Security, "Open Anyway").

### 2. The setup wizard

The screenshots come from a prototype with fixed example data (sizes and builds are illustrative), a patch of
the client's frontend kept with the project files (`bestnode/f25/prototype-wizard.patch`).

- `#/setup`, a page of its own without the tab navigation, with the step bar `1 Server · 2 This computer · 3 Engines ·
  4 Play` and Back / Next. "Leave setup" goes to Status and keeps what is saved so far.
- Shown by itself at start (the browser opens on `#/setup`) while the settings file has **no engine and no server**.
  Reopened from General: **Run setup again**, which never removes anything.
- Each step saves when Next is pressed, through the client's API that the tabs use; the wizard holds no state the
  client does not have.
- Only the existing named colours (ADR 0036): accent for the current step and choices, success for done steps and
  ready engines, the running colour (`info-strong`) for progress bars, `danger` for failures, `warning` for the heat
  notice. No new colour.

#### Step 1: Server

![Step 1](screenshots/01-server-light.png)

- **Server**: the address of the server's site, `https://…`. The client derives the WebSocket URL
  (`wss://<host>/ws/client`). Filled in from the link of the server's Play page (`#/setup?server=https://…`, below), else
  from `bestnode.setup.default-server` (configuration, empty by default), else empty.
- **Name of this computer**: the host name, as F05 does today.
- **Sign in** starts F05's device authorization: the client asks the server for a code, opens the server's approval page
  in a new tab and shows the code to compare. "Waiting for your approval…" until the token arrives; then Next is
  enabled and shows "Signed in as peter". Errors (server not reachable, not a BestNode server, incompatible protocol)
  are shown under the field in red. The server is saved as the client's default server with its token.

![Step 1, waiting for the approval](screenshots/02-signin-light.png)

A server address in the link only fills the field: nothing happens until the user presses Sign in, and the host is
shown in bold on the approval panel. A foreign page can therefore at most propose a server.

#### Step 2: This computer

![Step 2](screenshots/03-machine-light.png)

Shows what the client detected (below) and asks **how much of this computer BestNode may use**, three choices that set
F22's hard limits:

| Choice | Threads | Memory | Auto-join share |
|---|---|---|---|
| A little | a quarter of the physical cores, at least 1 | an eighth of the memory | 50 % |
| Half (default) | half the physical cores, at least 1 | half the memory | 50 % |
| Most of it | the physical cores | three quarters of the memory (F22's automatic value) | 50 % |

The sentence under each choice gives the numbers for this machine. F20's heat notice is shown. The limits stay
editable on the Play tab; a later "Run setup again" preselects the choice that matches the saved limits, or none.

#### Step 3: Engines

![Step 3](screenshots/04-engines-light.png)
![Step 3, dark](screenshots/05-engines-dark.png)

- The catalogue's engines for this system, each with name, version, one sentence, the build the client picked for
  this processor, download size, its licence (linked to the licence text) and its source. Engines the catalogue has no
  build of for this system are not listed. The ones marked `recommended` are ticked.
- Every catalogue engine is set up with the catalogue's options (v1: `Threads 1`, `Hash 128`), so that several games
  fit at once; its display name is the UCI `id name` (F23).
- **Download and test N engines** works through the ticked engines one after another (below).
  **Skip: I add my own engines** goes to step 4; own engines are added on the Engines tab as today.
- An engine already installed from the catalogue shows "installed" and is not ticked.

![Step 3, installing](screenshots/07-installing-light.png)
![Step 3, installing, dark](screenshots/06-installing-dark.png)

Per engine: waiting → downloading (bytes, progress bar) → checking → unpacking → testing (F22's measurement) → ready
with its footprint and how many games of it fit at once, or failed in red with the reason and **Try again**. Next is
enabled when no engine is still in progress and at least one is ready, or when the user skipped.

#### Step 4: Play

![Step 4](screenshots/08-play-light.png)
![Step 4, dark](screenshots/09-play-dark.png)

Four switches, then **Finish and connect** (or **Finish** when the first is off and the second too):

- **Let my engines join tournaments by themselves** (on): switches F21/F22 auto-join on for the engines installed in
  this run with the broadest criteria (standard chess, any time, any MultiPV, any pondering, any format, any owner).
  Narrowed on the Play tab.
- **Connect to <server> whenever the client starts** (on): the new setting `bestnode.connect-at-start: <server id>`
  (open question 6). Off: the client starts offline as today.
- **Start the client when I log in to this computer** (off): writes the login item of the system (below).
- **Install updates automatically** (on): the client keeps itself current between games (section 7).

Finish saves, connects when asked, and goes to Status.

### 3. CPU detection

The client reads, once at start, on the local machine's virtual threads (F20's `MachineHardware`, extended):

| | Linux | Windows | macOS |
|---|---|---|---|
| Processor name | `/proc/cpuinfo` `model name` | registry value `ProcessorNameString` via FFM `RegGetValueW` | `sysctlbyname("machdep.cpu.brand_string")` via FFM |
| Physical cores | `/proc/cpuinfo` (today) | `GetLogicalProcessorInformationEx` via FFM | `hw.physicalcpu` |
| Instruction sets | `flags` line | `IsProcessorFeaturePresent` via FFM | `hw.optional.*` via FFM |

- Java's Foreign Function and Memory API (final since Java 22) calls the system libraries directly. **No program is
  started** for the detection (the client starts only programs from its own configuration).
- The client maps the flags to **levels** that the catalogue uses: `x86-64` (baseline), `x86-64-v2` (SSE4.2, POPCNT),
  `x86-64-v3` (AVX2, BMI2, FMA), `x86-64-v4` (AVX-512 F/BW/DQ/VL), plus the features `avx512-vnni`, `avx512-vbmi2`,
  `avx-vnni` and `slow-pext` (AMD before Zen 3, where BMI2's PEXT is slow); `arm64` and `arm64-dotprod`.
- Where a feature cannot be read (Windows has no flag for VNNI or VBMI2), it counts as missing: the build picked is
  slower but runs.
- Shown on step 2, on General, and logged at INFO: `This machine: AMD Ryzen 9 7950X, 16 cores, 32 threads, 64 GB,
  x86-64-v4 +avx512-vnni +avx512-vbmi2`.

### 4. The engine catalogue (ADR 0039)

`src/main/resources/catalogue/engines.yaml` in the client, changed only by a reviewed pull request:

```yaml
catalogue: 1                     # format version
engines:
  - id: stockfish
    name: Stockfish
    version: "19"
    description: The strongest chess engine, open source since 2008.
    licence: GPL-3.0-only        # SPDX, checked against the project's LICENSE file in the pull request
    licence-url: https://github.com/official-stockfish/Stockfish/blob/sf_19/Copying.txt
    source: https://github.com/official-stockfish/Stockfish/tree/sf_19
    recommended: true
    id-name: "Stockfish 19"      # expected prefix of the UCI id name; the test fails otherwise
    options: { Threads: 1, Hash: 128 }
    builds:                      # first that fits this system and processor wins
      - { os: linux, arch: x86-64, requires: [], archive: tar.gz,
          url: https://github.com/official-stockfish/Stockfish/releases/download/sf_19/stockfish-linux-x86-64-universal.tar.gz,
          sha256: "…", size: 0, executable: stockfish/stockfish-linux-x86-64-universal }
      - { os: windows, arch: x86-64, requires: [], archive: zip, url: …, sha256: …, executable: … }
      - { os: macos, arch: [arm64, x86-64], requires: [], archive: tar.gz, url: …, sha256: …, executable: … }
  - id: reckless
    # …
    builds:
      - { os: linux, arch: x86-64, requires: [x86-64-v4], archive: none, url: …reckless-linux-avx512, … }
      - { os: linux, arch: x86-64, requires: [x86-64-v3], archive: none, url: …reckless-linux-avx2, … }
      - { os: linux, arch: x86-64, requires: [], archive: none, url: …reckless-linux-generic, … }
```

**Rules for an engine in the catalogue:**

1. A licence that allows anyone to use and pass on unmodified binaries (GPL, AGPL, MIT, Apache, BSD …), checked from
   the project's own LICENSE file at the pinned tag.
2. Official release binaries on the project's own GitHub releases page, at least for Windows and Linux x86-64.
3. The network embedded in the binary; no separate download.
4. UCI with `Threads` and `Hash`; plays standard chess (Chess960 when it reports `UCI_Chess960`).
5. Pinned: exact release URL (never `latest`), SHA-256 of the file, size. The pull request that adds or raises a version
   downloads every build, checks the checksum and runs the catalogue test (below) on Linux x86-64.

**Proposed first catalogue** (versions as of 2026-12-14; licences other than Stockfish's and Reckless's are confirmed in
the build from the LICENSE files):

| Engine | Version | Licence | Builds offered upstream | Recommended |
|---|---|---|---|---|
| Stockfish | 19 | GPL-3.0 | one universal build per system (picks the CPU features itself), Windows/Linux x86-64 and arm64, macOS universal | yes |
| Reckless | 0.9.0 | AGPL-3.0 | Windows/Linux generic, avx2, avx512; macOS universal | yes |
| Obsidian | 16.0 | GPL-3.0 (to confirm) | per instruction set | |
| PlentyChess | 8.0.0 | GPL-3.0 (to confirm) | generic, ssse3, fma, bmi2, avx2, avx512, avx512vbmi2, neon | |
| Berserk | 14 | GPL-3.0 (to confirm) | x86-64, sse41, avx2, avx512, pext variants | |
| Viridithas | 20.0.0 | MIT (to confirm) | x86-64 levels v1 to v4 | |

Licences: the client downloads each file **directly from the project's own release page**, at the user's click, and
shows licence and source before. BestNode neither modifies nor redistributes the engines (no mirror), so it takes on no
GPL/AGPL obligations; the engines stay under their licences, which the Engines tab links. A mirror later (for example if
a project deletes old releases) would have to offer the corresponding source too.

**Install**, a `Flux` over the ticked engines with `concatMap`:

1. Pick the first build whose `os`, `arch` and `requires` this machine fits.
2. Download over HTTPS with Reactor Netty's HTTP client into `~/.bestnode/engines/.partial/`. Redirects are followed
   only to hosts in `bestnode.catalogue.allowed-hosts` (default `github.com`, `objects.githubusercontent.com`,
   `release-assets.githubusercontent.com`); at most `size` + 1 MB; 5 minutes per file. The progress goes to the web UI's
   event stream.
3. SHA-256 while writing; a mismatch deletes the file and fails the engine ("did not match its checksum; nothing was
   kept").
4. Unpack (`zip` with `java.util.zip`, `tar`/`tar.gz` with a small own reader) only the `executable` entry, refusing
   paths with `..`, absolute paths and links, into `~/.bestnode/engines/<id>/<version>/`; set it executable (POSIX).
   File work runs on the local machine's virtual threads (`LocalMachine`, ADR 1002).
5. Add the engine to the settings (`command` = that file, the catalogue's options, `catalogue: {id, version, build}`)
   and measure it (F22): `uci` within 10 s, `id name` starts with `id-name`, `go movetime 3000`.
6. **Illegal instruction**: when the engine dies on the test with SIGILL (exit 132 or signal 4) or Windows
   `0xC000001D`, the client removes this build and goes back to step 1 with the next build of the list; once at the
   last build it fails ("this processor cannot run any build of <engine>").

Downloads and unpacking are cancelled with the page's subscription (leaving setup, Quit); `.partial` is emptied at start.

**Engines tab**: a catalogue engine shows "from the catalogue: Stockfish 19, build universal · licence GPL-3.0 ·
source". **Add from the catalogue** next to **Add engine** opens step 3's list as a dialog. Removing a catalogue engine
asks "Also delete its files (48 MB)?".

### 5. Engine updates

- A client release can raise an engine's version in its catalogue. At start the client compares: a catalogue engine
  with a newer catalogue version shows **Update to Stockfish 20** on the Engines tab and a line on Status.
- Updating needs the client offline (F22 locks the configuration while connected): download, check, test and measure as
  above into the new version's folder, then switch `command` and `catalogue.version`. The engine keeps its key (F23),
  so its setups, entries and history stay; its UCI `id name` changes with the version, as with any engine build.
- The previous version's folder is kept until the next update: **Use previous version** switches back. Older folders
  are deleted.
- Without self-update the client never updates an engine by itself. With **Install updates automatically** (section 8)
  it also updates catalogue engines that are not entered in an unfinished tournament, offline between two sessions,
  measured again before it connects.

### 6. Connect at start and start at login

- `bestnode.connect-at-start: <server id>` (empty by default): after start the client connects to that server as if
  Connect had been pressed, with F06's reconnects. A refusal or an incompatible protocol stops it as today. Set by step
  4 and by a switch on the Servers tab per server (one at most). This amends F10's "the client never connects by
  itself" (open question 6).
- **Start at login** writes, and on switching off removes, one file, nothing else (no program is started):
  - Windows: a shortcut in `%APPDATA%\Microsoft\Windows\Start Menu\Programs\Startup`,
  - macOS: `~/Library/LaunchAgents/ch.fahsel.bestnode.client.plist`,
  - Linux desktop: `~/.config/autostart/bestnode-client.desktop`, its `Exec` the AppImage's path from `APPIMAGE`.
    Headless Linux: the README shows a systemd user unit.
  - Only offered when the client runs from an installer (the launcher path is known); with the plain jar the switch is
    disabled with the reason.
  - With start at login, `bestnode.ui.open-browser` is false for that start: the client starts quietly.

### 7. Self-update (ADR 0041)

Newcomers will not follow release notes, and an old client is refused by a server with a newer protocol. So the
client keeps itself current.

**What is published.** Each client release attaches, besides the installers, the plain jar and `update.json`:

```json
{ "version": "0.9.0", "published": "2026-12-20T10:00:00Z", "runtime": 25, "protocol": "0.15",
  "jar": { "url": "https://github.com/Big-Whoop/bestnode-client/releases/download/v0.9.0/bestnode-client-0.9.0.jar",
           "sha256": "…", "size": 41234567 },
  "notes": "https://github.com/Big-Whoop/bestnode-client/releases/tag/v0.9.0",
  "signature": "<Ed25519 over the canonical JSON without this field>" }
```

The release workflow signs it with BestNode's update key (an Ed25519 key, the private half only as a secret of the
release workflow); the public half is compiled into the client. Java verifies Ed25519 itself, no library needed. A
manifest whose signature does not verify is ignored with a WARN, whatever its host says.

**Checking.** At start and then every 24 hours (`Flux.interval`), and at once when a server refuses the client's
protocol as too old, the client fetches `bestnode.update.url` (configuration; default the latest release's
`update.json`, redirects only to `bestnode.catalogue.allowed-hosts`). `bestnode.update.check: false` switches checking
off (for example for packagers). Nothing of the server's decides what is installed; a refusal only triggers a check.

**Installing.** The installed application contains a small **launcher** (no Spring) and the client jar of its release.
The launcher starts the newest jar under `~/.bestnode/app/<version>/` that is verified, needs the bundled runtime's
major version and has not been marked broken, else the bundled one; it loads it in its own class loader and starts it
in the same JVM (Spring Boot's `JarLauncher`), so **no process is started** and nothing in the installation folder
is written (no administrator, no locked files on Windows, a read-only AppImage stays as it is). An update is:

1. download the jar to `~/.bestnode/app/.partial/`, check size and SHA-256 from the verified manifest, move it to
   `~/.bestnode/app/<version>/`;
2. wait until **no game runs**: the client refuses new assignments as "Disconnect: after the running games" does
   (F10), at most until the running games end;
3. close the application context (engines quit, connection closed as a normal disconnect), and the launcher starts the
   new jar in a fresh class loader; with `connect-at-start` it connects again at once. Entries in tournaments are away
   for those seconds only, between games (F12).

**Safety net.** The new version writes `started` into its folder once its UI answers and, when it was connected
before, it signed in again. A version that does not get there within 2 minutes, or ends with an error before, is
marked `broken`; the launcher returns to the previous version and the UI says "Update to 0.9.0 failed and was undone"
with the log lines. The previous version is kept; older ones are deleted after a successful start.

**A new Java runtime.** When `runtime` is higher than the bundled one, the client does not update itself; it shows
"0.10.0 needs a new installation" with the download link for this system. On Linux with an AppImage the client may
replace the AppImage file (`APPIMAGE`) instead, since it is a single user-owned file: download, verify, write next to
it and rename it over the old one; the new file takes effect at the client's next start (login, or Quit and start
 again), which the UI says (open question 16).

**The web UI.**

- A line in the header when an update is ready: "BestNode client 0.9.0 is ready · What's new · Update now" (`Update
  now` waits for running games like step 2, with a counter "after 2 running games").
- General: **Install updates automatically** (on by default, set in the wizard's step 4 as a fourth switch), the
  installed and the newest version, the time of the last check, **Check now**, and **Use previous version** after an
  update.
- With automatic updates the client installs a new version by itself, at the first moment no game runs, at most once a
  day, and logs it at INFO; the Status tab says "Updated to 0.9.0 at 04:12".

**Versions and servers.** The client sends its version in `hello` (`software`, as today), the server shows it on the
client's page; a server never pushes an update.

### 8. Server: "Play with your engines"

- A page `/play` on the server, linked in the header for everyone ("Play with your engines") and from the empty state of
  the user's engines.
- Three steps with the download button for the visitor's system first (from the browser's user agent; the others
  under "Other systems"): download links from `bestnode.client-download.url` (configuration; v1 the client's GitHub
  releases page), the "how to open an unsigned app" note per system, and the button **Set up the client for this
  server** = `http://localhost:8357/#/setup?server=<this site's URL>`, with the hint "Start the client first; this opens
  its setup with this server filled in."
- No new colours; the page uses the server's existing tokens.

## Acceptance criteria

1. The release workflow, on a tag, produces the `.msi`, both `.dmg`, both AppImages and the `.tar.gz` (x86-64, arm64),
   each starts headless on its runner and answers `/api/ping`; `SHA256SUMS` matches. Pull requests do not run it.
2. A packaged client runs without a Java installation on the machine (checked on the runners' images after removing
   `JAVA_HOME` from the path).
3. With an empty settings file the browser opens on `#/setup`; with an engine or a server it opens on Status.
   General's Run setup again opens the wizard and removes nothing.
4. `#/setup?server=https://example.org` fills the server field; nothing is requested from that server before Sign in.
5. Sign in performs F05's device authorization, shows the code, and on approval saves the server with its token and
   shows the user name; a refusal, an unreachable server and an incompatible protocol each show their own message.
6. Step 2's three choices set threads, memory and share as in the table for the detected machine (unit tests with fixed
   hardware); the Play tab shows the same values afterwards.
7. CPU detection maps a set of recorded `/proc/cpuinfo` files (Zen 2, Zen 4, Ice Lake, Haswell, a generic VM, a
   Raspberry Pi) to the expected levels and features; on Windows and macOS runners the detection names the processor
   and at least `x86-64-v2`/`arm64` without starting a process (ArchUnit: the detection classes do not use
   `ProcessBuilder`, as all classes outside `process.reactive`).
8. Build choice: for each recorded machine and the catalogue, the build picked is the expected one (unit test).
9. A download whose checksum does not match leaves no file and fails the engine with the message; a redirect to a host
   outside `allowed-hosts` and a file larger than `size` + 1 MB are refused (tests with a local HTTPS stub).
10. Unpacking refuses `..`, absolute paths and links in an archive (tests with crafted archives).
11. A build that dies with SIGILL on the test is replaced by the next build of the list (test with a stub engine that
    exits with signal 4 when named `*-avx512`); after the last build the engine fails with the message.
12. A successful install adds an engine with the catalogue's options, its `catalogue` marker and a measured footprint;
    it is shown by its UCI name (F23).
13. Leaving the wizard during a download cancels it; `.partial` is empty after the next start.
14. The catalogue test (CI of the client, and the catalogue pull request): every entry has an SPDX licence, a pinned URL
    (no `latest`), a host in `allowed-hosts`, a SHA-256 and a size; on Linux x86-64 every Linux build is downloaded,
    checked and answers `uci` with its `id-name` (run on the release workflow and on changes of `engines.yaml`, not on
    every pull request).
15. With a newer catalogue version an installed engine offers Update while offline only; the update keeps the engine's
    key and entries, keeps the previous version, and Use previous version switches back.
16. `bestnode.connect-at-start` connects after start; with a refusal it stays offline with the reason; empty keeps
    F10's behaviour.
17. Start at login writes exactly the one file for the system and removes it when switched off; disabled with the
    plain jar.
18. Quit client ends the client after asking while games run.
19. The server's `/play` page offers the visitor's system first, links from `bestnode.client-download.url`, and the
    setup button carries the server's site URL.
20. `palette.test.ts` passes in both repositories unchanged: no colour added or changed.
21. The ArchUnit rule of ADRs 0039 and 0041 holds: only `link`, `catalogue` and `update` use the HTTP client, `catalogue` only for GETs of
    catalogue URLs (review) and never the server's.
22. An `update.json` with a wrong signature, a jar with a wrong checksum and a redirect outside `allowed-hosts` are
    each refused and nothing is installed (tests with a local HTTPS stub and a test key).
23. A verified update is installed only when no game runs: with games running it waits, refuses new assignments, and
    switches after the last game; the new version runs in the same JVM (no `ProcessBuilder`, ArchUnit) and connects
    again with `connect-at-start`.
24. A new version that does not reach `started` within 2 minutes is marked broken, the previous version runs again and
    the UI says so; Use previous version switches back by hand.
25. A manifest with a higher `runtime` is not installed; the UI shows the installer link for this system.
26. A server refusing the protocol as too old triggers a check at once.
27. Install updates automatically off: the client only shows the update; on: it installs at most once a day by itself.

## Decisions

- **Installers with their own runtime** (ADR 0038): `jpackage` + `jlink`, one per system (on Linux an AppImage), built on GitHub-hosted runners
  from the jar built on llmb; unsigned in v1.
- **The catalogue ships with the client** (ADR 0039): nothing a server or a website says decides what the client
  downloads or runs. A catalogue engine is written into the client's configuration before it is started, so "the client
  starts only programs from its own configuration" still holds; the user's click on Download is the consent.
- **New package `catalogue` may make HTTP calls** (ADR 0039): the client's rule "only `link` talks to the server" becomes
  "only `link` talks to the server and only `catalogue` downloads engines and only `update` client releases (ADR 0041); nothing else uses an HTTP client".
- **Pinned checksums over signatures**: the engines' projects do not sign their releases; a SHA-256 in a reviewed file
  of a signed client release (once signed) is the trust anchor.
- **No mirror**: downloads come from the projects' own release pages, so BestNode does not redistribute.
- **CPU detection without processes**, through files and FFM; a SIGILL on the test is the safety net.
- **The client updates itself in the same JVM** (ADR 0041): a launcher loads the newest verified jar from the user's
  folder; no process, no administrator, no write into the installation; updates signed with BestNode's own Ed25519
  key, applied only between games, undone when the new version does not start.
- **One install at a time** (`concatMap`), as F22's measurement, so the measurements do not disturb each other.

## Answers

Peter, 2026-12-14 06:35 Zurich: "Ich nehme die Empfehlungen": every recommendation below is taken.

1. First catalogue: Stockfish 19, Reckless, Obsidian, PlentyChess, Berserk, Viridithas; Stockfish and Reckless ticked.
2. The catalogue changes only with client releases.
3. An engine update replaces the engine and keeps the previous version for one step back.
4. Unsigned installers in v1 with instructions; apply to the SignPath Foundation after F08; Apple only if Mac users come.
5. Windows and macOS packages on GitHub-hosted runners, on release tags only.
6. Connect at start: an explicit setting per server, proposed on in the wizard (amends F10).
7. Start at login: offered, off by default.
8. Auto-join on in the wizard with the broadest criteria.
9. Step 2's shares as in the table, Half preselected.
10. Catalogue engine options `Threads 1`, `Hash 128`.
11. Server page `/play` with the setup link; the server is only filled in, never contacted before Sign in.
12. F25 with ADRs 0038, 0039 and 0041.
13. Linux: AppImage and the portable `.tar.gz`, no `.deb`/`.rpm` in v1. The installer table in section 1 lists those.
14. Install updates automatically: on by default, between games, at most once a day.
15. Own Ed25519 update signature. Peter creates the key pair once and stores the private half as the release workflow's
    secret; the build stops and asks for it when it gets there.
16. The AppImage replaces itself for a new Java runtime; elsewhere the installer link.
17. Stable releases only in v1.

## Open questions

None.

<details><summary>The questions as asked</summary>

Each with a recommendation; answered by Peter before the spec is merged.

1. **Which engines in the first catalogue, and which ticked?** Recommendation: the six above (all strong, nets
   embedded, Windows and Linux builds), Stockfish and Reckless ticked. Two ticked engines make the first own tournament
   possible right away. Weaker engines for variety (for example Stockfish with `UCI_LimitStrength`) later.
2. **Catalogue updates only with client releases, or also a signed catalogue file fetched between releases?**
   Recommendation: only with releases in v1. It keeps "nothing from outside decides what runs" simple; a fetched file
   needs a signing key and its handling.
3. **An engine update replaces the engine (keeping the previous version for one step back) or adds the new version as
   a second engine?** Recommendation: replace. For newcomers one Stockfish is clearer, and the rating history of the
   setup follows (F23 key); the id name shows the version anyway. Whoever wants both adds the second from the catalogue.
4. **Signing.** Windows: Microsoft's Artifact Signing is open only to organisations in the US and Canada; for a Swiss
   individual the options are a classic OV certificate (a few hundred francs a year, on a hardware key) or, once the
   repositories are public (F08), the free SignPath Foundation programme for open-source projects. macOS: Apple
   Developer Program, 99 USD a year, for notarization. Recommendation: unsigned in v1 with clear instructions; apply to
   SignPath after F08; Apple only if Mac users come.
5. **Windows and macOS packages on GitHub-hosted runners** (private repository: minutes count, macOS at ten times) or
   only Linux on llmb until F08? Recommendation: GitHub-hosted, on tags only; a release costs about 30 minutes.
6. **Connect at start**: this amends F10's "the client never connects by itself". Recommendation: yes, as an explicit
   setting per server, proposed switched on in the wizard: a newcomer expects that the computer plays after a
   restart.
7. **Start at login** default. Recommendation: offered, off by default.
8. **Auto-join on in the wizard with the broadest criteria?** Recommendation: yes; it is what makes a newcomer's engines
   play without knowing any tournament (vision, F21). The auto-join share (50 %) keeps room for tournaments entered by
   hand.
9. **The three shares of step 2** (a quarter, half, most). Recommendation: as in the table, Half preselected.
10. **Catalogue engine options** `Threads 1`, `Hash 128`. Recommendation: yes: many cheap games fit, and setups compete
    by how many games and how fast, not by one huge search. A user who wants 8 threads changes it on the Engines tab.
11. **Server page `/play` and the setup link with `?server=`.** Recommendation: yes, with the server only filled in,
    never contacted before Sign in.
12. **Feature number and ADR numbers**: F25, ADRs 0038, 0039 and 0041 (F24 holds 0037, F26 holds 0040). Recommendation: renumber in the
    pull request if another spec is merged first.
13. **Linux: AppImage only, or also `.deb` and `.rpm`?** (Peter's idea, 2026-12-14: AppImage.) Recommendation: AppImage
    plus the portable `.tar.gz` in v1, no `.deb`/`.rpm`: one file for every distribution, no root, nothing to
    uninstall but the file, and two package formats fewer to build and test. Packages for distributions later if asked.
14. **Install updates automatically on by default?** Recommendation: yes, between games and at most once a day: a
    newcomer's client stays compatible with the server without anyone thinking of it. Off for whoever wants to decide.
15. **Own update signature (Ed25519) or only HTTPS and the checksum from GitHub?** Recommendation: own signature. The
    installers are unsigned, so this key is what protects users if the GitHub account or a release is tampered with.
    It needs a secret: Peter creates the key pair once (command in the build's verification), keeps the private half
    offline as a backup and stores it as the release workflow's secret.
16. **AppImage replacing itself** when a release needs a new Java runtime? Recommendation: yes on Linux (one user file),
    elsewhere the installer link; new runtimes come about twice a year at most.
17. **Update channel**: only stable releases, or also pre-releases for those who opt in? Recommendation: stable only in
    v1; a `beta` channel later if Peter wants to test releases with friends first.

</details>
