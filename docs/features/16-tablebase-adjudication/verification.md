# F16: Verification

- **Pull requests:** server from branch `claude/project-thread-j7lf1l` (link in its description). No protocol
  or client change: the rule ends games with F15's termination `adjudication`.
- **Built by:** Claude (the F16 spec thread).
- **Reviewed by:** a second Claude agent, who checked the port line by line against Fathom's `tbprobe.c` (tables,
  encoding, decompression, `probe_ab`/`probe_wdl`): no blockers. Fixed after the review: any exception of a probe
  (not only a table's) decides nothing instead of failing the game; one unreadable file costs only its table, and a
  failed listing leaves the server without tables instead of breaking `/api/site`; switching the rule on by hand
  starts again from the defaults; the warning and the Site settings line use the spec's words.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | No paths: starts as before, `tablebasePieces: 0`, no rule in the form, a tournament asking for it refused | `TournamentApiTests` (`adjudication.tablebase.maxPieces` 5 refused with "this server has no tablebases", 9 with "between 3 and 7"); `AccountApiTests` reads `/api/site` without paths; the form shows the rule only with `tablebasePieces` above 0 (or when stored settings already use it) | pass |
| 2 | Largest complete level, warning for an incomplete one, `max-pieces` caps, DTZ ignored | `SyzygyTablebaseTests#findsTheLargestCompleteSet` (3–4 complete plus some 5-piece files: 4 and a warning), `#findsNoSetWithoutAll3PieceTables`, `#capsTheSet`, `#knowsEveryTableName` (5/30/110/365/1001 tables); only `*.rtbw` is listed. By hand the full 3–5 set logged "Syzygy WDL tables complete up to 5 pieces (145 files in 1 directory)" and `/api/site` said 5 | pass |
| 3 | Expected WDL for every case, pawns, en passant, both sides to move | `SyzygyTablebaseTests#probesTheTestTables` (520 cases from the 8 tables in `src/test/resources/syzygy/`), `#probesTheFullSet` (1870 cases over all 145 tables of 3–5 pieces, en passant and cursed positions among them; runs when `BESTNODE_TEST_SYZYGY` names a full set, skipped by an assumption otherwise). Cases made with python-chess 1.11.2 by the scripts in `cases/`; all 2390 matched locally with the full set | pass |
| 4 | A won position at counter 0 ends at once, a drawn one in a draw | `ArbiterTablebaseTests#aWonPositionAfterACaptureEndsTheGame`, `#aDrawnPositionEndsTheGameAtAnyCounter`; by hand: Q v R from a start position, Stockfish took the rook on move 7 and the game ended `1-0 (adjudication, tablebase: KQvK, win for white)` | pass |
| 5 | 50-move rule: cursed win drawn, a win waits for counter 0, `ignore50` decides at once | `#aWinWithARunningCounterWaitsUnlessThe50MoveRuleIsIgnored`, `#aLostPositionWithARunningCounterPlaysOn`, `#aCursedWinIsADrawUnlessThe50MoveRuleIsIgnored`, `TablebaseAdjudicatorTests`; by hand the Q v R games played six checks (counter above 0) before the capture ended them | pass |
| 6 | `decisive` lets draws play on, `draws` lets wins play on | `#decisiveLetsDrawsPlayOnAndDrawsLetsWinsPlayOn` | pass |
| 7 | No probe with castling rights (also Chess960 X-FEN) or too many pieces | `#aPositionWithCastlingRightsIsNotProbed`, `#aChess960PositionWithCastlingRightsIsNotProbed`, `#aPositionWithMorePiecesThanTheRuleAllowsIsNotProbed`, `SyzygyTablebaseTests#doesNotProbeCastlingRightsOrTooManyPieces` | pass |
| 8 | Rules of chess first, tables before the F15 rules | `#mateComesBeforeTheTables`, `#theTablesComeBeforeTheDrawRule` | pass |
| 9 | A missing or broken file decides nothing, one warning, the game goes on | `SyzygyTablebaseTests#ignoresAFileCutShort`, `#aBrokenTableDecidesNothing`, `#aFileThatCannotBeReadCostsOnlyItsOwnTable` (a dangling link) (a table is opened once per server run, its failure kept, so the warning comes once) | pass |
| 10 | No probe on an event loop thread, no ArchUnit rule changed | `GameRunnerTests#aMoveOfAGameWithTablebasesGoesToTheArbiterOnAVirtualThread`; the listing runs on `BlockingEdge` too; `ArchitectureTests` unchanged and green | pass |
| 11 | Fewer pieces after a restart: plays on, probes what it has, warning | the arbiter probes up to `min(maxPieces, pieces the server has)`; `adjudication.test.ts` "warns when the server has fewer pieces than the rule asks for"; the tournament page shows `tablebaseWarning` in the warning colour | pass |
| 12 | PGN `Termination "adjudication"` and the comment | `PgnTests#namesTheTableOfATablebaseAdjudication` (`{Adjudicated: tablebase, KQvK, win for white} 1-0`) | pass |
| 13 | Form, TCEC preset, tournament page line, end sentences, screenshots, no new colour | `tournamentForm.test.ts` ("tablebases in the tournament form"), `adjudication.test.ts`, `follow.test.ts` ("says what the tablebases showed"), `gameState.test.ts` (Reason "Tablebase KQvK"), `palette.test.ts`; screenshots below | pass |
| 14 | Compose proposal with the volume, operations notes with sizes | not built: the repository has no Compose proposal or operations notes yet (F07). The F07 backlog row now carries the Syzygy volume and `BESTNODE_SYZYGY_PATHS`; the sizes are in the spec | deferred to F07 |

`./gradlew build` locally: 2886 tests, 1870 of them skipped (the full-set cases without `BESTNODE_TEST_SYZYGY`), none
failed; with `BESTNODE_TEST_SYZYGY=/path/to/3-4-5` they run and pass.

## By hand

Server jar with `--bestnode.tablebases.syzygy-paths=/tmp/syzygy` (the full 3–5 WDL set from tablebase.lichess.ovh),
yolo mode, PostgreSQL 16, two client jars with Stockfish 16, 20+0.2, rule up to 5 pieces, wins and draws, 50-move
rule observed.

- A KRP v KR start position: both games ended after the first move, `1/2-1/2 (adjudication, tablebase: KRPvKR, draw)`.
- Q v R (`8/8/3k4/8/8/3K4/r7/6Q1 w - - 0 1`): both games went on while the counter ran and ended with the capture
  of the rook, `1-0 (adjudication, tablebase: KQvK, win for white)`.

Screenshots, light and dark:

- [01-form-tcec-light.png](screenshots/01-form-tcec-light.png), [01-form-tcec-dark.png](screenshots/01-form-tcec-dark.png):
  the TCEC preset switches the tablebases on with the server's 5 pieces.
- [02-tournament-light.png](screenshots/02-tournament-light.png), [02-tournament-dark.png](screenshots/02-tournament-dark.png):
  the rule line "Tablebases: up to 5 pieces, wins and draws".
- [03-game-tablebase-win-light.png](screenshots/03-game-tablebase-win-light.png), [03-game-tablebase-win-dark.png](screenshots/03-game-tablebase-win-dark.png):
  Q v R won after Qxa2; Reason "Tablebase KQvK".
- [04-game-tablebase-draw-light.png](screenshots/04-game-tablebase-draw-light.png), [04-game-tablebase-draw-dark.png](screenshots/04-game-tablebase-draw-dark.png):
  KRP v KR drawn; Reason "Tablebase KRPvKR", Adjudication "Tablebases ≤5".

## Deviations from the spec

- The environment form is `BESTNODE_SYZYGY_PATHS` (comma-separated) instead of Spring's indexed list form; the spec
  is updated.
- The reason for a draw by the 50-move rule is `draw, cursed win for <side>` for both the cursed win and the blessed
  loss (the side named is the one with the cursed win); the PGN comment has a comma before the verdict. Spec updated.
- The form also shows the rule when stored settings use it on a server without tables (a clone or an edit), so that
  it can be switched off; the piece choice keeps a stored limit above the server's.
- The info box's Adjudication line names the rule, "Tablebases ≤5", without a verdict (open question 4), so that a
  game with only this rule shows that it has one.
- Criterion 14 waits for F07 (above).
- Editing a tournament whose limit is above the pieces the server has now is refused (the spec's refusal applies to
  updates too); lower the limit or switch the rule off to save other changes.

## Notes for later features

- `SyzygyTablebase` reads WDL only; a DTZ port (for "mate in" lines) would reuse `WdlTable`'s decompression.
- A 6- or 7-piece set is used as soon as it is complete in the configured directories; the cases scripts in
  `cases/` (`python3 cases.py <tables> <seed> <per table> <dir>`, `python3 ep.py <tables> <per table> <dir>`) make
  cases for any set.
