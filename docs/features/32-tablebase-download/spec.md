# F32: Tablebase download

- **Status:** draft
- **Repositories:** server only (the spec lives here). No protocol or client change.
- **Builds on:** F16 (Syzygy WDL probing, available pieces, `tablebasePieces`, the read-only line on *Site settings*),
  F24 and F27 (the cards on *Site settings*), F28 (`Releases`: checked downloads over HTTPS, the app folder, the
  launcher), F31 (container images and their volume, if it is built first).

## Goal

An admin gets Syzygy tables onto the server from the *Site settings* page: they choose *3 to 5 pieces* (378 MiB) or
*3 to 6 pieces* (68.2 GiB), and the server downloads the WDL files itself from a mirror, resumes after interruptions
and restarts, checks every file against a SHA-256 the release ships, refuses when the disk is too small, shows the
progress, and uses each complete level at once, without a restart. Today an operator has to download 510 files by
hand and set `BESTNODE_SYZYGY_PATHS`.

## Scope

In:

- Server configuration: a download folder, mirrors, a free-space margin, an optional rate limit.
- A list of the WDL files with size and SHA-256 for 3 to 6 pieces, shipped as a resource of the server.
- The downloader: one file at a time, resumable with HTTP ranges, checked, moved into place only when verified.
- Activation of a complete level while the server runs (F16's listing done again and swapped).
- A *Tablebases* card on *Site settings* (admins): target level, free space, progress, pause, resume, remove.
- REST endpoints for the card; the target and state stored in the database, so a restart continues.
- Interaction with F28's self-update and the launcher, F27's scheduled updates and F31's container volume.
- Peter's instance: what play.bestnode.org needs (a writable folder), done as part of the build through a plan in
  `nixos-infra`, as for F28.

Not in:

- **7 pieces** (8.5 TiB WDL). The card does not offer it; an operator who has them mounts them as in F16.
- **DTZ tables.** Adjudication needs only WDL (F16).
- **Tables for the engines.** Engines use the tables of their own machine (F16); the client's catalogue (F25) does not
  download tables either. A later feature may.
- **Online probing** (lichess API), as in F16.
- **Downloading through the browser** or uploading tables through the web UI.

## Behaviour

### Words

- **Level**: a set of tables that F16 can use as a whole: **5** (all 145 WDL files with 3, 4 and 5 pieces, 378 MiB)
  or **6** (level 5 plus the 365 files with 6 pieces, 67.8 GiB more, 68.2 GiB in all). The figures are the WDL file
  sizes on tablebase.lichess.ovh (`bytes.tsv`, 2024-06-23).
- **Target**: the level the admin chose: *none*, *5* or *6*.
- **Download folder**: where the server keeps the tables it downloaded.

### Server configuration

```yaml
bestnode:
  tablebases:
    syzygy-paths: ${BESTNODE_SYZYGY_PATHS:}       # F16: directories of the operator, read-only, unchanged
    max-pieces: 7
    download:
      folder: ${BESTNODE_TABLEBASE_FOLDER:${user.home}/.bestnode-server/syzygy}  # empty: downloads off
      mirrors:                                    # tried in this order; {level} is 3-4-5 or 6
        - https://tablebase.lichess.ovh/tables/standard/{level}-wdl/
      min-free: 5GiB                              # what must stay free on the folder's disk after the download
      max-rate:                                   # bytes per second, empty: as fast as the mirror sends
```

- **The folder is one more F16 directory.** At start and after each completed level, the server lists the
  `syzygy-paths` and the download folder together, as F16 does (complete sets only, `max-pieces`). An operator's
  read-only volume and downloaded tables add up: with 3 to 5 pieces mounted, a download of level 6 fetches only the
  6-piece files that are missing in all directories.
- The folder is created if it does not exist. It must be writable; if it is not (or `folder` is empty), the card says
  *Downloads are off: the folder /var/lib/bestnode/syzygy is not writable* (or *no download folder is configured*), and
  F16's tables keep working.
- **The folder is separate from F28's app folder** (`bestnode.update.folder`): self-update deletes old versions in the
  app folder and must never touch 68 GiB of tables, and the tables do not belong to a version.
- **Mirrors** are HTTPS only (plain HTTP only to a loopback host, for tests, as F28); the hosts of the configured
  mirrors are the only hosts the downloader connects to, redirects included. If a file fails on one mirror (refused,
  wrong size, wrong checksum three times), the next mirror is tried for that file. Other mirrors with a different
  layout can be added by their URL with `{level}` and a file name appended.

### The list of files

The server jar contains `syzygy-wdl.tsv`: for every WDL file with 3 to 6 pieces its name, level, size and SHA-256
(510 lines, about 45 KB), produced from the `sha256` and `bytes.tsv` files that lichess publishes next to the tables.
The tables have not changed since 2013 (6 pieces) and 2018; a mirror's own checksum list is not read at run time.

- A file whose size or SHA-256 does not match the list is **never** used: its partial file is deleted and it is
  downloaded again (up to three times per mirror, then the next mirror, then the download stops with an error).
- Tables already in the folder or in a `syzygy-paths` directory with the right size count as present and are not
  downloaded again. Files in the download folder are checked against the list once (SHA-256, on the virtual-thread
  scheduler) when the folder is first scanned after a start or after an admin presses **Check files**, and the result
  is stored, so that 68 GiB are not hashed at every start.

### Downloading

- **One file at a time**, smallest level first (all of level 5, then level 6), within a level in the order of the list.
  One connection to one mirror: politeness towards a free mirror, and a server that plays games beside it.
- A file is written to `<folder>/.partial/<name>` as it arrives (reactor-netty, as F28's `Releases`; writing on
  `BlockingEdge`), at most its listed size. When it is complete and its SHA-256 matches, it is moved (atomic rename in
  the same folder) to `<folder>/<name>`. F16 never sees a partial file: it lists only `*.rtbw` in the folder itself.
- **Resume:** an interrupted file (connection lost, server stopped, pause) keeps its partial file; the next attempt asks
  for the rest with `Range: bytes=<size>-`. A mirror that answers `200` instead of `206` sends the whole file, which
  replaces the partial one. The checksum covers the whole file either way.
- **Retries:** a failed connection is retried after 10 s, 30 s, 1 min, then every 5 minutes, for one hour; then the
  download is *failed* with the last error on the card and **Resume** tries again. Nothing waits on a thread: delays
  are `Mono.delay`.
- **Free space** (on the folder's file store): before starting and before each file the server checks that the
  remaining bytes of the target plus `min-free` fit. If not, it does not start (or stops before the next file) with
  *Needs 68.2 GiB plus 5 GiB to stay free, 52.0 GiB are free.* A full disk while writing stops the download the same
  way, keeping what is complete.
- **Rate:** `max-rate`, if set, limits the bytes per second (a token bucket in the stream, no thread waits).
- **State in the database:** one row `tablebase_download` with the target, the state (`idle`, `downloading`, `paused`,
  `failed`, `done`), the last error and the time of the last change. The files themselves are the progress: what is in
  the folder is done, what is in `.partial/` is begun. A new table only (ADR 0047: migrations expand).
- **The downloader is a `Lifecycle`:** it starts with the server and continues a target that is `downloading`; on stop
  (shutdown, F28 switch) it cancels the transfer, keeps the partial file and does not delay F06's shutdown.

### Activation without restart

When every file of a level is present (downloaded or found), the server lists the tables again (F16's `open`, on the
virtual-thread scheduler) and replaces its current listing. From the next probe on, games use the new level; F16's
mappings are automatic arenas, so the old listing is released when nothing refers to it any more. The log says
*Syzygy WDL tables complete up to 6 pieces (510 files in 1 directory), downloaded*, `/api/site` reports the new
`tablebasePieces`, and the tournament form offers the higher limit at its next load.

- Running tournaments keep their `maxPieces`. A tournament that asked for 6 while only 5 were there (F16's warning
  after a restart) probes 6 from then on, and its warning goes.
- The available pieces only grow during a download: level 5 is activated before level 6 begins.

### Removing tables

**Remove** on the card, after a confirmation that names the size and the tournaments affected, lowers the target:
*Keep 3 to 5 pieces* (deletes the downloaded 6-piece files) or *Remove all* (deletes all downloaded files). The server
first lists the tables again without them (so new probes no longer use them), then deletes the files; tables in
`syzygy-paths` are never deleted. Tournaments that asked for more pieces than remain play on with F16's warning. On
Linux a mapped file that is deleted stays readable for a probe that still holds it, so nothing breaks mid-probe.

### Self-update, launcher, scheduled updates (F27, F28)

- The download folder and the database row survive an update; the new version continues the download where the old one
  stopped (the partial file and the target are on disk and in the database).
- F28's launcher has nothing to do with tables: it never reads, moves or deletes the download folder.
- A download does not hold a scheduled update (F27) or an early-access drain (F28 §7): at the update the downloader
  stops like every Lifecycle and continues after the start. Neither does an update wait for a level to finish.
- A release that ships a changed `syzygy-wdl.tsv` (a correction) checks the files against it at its first start.

### Containers (F31)

- The image sets `BESTNODE_TABLEBASE_FOLDER=/var/lib/bestnode/syzygy`, on the volume the image already has, so that the
  tables survive `docker compose down`. The Compose file's comment names the size: level 6 needs about 70 GiB on that
  volume.
- F16's commented read-only `./syzygy:/syzygy:ro` volume stays as the other way for operators who keep their tables
  elsewhere; both work together as described above.
- If F31 is built after this feature, it takes these two points into its image and Compose file.

### Web UI: the *Tablebases* card

On *Site settings*, below the *Update* card, for admins (others: `403`, card hidden). It replaces F16's read-only line.

- **State line:** *Complete up to 6 pieces: 510 files, 68.2 GiB (145 downloaded, 365 in /syzygy)*, or *none*.
- **Target:** a choice *None*, *3 to 5 pieces (378 MiB)*, *3 to 6 pieces (68.2 GiB)*, each with what is still to
  download (*67.8 GiB to download*), and the free space of the folder's disk (*146 GB free on /var/lib/bestnode*).
  **Download** starts it; a target that does not fit is disabled with the reason.
- **While downloading:** a progress bar for the target (bytes), *Level 6: 212 of 365 files, 41.3 of 67.8 GiB,
  18.4 MB/s, about 25 min left*, the current file, and **Pause** / **Resume**. Level 5 shows *Active* as soon as it is
  complete. The card refreshes every 2 s while it is open and a download runs (a plain `GET`; no new stream).
- **Failed:** the error in `--color-danger` (*tablebase.lichess.ovh: connection refused, retried for 1 hour*) and
  **Resume**.
- **Done:** *Active: complete up to 6 pieces since 14 Dec 22:41*, **Check files**, **Remove**.
- Colours: existing names only: the bar is `--color-info-strong` on `--color-track` (running is blue), errors
  `--color-danger`, the "not enough space" note `--color-warning`. `palette.test.ts` passes without a change.

### HTTP API

| Method and path | Body / answer |
|---|---|
| `GET /api/site/tablebases` | `{ available, folder, writable, freeBytes, target, state, error, levels: [{ level, files, bytes, present, presentBytes, active }], current: { name, bytes, received } , rate }` |
| `PUT /api/site/tablebases` | `{ target: 0 \| 5 \| 6 }`: starts a download or removes, as above; `409` with the reason when it does not fit or downloads are off |
| `POST /api/site/tablebases/pause`, `/resume`, `/check` | the state as `GET` |

All admin only. `GET /api/site` keeps `tablebasePieces` (F16).

### Peter's instance

Building this feature includes making downloads work on play.bestnode.org, through a plan in `nixos-infra` (its
rules; Peter's answer counts as the confirmation it asks for), as F28 did:

- today the server's only writable place there is the app folder `/var/lib/bestnode/releases` (`ReadOnlyPaths` on
  `/var/lib/bestnode`); the plan adds `/var/lib/bestnode/syzygy` (owned by `bestnode`) to `ReadWritePaths` and sets
  `BESTNODE_TABLEBASE_FOLDER` to it;
- the server's `MemoryMax` of 3G is not a limit for the tables: mapped pages are page cache, which the kernel drops
  under pressure, but a probe into a dropped page reads the disk again;
- nothing is deployed while a tournament runs; the release itself arrives by early access (F28).

The download of level 6 itself is not part of the build: Peter starts it on the card (146 GB free on `/` leaves about
73 GB after it).

## Acceptance criteria

1. With `download.folder` empty or not writable, the card says that downloads are off and why, `PUT` is refused with
   `409`, and F16 works as before with `syzygy-paths`.
2. `syzygy-wdl.tsv` holds exactly the 145 files of level 5 and the 365 files of level 6 with size and SHA-256, and a
   test checks its totals (378 MiB, 67.8 GiB) and that F16's table names for 3 to 6 pieces are all in it.
3. Against a local test mirror (a loopback HTTP server serving the small test tables of F16 under a test list),
   choosing a target downloads every missing file one at a time into the folder, verified, and activates the level:
   `/api/site` reports the new `tablebasePieces` without a restart, and a game in a running tournament is adjudicated
   by a table that was downloaded after it started.
4. A file whose bytes do not match its SHA-256 is never moved into the folder, is downloaded again, and after three
   failures per mirror the next mirror is tried; with no mirror left the state is `failed` with the error.
5. A transfer cut in the middle resumes with a `Range` request from the partial size; a mirror answering `200` instead
   of `206` replaces the partial file; the result is verified either way.
6. A server stopped during a download continues it after the start (state from the database, partial file on disk),
   also after an F28 switch to a new version.
7. A target that does not fit (remaining bytes plus `min-free` above the free space) is refused before the first
   byte with the figures; a disk that fills up during the download stops it with the same message, keeping complete
   files.
8. Files already in a `syzygy-paths` directory or in the folder with the right size are not downloaded again; with
   3 to 5 pieces mounted read-only, level 6 downloads only the 6-piece files.
9. Level 5 is active before level 6 begins; a partial level is never used (F16's complete sets only).
10. Remove lowers the available pieces first and then deletes only downloaded files, never files in `syzygy-paths`;
    a running tournament that asked for more plays on with F16's warning.
11. Pause keeps the partial file and Resume continues it; `max-rate` limits the measured rate within 10 %.
12. The downloader connects only to the hosts of the configured mirrors (a redirect elsewhere is refused), over HTTPS
    (HTTP only to loopback); no thread blocks (writes and hashing on `BlockingEdge`), no ArchUnit rule changes, and a
    stop does not lengthen F06's shutdown beyond its timeout.
13. Only admins see the card and use the endpoints (`403` otherwise); the card shows state, target with sizes and
    free space, progress, errors and the buttons as described (frontend tests); screenshots light and dark of an
    idle card, a running download and a failed one in `screenshots/`; `palette.test.ts` passes unchanged.
14. The F31 image (if built) sets the folder on its volume; the operations notes give the sizes and the folder.
15. play.bestnode.org has a writable tables folder through a merged `nixos-infra` plan, deployed when no tournament
    runs.

## Decisions

- **The server downloads, the admin chooses** (ADR 0050): F16 left "how a site gets its tables" to the operator; a
  server that fetches them itself removes the hardest step of turning tablebase adjudication on. The operator's own
  directories stay possible and add up with the downloaded ones.
- **Checksums shipped with the release**, not read from the mirror: the mirror cannot hand over a changed table, and a
  table that differs by one bit gives wrong results silently. The tables do not change, so the list does not age.
- **One file at a time from one mirror**: the mirror is free and run by volunteers; one stream is enough to fill a
  normal line, and it leaves the server's bandwidth for games.
- **Levels 5 and 6 only**: 7 pieces (8.5 TiB) is not a server-side download.
- **Activate complete levels only, at once**: F16's rule (complete sets only) stays; no restart, because F16 already
  reads its listing on each probe.
- **A folder of its own, separate from the app folder**: self-update cleans its folder; tables outlive versions.
- **No new stream for progress**: the card polls while it is open; progress is an admin's occasional look.

## Open questions

1. **Default folder when nothing is configured:** recommended `~/.bestnode-server/syzygy` (the home of the user
   running the server), so `java -jar` works without settings; alternative: no default, downloads only with
   `BESTNODE_TABLEBASE_FOLDER` set (clearer for services, but one more setting).
2. **Second mirror in the defaults:** recommended only lichess, the others (for example sesse.net) added by the
   operator; listing a second one by default makes the fallback work out of the box but adds a host the server talks
   to.
3. **Check of existing files at the first scan:** recommended full SHA-256 once (68 GiB take about 5 to 10 minutes on
   the VPS's disk, in the background); alternative: size only, with **Check files** on demand.
4. **Rate limit on play.bestnode.org:** recommended none (one stream; the VPS's line is far from full with games);
   alternative: for example 50 MB/s.
5. **Peter's instance:** recommended level 6 (you lean to it; 146 GB free leaves about 73 GB), started by you on the
   card once the build is deployed. Should the building thread start it for you instead, when no tournament runs?
