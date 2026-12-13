# F19: Verification

- **Pull request:** server from branch `claude/project-thread-ub54os` (link in its description). The protocol and
  the client do not change: book moves reach the engines in `go.moves`.
- **Built by:** Claude (the F19 spec thread).
- **Reviewed by:** a second Claude agent (see the pull request).

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | EPD: names, move counters, skipped lines with line numbers, no valid line is a 400 | `BookReaderTests#readsAnEpdLineWithOrWithoutCountersAndItsName`, `#skipsEmptyLinesAndCommentsAndReportsBadLines`; `BookApiTests#uploadsAnEpdBookAndReportsTheSkippedLines` (2 openings, 1 skipped, "line 3"), `#uploadsPgnPlainGzippedAndZippedAndRefusesBadFiles` (`empty.epd` 400) | pass |
| 2 | PGN: FEN tag, Opening + Variation, comments/NAGs/variations, illegal move at ply n | `BookReaderTests#readsAPgnGamesMainLineAsUciMovesWithItsName`, `#readsCastlesAndPromotionsAndFromAFenTag`, `#stripsCommentsVariationsNagsNumbersAndResults`; `BookApiTests` ("illegal move Ke3 at ply 3" in the report, screenshot `books-light.png`) | pass |
| 3 | `.gz` and one-file `.zip` read; two-file zip and too large refused; unpacking on `BlockingEdge`; temporary file gone | `BookApiTests#uploadsPgnPlainGzippedAndZippedAndRefusesBadFiles` (gz, zip, two files, 4 KB limit, no `bestnode-book-*` file left after the uploads and refusals). The unpacking runs through `BlockingEdge.blocking`/`blockingFlux`, the only `@SchedulerWrapper`; the ArchUnit rules refuse a blocking call elsewhere. No test reads the thread name | pass (thread by the architecture rules) |
| 4 | Chess960 books take X-FEN and 960 castles; standard books skip them; the form and API keep the variants apart | `BookReaderTests#readsAChess960GameAndSkipsGamesOfAnotherVariant`, `#skipsEmptyLinesAndCommentsAndReportsBadLines`, `#acceptsCastlingRightsOnlyWithKingAndRookInPlace`; `OpeningBooksTournamentsTests#validatesTheOpeningsAndTheBook` (Chess960 book in a standard tournament: `openings.book`); `tournamentForm.test.ts` "offers the books of the variant" | pass |
| 5 | Settings: none by default, old settings, clone, each 400 with its field | `OpeningBooksTournamentsTests#validatesTheOpeningsAndTheBook`, `#settingsStoredBeforeF19HaveNoBookAndArePerRound`; `BookApiTests#aBookUsedByATournamentThatHasNotStartedCannotBeDeleted` (someone else's book: `openings.book`); `tournamentForm.test.ts` (round trip of the form) | pass |
| 6 | Sequential 5 openings from 4 over 7: 4,5,1,2,3,4,5; both games of a pairing share it | `OpeningBooksTournamentsTests#takesOpeningsInOrderOrAtRandomWithoutRepeats`, `#startsWithTheOpeningsReadFromTheBookOnePerRound…` (rounds 1–3 get 4, 5, 1) | pass |
| 7 | Random: distinct within the book, every opening once before any repeats; a restart keeps them | `OpeningBooksTournamentsTests#takesOpeningsInOrderOrAtRandomWithoutRepeats` (20 seeds); the openings are stored in `tournament_game.opening` at the start, read back by `TournamentRepository` like the start FENs of F14 (`RestartTests` unchanged and green) | pass |
| 8 | A round's opening only once its first game started; book lines 403 to others | `OpeningBooksTournamentsTests#startsWithTheOpeningsReadFromTheBookOnePerRound…` (round 1 shown, later rounds without opening and FEN); `BookApiTests#onlyTheOwnerAndAnAdminChangeABookAndOnlyAnAdminSharesIt` (unshared 404, shared 403); screenshot `tournament-running-light.png` ("Round 2 · book") | pass |
| 9 | `plies` cuts the line | `OpeningBooksTournamentsTests#cutsALineToThePlies`; `BookApiTests#playsATournamentFromABookWithTheBookMovesMarked` (plies 3 of a 4-ply line) | pass |
| 10 | Book moves before the first go, clocks unchanged, `go.moves`, `book: true`, PGN `[Opening]` and `{book}` without clocks, read back | `ArbiterBookTests#playsTheBookMovesWithoutClocksAndSendsThemInGo`; `PgnTests#marksBookMovesAndNamesTheOpening` (chesslib reads it back); `BookApiTests#playsATournamentFromABookWithTheBookMovesMarked` (real WebSocket clients, `moves[0..2].book`, PGN `1. e4 {book} c5 {book} 2. Nf3 {book}`); local run: `book-cup.pgn` | pass |
| 11 | Draw rule counts engine moves only, the move limit counts book moves | `ArbiterAdjudicationTests#theDrawRuleCountsOnlyEngineMovesAfterABook`, `#theMoveLimitCountsTheBookMoves` | pass |
| 12 | A replacement game keeps its opening and does not replay it | `ArbiterBookTests#aReplacementGameKeepsItsOpeningButDoesNotPlayItAgain`; `running_game.opening` is stored with the running game (V11) so that its replacement gets it | pass |
| 13 | Delete 409 while used by an unstarted tournament; after the start the book can go and the openings stay | `BookApiTests#aBookUsedByATournamentThatHasNotStartedCannotBeDeleted`, `#playsATournamentFromABookWithTheBookMovesMarked` (deleted after the end; rounds and PGN unchanged) | pass |
| 14 | Only the admin shares; a shared book is listed and usable, its lines 403 | `BookApiTests#onlyTheOwnerAndAnAdminChangeABookAndOnlyAnAdminSharesIt`; `OpeningBooksTournamentsTests#validatesTheOpeningsAndTheBook` (a shared book of another user is accepted) | pass |
| 15 | Web UI | `openings.test.ts`, `tournamentForm.test.ts` (opening books), `gameState.test.ts` ("starts the graph at the first engine move after the book"), `router.test.ts`, `palette.test.ts`; screenshots below of tournaments of four Stockfish 16 clients from a small PGN book | pass |
| 16 | `positionsPer`: default round; encounter with 6 FENs; drawn Chess960 per encounter revealed per encounter; book per encounter | `OpeningBooksTournamentsTests#givesEachEncounterItsOwnStartFenWithBothColours`, `#drawsChess960PositionsPerEncounterAndRevealsEachWhenItsEncounterStarts`, `#countsThePositionNumbers`; local run "Pairing cup" (sequential from line 2: encounters get #2, #3, #4, #5; screenshot `tournament-per-pairing-light.png`) | pass |
| 17 | Without a book and per round nothing changes | the 378 tests from before F19 pass unchanged | pass |

## Deviations from the spec

- A Chess960 book takes a PGN game without a `Variant` tag (many Chess960 suites leave it out); a game is skipped
  only when its tag names another variant.
- A standard book also skips positions whose castling rights do not fit the king and rook squares (a Chess960
  arrangement with `KQkq`), which the spec's "playable" check let through.
- In yolo mode, which has no user menu, "Opening books" is linked next to the yolo badge.
- A shared book that is not one's own answers 403 to a delete as well as to its lines (it is visible, so not 404).

## Local run

Server (yolo, PostgreSQL 16) and four clients with Stockfish 16, built from this branch, in the cloud container.
"Book cup": double round robin, 8+0.1, `Classical openings` (7 PGN lines, 1 skipped), random, 8 plies; 12 games,
12 log lines "book moves … played". "Pairing cup": round robin, per pairing, in order from line 2.

Screenshots (in the project files, `bestnode/f19/`): `books-light.png`, `books-dark.png` (upload report, lines),
`form-light.png`, `tournament-running-light.png` (round 1 shows its opening, later rounds "book"),
`tournament-finished-dark.png`, `tournament-per-pairing-light.png`, `tournament-phone.png`, `game-light.png`,
`game-dark.png`, `game-phone.png`, `game-book-light.png`, `game-book-dark.png`, `game-book-phone.png` (book moves
muted and italic, "No analysis", graph from move 5).
