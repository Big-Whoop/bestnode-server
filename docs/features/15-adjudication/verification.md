# F15: Verification

- **Pull requests:** server from branch `claude/project-thread-aceprz` (link in its description); the client only
  takes protocol 0.9.0 in a pull request of its own once the server PR has published it.
- **Built by:** Claude (the F15 spec thread).
- **Reviewed by:** a second Claude agent: no blockers. Fixed after the review: a running game now stores its rules
  (`running_game.adjudication`), so that its interrupted part keeps them after a restart; a rule with a number left
  out is refused with that field instead of reading it as 0; the deviations below are named.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Rules on and off round-trip, ranges refused with the field, old settings adjudicate nothing | `TournamentApiTests#playsARoundRobinOfFourToTheEndAndShowsItLive` (`adjudication.draw.moves`, a missing `adjudication.draw.withinCp`, `adjudication.maxMoves` refused; the Fishtest rules come back as sent); old settings have `adjudication` null, which `GameSetup` reads as none (`ArbiterAdjudicationTests#aGameWithoutRulesIsNotAdjudicated`) | pass |
| 2 | Draw rule: ends drawn with `adjudication`; a score outside, a missing score or a mate before the run is complete prevents it | `ArbiterAdjudicationTests#theDrawRuleEndsTheGameWithTerminationAdjudication`, `#aMoveWithoutAScoreKeepsTheDrawRuleFromEndingTheGame`; shared cases "draw rule: one score outside the window", "… without a score", "… a mate score breaks the run" | pass |
| 3 | `quietOnly`: a capture or pawn move in the run prevents it | shared cases "draw rule quiet only: …" (3 cases) | pass |
| 4 | Not before `fromMove`; ends on the first move from `fromMove` on | shared cases "draw rule waits for fromMove", "draw rule holds on the first move at fromMove (white's)" | pass |
| 5 | Win rule one-sided, mate against counts | shared cases "win rule one-sided: …", "win rule: mate against counts" | pass |
| 6 | Win rule `bothAgree` | `ArbiterAdjudicationTests#theWinRuleWaitsForTheWinnerWhenBothMustAgree`; shared cases "win rule both agree: …" (3 cases) | pass |
| 7 | Move limit after Black's move, from a start position with a move number above 1 | `ArbiterAdjudicationTests#theMoveLimitCountsTheMoveNumbersOfTheStartPosition` (start at move 30, limit 31); shared cases "move limit …" | pass |
| 8 | The rules of chess first | `ArbiterAdjudicationTests#theRulesOfChessComeFirst` (the move limit holds on the very move that mates: `checkmate`, `normal`) | pass |
| 9 | 0.9 clients get `adjudication`, older ones `normal` with the same reason | `ConnectionTests`; `MessageJsonTests` round-trips the new value; by hand the clients (0.9) logged `0-1 (adjudication, win rule: …)` | pass |
| 10 | A replacement game counts from its own first move | by construction: the plies live in the arbiter of each game part and start empty; the rules see a start position's move number only (criterion 7 shows a game from move 30). `InterruptedGamesStorageTests#anInterruptedGameKeepsItsAdjudicationRulesAndItsReplacementGetsThem`: the running game keeps its rules over a restart, the stored interrupted part and the replacement game have them | pass |
| 11 | Standings count adjudicated games as played, not forfeited | an adjudicated game ends as `PLAYED` like any other; by hand the standings showed the adjudicated wins as wins (1, ½, 0; no `+`/`−`) | pass |
| 12 | PGN `Termination "adjudication"` and the comment | `PgnTests#namesTheRuleOfAnAdjudicatedGame`, `GameStoreTests#storesTheAdjudicationRulesAndTheTerminationAdjudication`; by hand: the tournament PGN has `{Adjudicated: draw rule, both engines within ±0.30 for 4 moves} 1/2-1/2` | pass |
| 13 | Presets, pawns in the form, rules on the tournament page | `tournamentForm.test.ts` ("adjudication in the tournament form"), screenshots 01 and 02 | pass |
| 14 | Info box line for the position on screen with the 50-move counter, end sentences, shared cases in both suites | `adjudication.test.ts` (all 25 shared cases, plies from positions, progress), `follow.test.ts` ("says which adjudication rule ended a game"), `gameState.test.ts` (Reason "Draw rule"), screenshots 04–06; `AdjudicatorTests` runs the same 25 cases in Java | pass |
| 15 | Chess960: a castle is quiet, a capture or pawn move is not | `ArbiterAdjudicationTests#aChess960CastleIsQuietForTheDrawRule`, `#aPawnMoveBreaksAQuietRunInChess960` (#105, castle `g1h1`); `adjudication.test.ts` "counts a Chess960 castle, king onto its own rook, as quiet" (chessops) | pass |
| 16 | No new colour; screenshots light and dark | `palette.test.ts`; screenshots below | pass |

## By hand

Server jar and three client jars (protocol 0.9.0 from `publishToMavenLocal`), PostgreSQL 16, Stockfish 16, yolo
mode. A round robin of three at 15+0.15 with a draw rule from move 15 (4 moves, ±0.30), a win rule (3 moves, 4.00,
both agree) and a move limit of 60; client-b plays with `Skill Level 0`. All three games were adjudicated: two by the
win rule (client-b lost both, after both engines agreed), one drawn by the draw rule at move 18.

- [01-form-tcec-light.png](screenshots/01-form-tcec-light.png), [01-form-tcec-dark.png](screenshots/01-form-tcec-dark.png):
  the TCEC preset, then the win rule switched on by hand (both engines must agree).
- [02-tournament-light.png](screenshots/02-tournament-light.png), [02-tournament-dark.png](screenshots/02-tournament-dark.png):
  the rules, one line each; standings with the adjudicated results.
- 04–06, light and dark: the three adjudicated games; Reason "Win rule" or "Draw rule" and the line
  "Adjudication Draw 4/4 · Win 0/3 · Moves 22/60 · 50 moves 1/50".

## Deviations from the spec

- The adjudication line spans the whole info box (label and counts in one line, wrapping between counts), because
  in the value column alone it took four lines. Superseded 2026-12-14 (PR 94): the line wrapped to a varying number
  of lines as the counts changed, so each rule now has its own row (amended spec).
- The win count shows the side on its way to win, `Win 2/3 (white)`.
- The move limit holds from Black's move numbered `maxMoves` on (`>=`), so a game from a start position already
  past the limit is drawn after Black's first move instead of never; server and web UI do the same.
- The shared cases are given as plies, with each move's "quiet" already decided; that a Chess960 castle is quiet is
  checked where the plies are made, by `ArbiterAdjudicationTests` (Java) and `adjudication.test.ts` (chessops),
  rather than through the JSON file as criterion 15 says.
- The Adjudication section of the form sits below MultiPV and Ponder, after the clock, where it has the full width.

## Notes for later features

- `Adjudicator` is the one place for the rules; `lib/adjudication.ts` repeats it, and `adjudication-cases.json`
  keeps them equal: add a case there for every rule change.
- F16 (tablebases) fits in `Adjudicator.verdict` after the rules of chess and before the win rule; Syzygy has no
  castling rights, so only positions without them are probed.
