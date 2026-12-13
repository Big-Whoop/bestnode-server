# F14: Verification

- **Pull requests:** server and client, both from branch `claude/project-thread-25uraw` (links in the PR
  descriptions). The client PR needs protocol 0.8.0, which the server PR publishes when it merges.
- **Built by:** Claude (the F14 spec thread).
- **Reviewed by:** a second Claude agent: no blockers. Fixed after the review: hiding drawn positions is no longer
  quadratic in the number of pairings; all positions are shown once the tournament is over (a round whose games were
  all forfeited would otherwise stay "drawn"); repetitions in Chess960 count an en passant square only where a
  capture is possible, as chesslib does in standard games; two castling rights on one side of the king are refused;
  a client of a future major protocol version counts as knowing variants; the web UI numbers a start FEN exactly as
  the server does (`KQkq` or descending Shredder rights, counters `0 1`).

## The rules layer first

The spec asked for a rules layer over chesslib (`Chess960Board`) that is proven before anything else is built. It is
`game.Position`: chesslib with castling turned off for every position, plus castling of its own (generating,
checking, playing, the rights, X-FEN in and out); every other move is chesslib's. It works for both variants, so
the arbiter, `PvLines` and the PGN writer use one class. It passed before the rest was built:

- `PositionTests#countsChess960MovesAsPublished`: the first 16 positions of the chessprogramming wiki's "Chess960
  Perft Results", each to depth 4 (all counts equal).
- `PositionTests#countsStandardMovesAsChesslibDoes`: the start position and Kiwipete to depth 4, unchanged.
- Castle and king move to the same square (`b1a1` against `b1c1`), the king already on g1 (`g1h1`), attacked
  squares and check, lost rights, file-letter rights, a castle that is the only legal move (no stalemate).

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Variant default, unknown variant, numbers out of range, positions in standard, both lists in 960, old settings, clone | `TournamentApiTests` (400 for `variant` and `chess960Positions`, default `standard`), `Chess960TournamentsTests#validatesTheVariantSettings`, `#settingsStoredBeforeF14AreStandardAndTheVariantIsCopiedByAClone`; clone in the UI copies both (`tournamentForm.test.ts`) | pass |
| 2 | Number functions both ways | `Chess960Tests` (all 960 numbers map back, bishops on both colours, king between the rooks), `chess960.test.ts` (the same in the web UI) | pass |
| 3 | Drawn positions: different, never 518, stored in pairings, secret until the round's first game, same for both games of a pairing, kept over a restart | `Chess960TournamentsTests#drawsDifferentPositionsWithoutTheStandardOneAndKeepsThemSecretUntilTheirRoundStarts`; by hand: rounds 2 and 3 showed "drawn" until they started, and a server restart kept the positions | pass |
| 4 | Given positions in turn | `Chess960TournamentsTests#playsTheGivenPositionsInTurnWithBothColoursPerPairing` | pass |
| 5 | Perft | see above | pass |
| 6 | Castles, attacked squares, PGN with Variant/SetUp/FEN/O-O read back | `ArbiterTests#playsAChess960GameWithCastlesAsKingOntoRook`, `#aChess960CastleThroughAnAttackedSquareIsAnIllegalMove`, `PgnTests#writesAChess960GameWithItsVariantAndCastles` (the SAN is read back move by move to the same final position) | pass |
| 7 | Engine without `UCI_Chess960`, client older than 0.8 | `Chess960TournamentsTests` (capability part, with `Clients.connectOld`) | pass |
| 8 | Client sets `UCI_Chess960`, sends `position fen`, ends a seat without the option, replaces a configured value, UI refuses it, engines page | client `GamesTests#playsChess960WithItsOptionOnAndAlwaysFromAFen`, `#setsMultiPvAndPonderFromTheAssign` (now also `UCI_Chess960 false`), `#endsAChess960SeatOfAnEngineWithoutTheOption`, `#acceptsChess960CastlingRightsOnlyInAChess960Game`; `UciCommandsTests#sendsChess960PositionsAlwaysAsAFenWithTheirRookFiles`; `uci_chess960` joins `SET_BY_THE_TOURNAMENT` | pass |
| 9 | `Notation.isFen` per variant, `assign` JSON with and without `variant` | `NotationTests`, `MessageJsonTests#carriesTheVariantOfAnAssign` | pass |
| 10 | Replacement game of a Chess960 game | `InterruptedGamesStorageTests#aChess960GameIsContinuedAsAChess960GameWithItsCastlingRights`; by hand: after a restart the replacement game was `chess960` from `8/8/4K1k1/pp1B4/8/r3PR2/Pb3P2/8 w - - 12 47` with `[Variant "Chess960"]` | pass |
| 11 | Game page, dialog, O-O, king-to-rook arrow, rounds list, badge | `chess960.test.ts` (chessops replays a Chess960 game with both castles), screenshots below | pass |
| 12 | Standard unchanged | the whole server, protocol and client suites pass unchanged | pass |

## By hand

Server jar and three client jars from these branches, PostgreSQL 16, Stockfish 16 (`UCI_Chess960` reported), yolo
mode. Three Chess960 tournaments with drawn positions, MultiPV 3. The client log shows
`setoption name UCI_Chess960 value true` for every game. Stockfish's castles reached the server as king takes rook
(`c1h1`, `c8h8`), which the arbiter accepted and the move list shows as `O-O`.

- [tournament-light.png](screenshots/tournament-light.png), [tournament-dark.png](screenshots/tournament-dark.png):
  settings line "Chess960 · … · positions drawn at the start"; round 1 "#681", rounds 2 and 3 "drawn".
- [form-chess960.png](screenshots/form-chess960.png): Variant Chess960, double round robin preselected, the
  positions field and its hint.
- [games-list.png](screenshots/games-list.png): the "960" badge.
- [game-finished.png](screenshots/game-finished.png): "Mode Chess960 #698 (view)", `O-O` in the move list, the
  king-to-rook arrow `c1→h1` of an engine line; "(view)" keeps on one line in the narrow box.
- [game-dialog.png](screenshots/game-dialog.png): the start position dialog titled "Chess960 #698".
- [game-phone.png](screenshots/game-phone.png): phone width, dark.
- [game-live.png](screenshots/game-live.png): a running Chess960 game.

## Notes

- The layer is called `Position`, not `Chess960Board` as in the spec, because it plays standard games too.
- In the first local restart the server's jar had been rebuilt under the running server, so it could not load
  classes and left a finished game unstored; that game was replaced after the restart and the following games of
  that run were abandoned by the clients' busy limit while their old seats waited for reassignment. Most likely
  this came from the broken jar rather than from F14: the second restart, with an intact jar, replaced the running
  Chess960 game and played on normally.
