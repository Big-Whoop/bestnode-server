# F32: Verification

- **Pull request:** server, branch `claude/project-thread-9h3kgs` (link in the PR description). No protocol or client
  change. The migration is `V22__tablebase_download.sql` (a new table only).
- **Built by:** Claude (the F32 spec thread), on main after the spec (#118).
- **Reviewed by:** a second Claude agent (see the pull request).

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Without a writable folder the card says that downloads are off, `PUT` is `409`, F16 works as before | `TablebaseDownloadApiTests#withoutAFolderTheCardSaysThatDownloadsAreOffAndATargetIsRefused`, `TablebaseDownloadsTests#withoutAFolderDownloadsAreOff`, `#aFolderThatCannotBeWrittenToTurnsDownloadsOff`; F16's `TablebaseApiTests` unchanged and green | pass |
| 2 | `syzygy-wdl.tsv` holds the 145 and 365 files with size and SHA-256; totals and F16's table names | `TablebaseDownloadsTests#theShippedListHasTheTablesOfThreeToSixPiecesWithTheirSizes` (377.8 MiB, 67.83 GiB, exactly `Material.tables(3..6)`); by hand: all 145 files of 3 to 5 pieces downloaded from tablebase.lichess.ovh matched the list | pass |
| 3 | Against a test mirror a target downloads every missing file one at a time, verified, and activates the level without a restart | `TablebaseDownloadsTests#downloadsWhatIsMissingOneFileAtATimeAndUsesTheLevelWithoutARestart` (a probe that found nothing before finds the win after; `Tablebases.pieces()` is 3); by hand against the real mirror: `tablebasePieces` went from 0 to 5 in the running server, log *Syzygy WDL tables complete up to 5 pieces (145 files in 1 directory), downloaded* | pass (see deviations: probe instead of a whole game) |
| 4 | A file that does not match its SHA-256 is never kept; three tries per mirror, then the next; no mirror left: `failed` | `#aFileThatDoesNotMatchItsChecksumIsNeverKeptAndTheNextMirrorIsTried`, `#withNoMirrorThatDeliversTheTableTheDownloadFailsAndKeepsNothingOfIt`, `#aMirrorThatSendsMoreThanTheTableIsCutOffAtItsSize`; retries over time: `#aFileThatNoMirrorDeliversIsTriedAgainAfterAWhile`, `#aFileThatKeepsFailingEndsTheDownloadOnceItWasTriedForLongEnough` | pass |
| 5 | A cut transfer resumes with `Range`; a `200` replaces the partial file | `#aTransferCutInTheMiddleIsContinuedWithARangeRequest` (`bytes=3912-`), `#aMirrorThatSendsTheWholeFileInsteadOfTheRestReplacesWhatWasBegun`, `#aMirrorWithoutTheRestOfAFileMakesItStartOver` (416) | pass |
| 6 | A stopped server continues after the start | `#aServerStoppedDuringADownloadContinuesItAfterTheStart`; by hand: server killed after 22 files with 4.2 MB of `KBPvKQ.rtbw` begun, the next start went on by itself to all 145 | pass (an F28 switch stops the same `Lifecycle`; not run by hand) |
| 7 | A target that does not fit is refused with the figures; a full disk stops the download and keeps complete files | `#aTargetThatDoesNotFitIsRefusedBeforeTheFirstByte`, `#aDiskTooFullForTheNextFileStopsTheDownloadAndKeepsTheCompleteFiles` (the check before each file); by hand: 3 to 6 pieces on a disk with 55.6 GiB free is refused on the card ([04](screenshots/04-not-enough-space-light.png)) | pass, except a write that fails on a full disk: read only (`TablebaseMirrors.write` ends the download with the error), no test fills a disk |
| 8 | Tables in `syzygy-paths` or in the folder are not downloaded again | `#tablesOfTheOperatorAreNotDownloadedAgainAndNeverDeleted`, `#theRateLimitSlowsTheTransfer` (five files already in the folder) | pass |
| 9 | Level 5 is active before level 6 begins; a partial level is never used | `#theFirstLevelIsInUseBeforeTheSecondBegins` | pass |
| 10 | Remove lowers the pieces first, deletes only downloaded files | `#removeTakesTheTablesOutOfUseAndDeletesOnlyTheLevelAboveTheTarget`, `#tablesOfTheOperatorAreNotDownloadedAgainAndNeverDeleted`, `#aFolderThatIsADirectoryOfTheOperatorTurnsDownloadsOffAndItsTablesStay`, `#tablesPutIntoTheFolderByHandStayUnlessTheTargetIsLowered`; by hand: target 0 emptied the folder, `tablebasePieces` 0 | pass |
| 11 | Pause keeps the partial file, Resume continues it; `max-rate` holds within 10 % | `#pauseKeepsWhatWasBegunAndResumeContinuesIt`, `#theRateLimitSlowsTheTransfer` (100 kB/s asked, 90 to 110 measured over 2.4 s), `#pausingInTheMiddleOfWritingDropsNoError`; by hand: 5 MB asked, 57 MB in 12 s | pass |
| 12 | Only the mirrors' hosts, HTTPS (HTTP to loopback); nothing blocks; no rule changes; stop does not wait | `#onlyTheHostsOfTheMirrorsAreAsked`; `ArchitectureTests` unchanged and green; `stop()` only disposes the subscription (read, not measured) | pass |
| 13 | Only admins; the card; screenshots; palette unchanged | `TablebaseDownloadApiTests#onlyAdminsSeeAndUseTheCard`; `tablebases.test.ts` (6 tests: sizes, targets, shortage, state line, progress, removal); `palette.test.ts` green, no new colour; [screenshots](screenshots/) 01 idle, 02 downloading, 03 done, 04 not enough space, 05 failed, each light and dark | pass |
| 14 | The F31 image sets the folder; the operations notes give sizes and folder | F31 is not built (spec PR #117 is open): its thread is told to set `BESTNODE_TABLEBASE_FOLDER=/var/lib/bestnode/syzygy`; `README.md` lists the setting with the sizes | open until F31 |
| 15 | play.bestnode.org has a writable tables folder | `nixos-infra` plan, after this pull request (not while a tournament runs) | open |

`./gradlew build` is green with 3050 server tests.

## Deviations from the spec

- **Activation is checked by a probe, not by a whole game** (criterion 3): the arbiter reads `Tablebases.current()` at
  every probe (F16, `GameRunnerTests`), so the test shows that a position without a verdict before the download has one
  after it, in the same running `Tablebases`.
- **One choice instead of a Remove button:** the card has the three targets as one choice; choosing a lower one shows
  **Remove** and the confirmation with the files, their size and the tournaments that asked for more pieces (read from
  `/api/tournaments` in the browser, since the tablebase package does not know tournaments).
- **Tables are set aside before they are deleted:** removed files go to `<folder>/.removed/` (a rename), the tables are
  listed again, then the files are deleted. A crash in between leaves nothing in use that should be gone.
- **Tables are removed only when an admin lowers the target**, at that moment. Tables put into the folder by hand are
  listed like any F16 directory and stay, at a start and when the target is raised.
- **A download folder that is, holds or lies in a `syzygy-paths` directory turns downloads off** with the reason on the
  card, so that the server can never move or delete the operator's tables (found in the review).
- **The SHA-256 of files already in the folder is computed when a download or *Check files* runs**, not at every first
  scan after a start: tables that lie in the folder without a target are used by their size like any F16 directory.
  Every file the server downloaded itself is checked before it is moved in. The checked names are in
  `<folder>/.verified`, with a mark of the list they were checked against; a release with another list checks again at
  its first start.
- **`retry-for`** (default `1h`) and **`retry-delays`** (default 10 s, 30 s, 1 min, 5 min) are settings, so that tests
  need not wait; the hour starts again whenever a transfer
  got further than before.
- **The view has more fields** than the spec's table: `off` (why downloads are off), `minFreeBytes`, `changedAt`, and
  per level `downloaded` and `downloadedBytes`.
- **`min-free` is written `5GB`**, which Spring reads as 5 GiB.
- **What arrived before a transfer broke is written** before the error is passed on, so that the next attempt asks only
  for the rest, also for files smaller than the 1 MiB that is gathered before a write.

## Notes for later features

- F31 (containers): set `BESTNODE_TABLEBASE_FOLDER=/var/lib/bestnode/syzygy` in the server image and name the 70 GiB
  in the Compose file's comment.
- The card polls every 2 s only while a download runs; the rate is measured over 2 s and jumps between small files.
- A mirror with another layout needs `{level}` in its URL (`3-4-5` or `6`) and the file name appended; a mirror that
  keeps all files in one folder simply has no `{level}`.
- A pause, another target or a stop interrupts the file work under way; the partial file stays and nothing is reported.
- When an admin lowers the target while a file of the higher level is just being moved in, that one file can stay in
  the folder; it is not used (its level is incomplete) and goes at the next lowering.
- Two admins changing the target at the same moment are not serialised: the later write wins.
