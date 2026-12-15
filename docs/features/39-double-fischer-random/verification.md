# F39: Double Fischer Random — verification

Built on branch `claude/project-thread-ryuz2h` (2026-12-15). `./gradlew build` green locally (JDK 25), CI on the pull
request.

| # | Criterion | How it was checked |
|---|---|---|
| 1 | `dfrcStartFen` and `dfrcNumbers` inverse for all 921 600 pairs; `dfrcStartFen(n, n)` = `startFen(n)`; a later position gives empty | `Chess960Tests.dfrcStartFensAndNumberPairsAreInverseForAllPairs` (all pairs, under a second), `readsDfrcPairsWithShredderRightsAndNothingLater` (X-FEN and Shredder rights, wrong rights, a position after 1.e4, a white piece on Black's rank). |
| 2 | Settings refused with 400 naming the field; stored settings without the fields read as before | `DfrcTournamentsTests.validatesTheDfrcSettings`: numbers outside 0 to 959, 101 positions, together with `chess960Positions`, `startFens` or a book, in a standard tournament (`dfrcPositions`); `chess960Draw` `dfrc` in a standard tournament (`chess960Draw`); settings built with the constructor before F39 read as empty / `chess960`. |
| 3 | 1 000 drawn positions: no symmetric, no repeated pair; secret until their first game | `DfrcTournamentsTests.aThousandDrawnDfrcPositionsHaveNoSymmetricAndNoRepeatedPair`; `drawsDfrcPositionsAndKeepsThemSecretUntilTheirRoundStarts` (round 1 shown, later rounds `null`, as F14's test). |
| 4 | Perft depth 4 for ≥ 12 DFRC positions against Stockfish; castling per side by its own rooks; SAN | `PositionTests.countsDoubleFischerRandomMovesAsStockfish`: 14 start positions (0/959, 959/0 with kings on g and b; 709/518 and 518/709 with king b, rook a for one side only; standard against Chess960 arrangements; KQkq and Shredder rights) and 3 positions with the minor pieces gone so that castles count, all equal to Stockfish 17.1 `go perft 1..4` with `UCI_Chess960`. `eachSideCastlesByItsOwnRookSquaresWithTheKingsOnDifferentFiles` (king b1 against king f8, O-O and O-O-O for both). F14's castling layer needed no change. |
| 5 | Both colours per position with 2 games per encounter, and with 1 game and 2 cycles | `drawsDfrcPositionsAndKeepsThemSecretUntilTheirRoundStarts` (2 games per encounter), `playsTheListedPositionsInTurnWithBothColoursInTwoCycles` (1 game, 2 cycles). |
| 6 | Game page, list, mini board, PGN show "DFRC w/b"; Chess960 still "#n"; screenshots | `lib/chess960.test.ts` (labels, short labels, settings line with the one-colour hint), `BoardsTests.namesTheNumberPairOfADfrcStartPosition`, `PgnTests.namesTheNumberPairOfADfrcStartPosition`; screenshots below from a real local run. |
| 7 | By hand: two engines, `chess960Draw` `dfrc`, 2 games per encounter, 4 rounds, no illegal move | Local server (yolo) and two clients, Stockfish 17.1 at Skill Level 20 and at Skill Level 8 (see deviations), 6+0.1, round robin, 2 games per encounter, 4 cycles = 4 rounds. All 8 games ended normally (mate), positions 838/116, 12/122, 63/299, 407/681, each with both colours; 8 O-O and 4 O-O-O played. PGN: [dfrc-check.pgn](verification/dfrc-check.pgn), every game with `[DFRC "w/b"]`. |
| 8 | Build green, rules unchanged, nothing disabled | `./gradlew build` exit 0. |

Screenshots (light/dark): running tournament with mini boards ([light](verification/running-light.png),
[dark](verification/running-dark.png)), finished tournament ([light](verification/tournament-light.png),
[dark](verification/tournament-dark.png)), game list ([light](verification/games-light.png),
[dark](verification/games-dark.png)), game page ([light](verification/game-light.png),
[dark](verification/game-dark.png)). No colour was added or changed.

Deviations:

- **Criterion 7 with Stockfish twice** instead of "Stockfish and one more": only Stockfish was at hand in the
  container; the two skill levels make two different players, and both engines castled on both wings in DFRC
  positions.
- **Stored settings without the fields** are checked through the settings constructor from before F39 (a missing
  JSON field reads as `null` the same way), not with stored JSON.
- **No `GameView.chess960.dfrc` field.** The game page and game list already work the Chess960 number out of the start
  FEN in the browser (`lib/chess960.ts`, as F14 built it); the DFRC pair is worked out the same way (`dfrcOf`). The
  mini boards get no start FEN, so `BoardView` gained `dfrc` ("518/312" or absent).
- **The form has no DFRC fields** (F40 designs the form). An edited or cloned tournament keeps its DFRC settings
  through the form unchanged, as long as it stays Chess960 without other positions.
- The settings line shows the one-colour hint in brackets after "DFRC drawn" / "n DFRC positions".
- Drawn DFRC positions are drawn with a set of used pairs instead of a shuffled list of all 920 640 pairs, so that a
  draw costs nothing; with fewer draws than pairs no pair repeats.
