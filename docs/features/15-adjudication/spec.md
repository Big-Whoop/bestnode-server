# F15: Adjudication

- **Status:** approved
- **Repositories:** server (the spec lives here), protocol (one enum value). The client changes only by taking
  the new protocol version.
- **Builds on:** F02 (the arbiter, `End`, `Termination`), F03 (scores per move, the game page), F04 (tournament
  settings and form), F06 (replacement games), the follow dialogs (PR 41, end sentences). Independent of F14
  (Chess960), which takes protocol 0.8; the rules apply to Chess960 games as specified below.

## Goal

A tournament owner can let the server end games that are decided in all but name, as engine tournament software
does (cutechess-cli, fastchess, Fishtest, TCEC): a **draw rule** (both engines see a level position for a number of
moves), a **win rule** (an engine sees itself clearly lost for a number of moves) and a **move limit**. Long
shuffling endgames and hopeless positions no longer cost a tournament hours, and the rules are the familiar ones,
with presets for the values Fishtest and TCEC use.

## Scope

In:

- Tournament settings: an optional `adjudication` with three independent rules: draw rule, win rule, move limit.
- Arbiter: applies the rules after every move, from the scores the engines sent with their moves.
- Protocol: `Termination.ADJUDICATION` (`"adjudication"`, the PGN value).
- Web UI: the rules in the tournament form (with the presets Fishtest and TCEC) and on the tournament page; the
  end sentences in the game page and the follow dialogs; a line in the game page's info box that shows how far
  each rule has got in the position on screen.
- PGN: `Termination "adjudication"` and a comment naming the rule.

Not in:

- **Tablebase adjudication** (Syzygy): needs endgame tables on the server and a prober; F16, specified after this
  one, with a Java port of Fathom's WDL probing reading tables from a configured directory (Peter, 2026-12-13).
  Syzygy tables hold no castling rights, so F16 probes only positions without them, in both variants.
- Adjudication of games outside a tournament (the test matches of F02): they keep playing to the end.
- Changing the rules of a tournament once it has started.
- Engine resignation or draw offers sent by a client: a client never claims a result (ADR 0004).

## Behaviour

### Words

- **Score of a move**: the mover's evaluation when it sent `bestmove`, rank 1: the score that the game page shows
  for the move and that PGN writes as `[%eval]` (from the mover's view here). Mate for the mover counts as
  better than every centipawn value, mate against it as worse; a bound counts as the value it gives; the WDL is
  not used. A move whose engine sent no score has **no score**.
- **Move number**: the full-move number of the position before a move, as the FEN counts it, so a game from a
  start position with move 12 starts at move 12.
- **Capture or pawn move** (for `quietOnly`): a move that takes an opponent's piece (en passant included) or
  moves a pawn, as the game's rules decide it. In a Chess960 game (F14) a castle is written as the king moving onto
  its own rook (`b1a1`); it is neither a capture nor a pawn move, so the check uses the rules layer of F14, never
  "the destination square was occupied". The browser decides it with chessops in the game's variant.
- The rules look only at the moves of the game itself, never at moves of a start position's line, and in a
  replacement game (F06) only at the moves of that game: an interruption starts every count again.

### Settings

`TournamentSettings` gains `adjudication`, `null` or absent for none. Each rule is `null` when it is off.

```json
"adjudication": {
  "draw": { "fromMove": 34, "moves": 8, "withinCp": 20, "quietOnly": false },
  "win": { "moves": 3, "atLeastCp": 600, "bothAgree": false },
  "maxMoves": 200
}
```

| Field | Meaning | Allowed |
|---|---|---|
| `draw.fromMove` | the first move number at which the draw rule may end a game | 1 to 500 |
| `draw.moves` | how many moves of each engine in a row must be level | 1 to 100 |
| `draw.withinCp` | level means a score from −withinCp to +withinCp | 0 to 500 |
| `draw.quietOnly` | those moves must also contain no capture and no pawn move (TCEC) | `true`, `false` |
| `win.moves` | how many moves in a row the losing engine (and, with `bothAgree`, the winning one) must see it | 1 to 100 |
| `win.atLeastCp` | the margin: the loser's score at most −atLeastCp, the winner's at least +atLeastCp | 100 to 10 000 |
| `win.bothAgree` | the winning engine must agree, not only the losing one | `true`, `false` |
| `maxMoves` | the game is drawn after Black's move with this number | 20 to 1 000 |

Settings stored before F15 have no `adjudication` and play as before. A value outside its range is refused with
`invalid` naming the field (`adjudication.draw.moves`), as every other setting.

### The rules

The arbiter checks after every move, once the rules of chess have not ended the game (mate, stalemate,
insufficient material, threefold repetition, 50 moves), in this order:

1. **Win rule.** For the side L that has just moved and for its opponent: the last `win.moves` moves of L each
   have a score of −atLeastCp or worse. With `bothAgree`, the last `win.moves` moves of L's opponent also each
   have a score of +atLeastCp or better. Then L loses. A move without a score breaks the run.
2. **Draw rule.** The move just made had a move number of at least `fromMove`, and the last 2 × `draw.moves`
   plies of the game each have a score from −withinCp to +withinCp; with `quietOnly`, none of those plies was a
   capture or a pawn move. Then the game is drawn. A move without a score or with a mate score breaks the run.
3. **Move limit.** The move just made was Black's move numbered `maxMoves`. Then the game is drawn.

Everything the rules need is in the moves the arbiter already keeps (with their analysis, and in the journal of a
running game, F06), so the checks are a pure function of the start position, the settings and the moves; a server
restart does not change their outcome.

### Ending the game

The game ends as every other game: `End` to both seats, `GameEnded` to spectators, the result into the standings.
An adjudicated result counts as a normal win or draw (not as a forfeit) for points, Sonneborn-Berger and the
direct encounter.

- `termination`: `adjudication` (protocol 0.9 or the next free minor version after F14; the protocol module's
  version follows). A client speaking an older minor version would not read the value, so the server sends it
  `normal` with the same reason instead; the server keeps `adjudication`.
- `reason`, fixed words first so that the web UI can tell the rules apart:
  - `draw rule: both engines within ±0.20 for 8 moves` (`, without captures or pawn moves` with `quietOnly`)
  - `win rule: black's engine at −6.00 or worse for 3 moves` (`, white's at +6.00 or better` with `bothAgree`)
  - `move limit: 200 moves`
- PGN: `[Termination "adjudication"]` and a comment before the result, `{Adjudicated: draw rule, both engines
  within ±0.20 for 8 moves}`.

### Web UI

- **Tournament form**: a section *Adjudication*, below the clock, with a switch per rule and its fields, and two
  buttons that fill all three: *Fishtest* (draw from move 34, 8 moves, ±0.20; win 3 moves, 6.00, one engine; no
  move limit) and *TCEC* (draw from move 35, 5 moves, ±0.15, quiet only; no win rule; no move limit). Scores are
  entered and shown in pawns (0.20), sent in centipawns. All rules are off in a new form; switching the win rule
  on by hand starts it with *both engines* (`bothAgree`), the Fishtest preset sets *one engine*. The section is the
  same for both variants of F14.
- **Tournament page**: the settings summary names the rules that are on, in one line each, such as
  *Draw rule: from move 34, 8 moves within ±0.20*.
- **Game page, info box**: one row per rule the game's tournament has on, for the position on screen (also when
  stepped back): *Draw rule 5/8*, *Win rule 2/3 (black)* when a side is on its way, *Move limit 61/200*,
  *Tablebases ≤5 pieces*, and always *50 moves 12/50*, also at 0
  (shown also without a tournament rule, since the rule of chess always applies). The browser computes it from the moves' scores and the tournament's rules with the same definitions; the cases in
  `server/src/test/resources/adjudication-cases.json` are run by the Java tests and by the frontend tests, so the
  two cannot drift apart. The rows depend only on the rules, never on the position, so the info box keeps its height
  while the game goes on (amended 2026-12-14, Peter: the single line wrapped to one or two lines as the counts changed,
  and everything below it jumped).
- **End sentences** (game page and follow dialogs):
  - *Drawn by adjudication: both engines saw the position within ±0.20 for 8 moves.*
  - *Black wins by adjudication: white's engine saw itself 6.00 or more behind for 3 moves.* With `bothAgree`:
    *Black wins by adjudication: both engines saw Black 6.00 or more ahead for 3 moves.*
  - *Drawn by adjudication: the game reached the move limit of 200 moves.*
- Colours: none new; the info box line uses the existing text tokens.

## Acceptance criteria

1. A tournament can be created with each rule on or off, and the settings come back as sent; values outside the
   table are refused with `invalid` naming the field; settings stored before F15 load and adjudicate nothing.
2. Draw rule: a game in which both engines score within ±withinCp for `draw.moves` moves each from move
   `fromMove` on ends drawn with termination `adjudication` and the draw-rule reason; one move outside the window,
   without a score, or with a mate score before the run is complete prevents it (arbiter tests with scripted
   engines).
3. Draw rule with `quietOnly`: a capture or pawn move inside the run prevents it; the same run without one ends the
   game.
4. Draw rule before `fromMove`: a run that ends before move `fromMove` does not end the game, and the game ends on
   the first move from `fromMove` on at which the run is complete.
5. Win rule one-sided: an engine that scores −atLeastCp or worse (or a mate against it) on `win.moves` moves in a
   row loses with termination `adjudication`, whatever its opponent scores.
6. Win rule with `bothAgree`: the same game ends only when the opponent's last `win.moves` moves also scored
   +atLeastCp or better; when the opponent disagrees, the game goes on.
7. Move limit: the game is drawn right after Black's move numbered `maxMoves`, also from a start position with a
   move number above 1, and not earlier.
8. The rules of chess come first: a move that mates, stalemates or repeats a third time ends the game by that rule,
   even if an adjudication rule holds at the same time.
9. A client speaking the new protocol version receives `End` with `adjudication`; one speaking an older minor
   version receives `normal` with the same reason, and its game ends normally on its side.
10. After a server restart, a replacement game starts every count from its own first move (F06 tests).
11. Standings count an adjudicated win as a win and an adjudicated draw as a draw, not as a forfeit.
12. PGN of an adjudicated game has `Termination "adjudication"` and the comment naming the rule.
13. The tournament form fills the presets *Fishtest* and *TCEC* as described, shows and takes scores in pawns, and
    the tournament page lists the rules that are on (frontend tests).
14. The game page shows the adjudication rows (with the 50-move counter, also at 0) for the position on screen, stepping back included, and the end
    sentences above; the shared cases in `adjudication-cases.json` pass in Java and in the frontend tests.
15. Chess960 (F14): a run of the draw rule with `quietOnly` that contains a castle (king onto its own rook) ends the
    game, and one that contains a real capture does not; the case is in `adjudication-cases.json`, so the Java and
    the frontend tests both check it.
16. `palette.test.ts` passes without a new colour; screenshots of the form, the info box line and an adjudicated
    end in `screenshots/`, light and dark.

## Decisions

- **The engines' own scores decide, at their `bestmove`** (ADR 0027): the score shown and written to PGN is the
  one the rules use, so anyone can check an adjudication from the PGN. No engine of the server's own judges.
- **Counted in each engine's moves, from the game's moves only**, as cutechess-cli and fastchess count; TCEC's
  "10 plies" is 5 moves here.
- **Mate against counts for the win rule, never for the draw rule.**
- **`adjudication` in the protocol, `normal` for older clients**: the PGN standard has the value; older clients
  would fail to read it, and the reason still says what happened.
- **Off by default, presets instead of defaults**: an existing habit (play to the end) does not change silently,
  and the two common sets of values are one click away.
- **Both engines must agree when the win rule is switched on by hand** (Peter, 2026-12-13): one engine's
  misjudgement alone cannot lose it a game; the Fishtest preset keeps Fishtest's one-sided rule.
- **TCEC preset with the Season 20 values** (Peter, 2026-12-13).
- **The 50-move counter in the info box** next to the adjudication counts, as TCEC's page shows it (Peter,
  2026-12-13).
- **Chess960 needs no rules of its own**: the scores and move numbers mean the same; only "capture" must come from
  the variant's rules, because a castle is written as the king taking its own rook.
- **The browser computes the live counts** from data it already has, checked against the server by shared cases,
  rather than a new field in every move event.

## Open questions

None. Peter followed the five recommendations on 2026-12-13: all rules off with two presets; the win
rule's `bothAgree` as the manual default; the TCEC Season 20 values; the info box line with the 50-move counter;
tablebases as F16 with a Java port of Fathom and local Syzygy tables.
