# F14: Chess960

- **Status:** draft, approved when this pull request is merged
- **Repositories:** server (the spec lives here), protocol (one optional field, castling letters in a FEN), client
  (sets `UCI_Chess960`, checks the new FEN form).
- **Builds on:** F04 (tournaments, start positions by round, capability checks, ADR 0012), F06 (replacement
  games from a position), F09 (engines per client), F10 (client web UI) and the game page of PR 39 (game info
  box with "Mode: Standard / FEN (view)" and the start position dialog).

## Goal

A tournament can be played in **Chess960** (Fischer random chess): the pieces of the back rank stand in one of
960 arrangements, the same for both sides, and castling follows the Chess960 rules. The owner chooses which
positions are played or lets the server draw them, every game with a position is played once with each colour
in a double round robin, only engines that support `UCI_Chess960` can enter, and spectators see the position's
number and its start position on the game page. Opening books matter less, so Chess960 is a good test of how
engines play rather than how well they are prepared.

## Scope

In:

- The tournament setting `variant` (`standard`, `chess960`) and Chess960 start positions: by number (0 to 959),
  as FENs, or drawn by the server.
- Chess960 rules on the server: move legality, castling, game end, SAN and PGN.
- In the protocol: the variant in `assign`, castling letters in a FEN, castling moves as "king takes rook".
- In the client: `UCI_Chess960` on for Chess960 games, the engine's castling moves passed on unchanged, the
  capability shown on the engines page of its web UI.
- The capability check: an engine without `UCI_Chess960` cannot enter a Chess960 tournament.
- The tournament form, the settings line, the rounds list, the game list and the game page.
- Replacement games (F06) of Chess960 games.

Not in:

- Single games outside a tournament (the F02 lobby) stay standard.
- Other variants (Crazyhouse, King of the Hill, Double Chess960 with different positions for White and Black).
  `variant` is an enum so that one can be added later, but nothing else is prepared.
- Changing the variant of a running tournament: like every setting, only before the start.
- Opening books or engine-side settings beyond `UCI_Chess960`.

## Behaviour

### Positions and their numbers

A Chess960 start position is named by its **number**, 0 to 959, in the standard numbering (Scharnagl, as used by
FIDE, lichess and the chessprogramming wiki): number 518 is the standard position `RNBQKBNR`. The server has one
function each way, number → back rank and FEN → number (empty for a FEN that is no Chess960 start position); the
web UI has the same for display. The start FEN of number n is `<rank 8>/pppppppp/8/8/8/8/PPPPPPPP/<rank 1> w
KQkq - 0 1`, with Black's rank the mirror of White's.

### The settings

| Setting | Values | Default |
|---|---|---|
| `variant` | `standard`, `chess960` | `standard` |
| `chess960Positions` | list of numbers 0 to 959, at most 100 | empty: drawn at the start |

`TournamentSettings` gains `variant` (enum `Variant`, JSON values as above) and `chess960Positions`. Settings
stored before F14 have neither and read as `standard`; the settings are JSON (V3), so they need no migration. A
clone copies both. Requests may send them; an unknown `variant` is a 400 for `variant`, a number outside 0 to
959 a 400 for `chess960Positions`. In a standard tournament `chess960Positions` must be empty (400).

`startFens` keeps its meaning in both variants. In a Chess960 tournament a FEN may carry Chess960 castling
rights (see "FEN" below) and must be a playable position under Chess960 rules; it may also be a later position,
for example to test a known middlegame. A Chess960 tournament takes either `chess960Positions` or `startFens`,
not both (400 for `startFens`); with neither, the positions are drawn.

### Positions by round

As in F04, a round has one start position for all its boards, and the two games of a pairing in a double round
robin are played back to back from the same position with colours swapped. So **in a double round robin every
position is played once with each colour by each pairing**, which is what makes a Chess960 result fair.

- **Given numbers or FENs:** round r uses entry `(r − 1) mod size`, as `startFens` does today.
- **Drawn:** when the tournament starts (when its pairings are created), the server draws one number per round
  with a `SecureRandom`, without repeating a number while there are rounds left, and without 518 (the standard
  position, which a Chess960 tournament is not meant for; it can still be listed by hand). The drawn FENs are
  stored in the pairings, which hold the start FEN already, so a restart (F06) keeps them and nothing new is
  stored. **A drawn position stays secret until its round's first game starts**: before that the API
  (`TournamentView` pairings) and the web UI show no start FEN and no number for the round, only "drawn"; the
  rounds list then shows "#345" from the round's start. So no entrant can prepare, for example by giving its
  engine a book for the coming positions, which is the point of Chess960. Positions the owner lists by number or
  FEN are part of the settings and visible like every setting.

A single round robin plays each position with one colour per pairing only. The form therefore preselects
**double round robin** when Chess960 is chosen (the owner can change it back), with the hint "Double round robin
plays every position with both colours."

### Capability

ADR 0012 gains one check: an engine may enter a Chess960 tournament only if it reports the `UCI_Chess960`
option (a `check`). `Capabilities.lack` returns "the engine has no UCI_Chess960 option" otherwise; the check runs
where the MultiPV and Ponder checks run (entering, and again when a client connects), with the same consequences.
`EngineView` gains `chess960` (boolean) so that the form and the slot pickers can grey out engines that cannot
play it.

A client that speaks a protocol older than 0.8 cannot play Chess960 (it would not set `UCI_Chess960`), even if its
engine has the option: its engines count as lacking it, with the reason "the client is too old for Chess960
(protocol 0.8 needed)".

### Protocol 0.8

A minor version: an older peer ignores the additions. The protocol module becomes 0.8.0.

- **`assign.variant`**: `"chess960"`, or `null` for standard. Nothing else in the message set changes.
- **FEN**: in a Chess960 game the castling field is **X-FEN**: `K`/`Q`/`k`/`q` for the outermost rook on that
  side, a file letter (`A`–`H` for White, `a`–`h` for Black) for a castling rook that is not the outermost one.
  A start position always uses `KQkq`, because each side has exactly two rooks there. `Notation.isFen` gains a
  variant parameter: Chess960 accepts the file letters, standard does not (unchanged).
- **Castling moves** in a Chess960 game are written as the **king moving onto its own rook**, in every message
  that carries moves (`go.moves`, `bestMove.move` and `ponder`, `info` lines): White castling with king b1 and
  rook a1 is `b1a1`. This is how UCI writes castling when `UCI_Chess960` is on, and it is unambiguous where
  "king to its destination" is not (king b1, rook a1: the long castle ends on c1, which is also a plain king
  move). Standard games keep `e1g1`.

ADR 0025 records the variant field, X-FEN and the castling notation.

### Client

- For an `assign` with `variant` `chess960`, the client checks that the engine has `UCI_Chess960` and otherwise
  answers with `end` (like a missing MultiPV), sets `UCI_Chess960` to `true` and sends `position fen <fen> moves
  ...`, never `startpos`. For a standard assign it sets `UCI_Chess960` to `false` when the engine has the option,
  because an engine process may play a Chess960 game and a standard game one after the other (F09).
- `UCI_Chess960` is handled exactly like `MultiPV`, `Ponder` and `UCI_ShowWDL` today, nothing of its own: it joins
  `EngineOptions.SET_BY_THE_TOURNAMENT`, so the web UI shows it as set by the tournament and refuses to save it,
  and `Games.options` sets it from the assign whenever the engine has it, replacing a value in the configuration.
- The client checks the FEN with the variant's `Notation.isFen` and moves with `Notation.isUciMove` (unchanged:
  king-takes-rook has the same form). The engine's moves are passed to the server unchanged.
- The engines page of the client's web UI shows "Chess960" among an engine's capabilities when it has the
  option.

### Server

- **Rules.** `GameSetup` and `GameHeader` gain `variant`. The arbiter loads the start position with the
  variant's rules: castling as in Chess960 (king and rook end on g1/f1 or c1/d1, every square between king and its
  destination and rook and its destination empty except for the two pieces, the king not in check and not
  passing an attacked square), castling rights from X-FEN, and the castling move received as king-takes-rook.
  Everything else (check, mate, stalemate, 50 moves, repetition, insufficient material, the clocks) is as today.
  Analysis lines (`PvLines`) and SAN use the same rules; castling is `O-O` and `O-O-O` in SAN.
- **chesslib.** chesslib 1.3.7 has a `CHESS960` variation type, but its FEN reader knows only `KQkq` with the
  rooks on a and h, the castling squares must be set by hand, and it writes a castle as the king's destination
  square, which is ambiguous in Chess960 (checked on 2026-12-13: with king d1 and rook b1, `d1c1` appears twice
  in the legal moves, once as a king move and once as castling). The build therefore starts with a small rules
  layer `Chess960Board` over chesslib that owns castling (generating, checking and playing castles, the castling
  rights, X-FEN in and out) and leaves every other move to chesslib. It is proven first, before anything else is
  built, with the published Chess960 perft numbers (chessprogramming wiki, "Chess960 Perft Results", at least ten
  positions to depth 4) and with the positions where a castle and a king move share a destination. If the layer
  cannot be made to pass them, the builder stops and asks Peter (see open question 1).
- **Replacement games (F06)** start from the position the interrupted game reached, written as X-FEN with the
  castling rights that are left, and carry the variant.
- **Storage.** The games and running games tables gain a `variant` column, `standard` by default, in one Flyway
  migration; games stored before read as standard.
- **PGN.** A Chess960 game has `[Variant "Chess960"]`, `[SetUp "1"]` and `[FEN "..."]` (X-FEN) and its moves
  in SAN with `O-O`/`O-O-O`, as lichess and the common GUIs read it.
- **API and events.** `GameView.header.variant`, `GameSummary.variant` (game list) and the tournament's
  `settings.variant` and `settings.chess960Positions`; the pairings in `TournamentView` carry their start FEN
  already. No new event.

### Web UI

- **Tournament form.** A select "Variant: Standard / Chess960" next to the format. With Chess960 the start
  positions field becomes "Chess960 positions" with the hint "Numbers 0–959, separated by commas or one per line;
  or one FEN per line; empty: one drawn per round at the start", and the format switches to double round robin
  once (see above). Engines without `UCI_Chess960` are greyed out in the slot pickers with the reason as a
  tooltip.
- **Settings line and tournament list.** "Chess960" after the format; "positions drawn at the start", "positions
  12, 345, 700" or "3 start positions" as today.
- **Rounds list.** Each round heading of a Chess960 tournament names its position, "Round 3 · #345", and the
  number opens the same start position dialog as the game page.
- **Game list.** A small "960" badge next to a Chess960 game.
- **Game page (game info box of PR 39).** "Mode" reads "Chess960 #345 (view)" for a Chess960 game from a start
  position and "Chess960, FEN (view)" for one from another position (for example a replacement game); "(view)"
  opens the existing start position dialog, whose title then reads "Chess960 #345". Standard games are
  unchanged ("Standard" or "FEN (view)").
- **Board and moves.** chessops plays the moves in Chess960 mode (`Chess.fromSetup` with the castling rights from
  the X-FEN; chessops writes castles as king-takes-rook already, so the moves from the server need no
  conversion). The last move highlight of a castle marks the king's square and the rook's square; the move list
  shows `O-O`/`O-O-O`. An arrow for a castling move in an engine's line points from the king to the rook, as
  lichess draws it, because the king's destination can be its own square.

## Acceptance criteria

1. A tournament created without `variant` is `standard`; one with `chess960` keeps it; an unknown variant is a 400
   for `variant`; a number outside 0–959 is a 400 for `chess960Positions`; `chess960Positions` in a standard
   tournament and both `chess960Positions` and `startFens` in a Chess960 one are a 400; settings stored before
   F14 read as `standard`. A clone copies the variant and the positions.
2. The number functions: 518 ↔ `RNBQKBNR`, 0 ↔ `BBQNNRKR`, 959 ↔ `RKRNNQBB`, and every number 0–959 maps to a
   back rank that maps back to it, with bishops on opposite colours and the king between the rooks; a FEN that is
   no Chess960 start position has no number.
3. Drawn positions: a Chess960 tournament with 7 rounds and no positions gets 7 different numbers, none of them
   518, stored in its pairings; the API shows a round's start FEN only once a game of that round has started; the two games of each pairing in a double round robin have the same start FEN;
   after a server restart the pairings keep their positions.
4. Given positions: with `chess960Positions` [12, 345] round 1 uses #12, round 2 #345, round 3 #12.
5. The rules layer passes the Chess960 perft numbers of at least ten published positions to depth 4, and the
   standard perft of the start position and Kiwipete is unchanged.
6. A Chess960 game in which both sides castle, one of them with the king on its destination square already
   (king g1, rook h1, short castle `g1h1`) and one where castling and a king move share a destination (king b1,
   rook a1 long castle `b1a1` versus the king move `b1c1`), is played to the end by two fake engines; the arbiter
   accepts the castles, refuses a castle through an attacked square, and the PGN has `Variant`, `SetUp`, `FEN` and
   `O-O`/`O-O-O`. The PGN is read back by a PGN parser (chesslib's or a test with lichess's format) to the same
   final position.
7. An engine without `UCI_Chess960`, or on a client speaking protocol 0.7, cannot enter a Chess960 tournament,
   with the reasons above; an entered engine whose client reconnects without the option is withdrawn as for
   MultiPV (ADR 0012).
8. Client: for a Chess960 assign it sends `setoption name UCI_Chess960 value true` and `position fen ...`; for the
   next standard assign to the same engine process `UCI_Chess960 value false`; for a Chess960 assign to an engine
   without the option it answers `end`; a `UCI_Chess960` value in the configuration is replaced by the assign's, as
   for `MultiPV`, and the web UI refuses to save it; the engines page shows the capability.
9. `Notation.isFen` accepts `KQkq`, `-` and file letters such as `HAha` or `Bb` only for Chess960 and refuses
   them for standard; `MessageJsonTests` read an `assign` with and without `variant`.
10. A Chess960 game interrupted by a server restart (F06) continues as a replacement game from its position with
    the right castling rights in X-FEN and the variant `chess960`.
11. The game page shows "Mode: Chess960 #345 (view)", the dialog titled "Chess960 #345", castles as `O-O` in the
    move list and a king-to-rook arrow; the rounds list shows "#345" per round and the game list the "960" badge.
    Checked with frontend tests (number from FEN, chessops replay of a Chess960 game with both castles) and with
    screenshots of a Chess960 tournament of two Stockfish engines in light, dark and phone width in
    `verification.md`.
12. A standard tournament behaves as before F14: the existing tests pass unchanged.

## Decisions

- **Variant per tournament, not per game.** Every game of a tournament is played under the same rules, like
  MultiPV and Ponder (ADR 0012).
- **One position per round, both colours by the double round robin.** It needs no new pairing logic: F04 already
  gives a round one start FEN and plays a pairing's two games back to back with colours swapped.
- **Positions drawn at the start, stored in the pairings, revealed round by round.** Nothing new to store;
  restarts keep them; nobody sees a round's position before the round starts. This is how human Chess960 events
  do it too: everyone in a round plays the same position, announced only shortly before the round.
- **King takes rook on the wire, X-FEN in FENs and PGN** (ADR 0025): unambiguous, it is UCI's own form with
  `UCI_Chess960`, and both chessops and the engines speak it, so only the server's rules layer and nothing on the
  way needs to convert.
- **A rules layer over chesslib** rather than another library: chesslib stays for everything but castling (ADR
  0007), the layer is small and proven by perft. ADR 0025 records it; if it fails, a library change is a new
  decision.

## Open questions

Answered by Peter before the spec is approved; empty when approved.

1. **Chess rules for Chess960.** chesslib cannot play Chess960 castling unambiguously. Options: (a) a small own
   rules layer for castling over chesslib, proven by perft; (b) fork and fix chesslib; (c) a different Java
   library. **Recommendation: (a)**, as written above: castling is a few dozen lines, everything else stays on the
   library that is proven in our games, and perft tells quickly whether it is right. If it fails, stop and ask.
2. **Positions drawn per round or per pairing?** Per round (all boards of a round play the same position) or
   each pairing its own position. **Recommendation: per round**: results of a round are comparable, it is what
   F04 does already, and with many rounds the positions vary enough.
3. **Exclude the standard position #518 from the draw?** **Recommendation: yes**, a Chess960 tournament is played
   to get away from it; it can still be listed by hand.
4. **Double round robin as the default for Chess960?** **Recommendation: preselect it in the form** (the owner
   can change it back), because only then is every position played with both colours. The API default stays
   round robin, as for standard, so that the API does not depend on the variant.
5. **X-FEN or Shredder-FEN** (`HAha`) for the castling rights? **Recommendation: X-FEN**: it is `KQkq` for every
   start position, which every engine with `UCI_Chess960` reads, and it is what PGN files of Chess960 games
   usually carry; Shredder-FEN would only matter for mid-game positions with a promoted rook, which X-FEN covers
   with a file letter.
6. **Arrows for a castle in an engine's line:** king to rook (as lichess) or king to its destination square?
   **Recommendation: king to rook**, because in Chess960 the king's destination can be its own square, and then
   no arrow would be drawn.
