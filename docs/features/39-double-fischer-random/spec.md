# F39: Double Fischer Random

- **Status:** approved
- **Repositories:** server only (the spec lives here). The protocol and the client do not change: a DFRC game is a
  Chess960 game whose start FEN has different back ranks, and the client already sends such FENs to engines with
  `UCI_Chess960` and Shredder-FEN castling rights (F14).
- **Builds on:** F14 (Chess960: variant, positions by number, drawn positions kept secret, castling layer, ADR 0026),
  F17 (position numbers across cycles), F18 (rankings per variant), F19 (books and positions per encounter).

## Goal

In Chess960 both sides have the same back rank. In **Double Fischer Random Chess** (DFRC) White and Black each get
one of the 960 arrangements, drawn independently: 960 × 960 = 921 600 start positions, nearly all of them
asymmetric, so that no engine has seen the opening before and the two sides start with different plans. TCEC has
played DFRC events since 2020. Afterwards a Chess960 tournament can play DFRC positions: listed by their two numbers,
given as FENs, or drawn at the start and kept secret like F14's.

## Scope

In:

- A **DFRC position** named by two Chess960 numbers, White's and Black's: "DFRC 518/312".
- Tournament settings: DFRC positions by number pairs, and drawing DFRC positions at the start.
- Server rules: F14's castling layer for different rook and king files per side (tests prove it), FEN → number pair.
- Game page, game list, mini boards and PGN show the DFRC position.
- Rankings: DFRC games rank under Chess960.

Not in:

- **The tournament form.** It will be designed again as a whole once the specs of the open tournament settings stand
  (Peter, 2026-12-14). Here only the settings, API and behaviour.
- A new protocol `variant`: the rules are Chess960's, and every engine with `UCI_Chess960` that reads Shredder-FEN
  plays DFRC (see "Engines"). A new variant value would refuse older clients for nothing.
- Other variants (Crazyhouse and so on).

## Behaviour

### Positions and numbers

A DFRC position is White's back rank from Chess960 number w and Black's from number b (F14's Scharnagl numbering,
0 to 959), pawns on their home ranks, White to move, castling rights for all four rooks. Its FEN has X-FEN rights
`KQkq` (unambiguous, since each side has exactly two rooks at the start); the client sends Shredder-FEN as for every
Chess960 game. Example, w = 518 (standard) and b = 0:

`bbqnnrkr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1`

w = b is an ordinary Chess960 position; DFRC includes those 960 too.

`Chess960` gains `dfrcStartFen(white, black)` and `dfrcNumbers(fen)` (empty for a FEN that is no DFRC start
position, the reverse of the first), next to F14's `startFen` and `number`.

### Settings

In a tournament with `variant` `chess960`:

| Setting | Values | Default |
|---|---|---|
| `dfrcPositions` | list of `{white, black}`, each 0 to 959, at most 100 | empty |
| `chess960Draw` | `chess960`, `dfrc` | `chess960` |

- `dfrcPositions` takes the place of F14's `chess960Positions`: the positions in turn by position number (F17). A
  tournament takes one of `chess960Positions`, `dfrcPositions`, `startFens`, or a book (F19); two of them give a 400
  naming the second.
- `chess960Draw` applies when the positions are drawn at the start (F14: none of the above given). `chess960` draws as
  today. `dfrc` draws White's and Black's numbers independently and uniformly, without repeating a pair while
  unused pairs are left, and leaves out the symmetric pairs (w = b), so that every drawn position is truly DFRC
  (open question 1). Drawn DFRC positions stay secret until the first game with their position number starts, as in
  F14.
- Both are refused in a standard tournament (400). Settings stored before F39 have neither and read as F14 did.

`startFens` and books (F19) may already hold DFRC positions, since they are Chess960 FENs; nothing changes for them
except that their number pair is shown when the FEN is a DFRC start position.

### Colours

Asymmetric positions are not equal for both sides. F14's rule makes a double round robin play every position with
both colours, and F17's cycle pairs do the same for single games; both apply unchanged, so every pairing plays each
DFRC position once as White and once as Black. With 1 game per encounter and 1 cycle a hint in the settings line says
"DFRC positions are played with one colour only" (no form design, the line exists).

### Rules

F14's castling layer keeps the castling rooks as squares per side and the king's square per side, so it covers DFRC
already by its construction. This feature proves it: perft to depth 4 for at least 12 DFRC positions, among them
positions with the kings on different files (w = 0, b = 959), a king on b and a rook on a for one side only, and the
standard arrangement against a Chess960 one, checked against Stockfish's perft for the same FENs (values written into
the test). A failure is a bug in the layer, fixed there; if it cannot be fixed without changing F14's design, stop
and ask.

SAN and PGN as in F14: `O-O` and `O-O-O` per side's own rook.

### Display

- Game page, game list and mini boards: "DFRC 518/312" where F14 shows "Chess960 #518"; a FEN that is neither shows
  "Chess960" as today.
- PGN: `[Variant "Chess960"]`, `[SetUp "1"]`, `[FEN "…"]` as in F14, plus `[DFRC "518/312"]` for drawn and listed
  positions (open question 2).
- Settings line: "Chess960 · DFRC drawn" or "Chess960 · 8 DFRC positions".
- Game API: `GameView.chess960` (F14) gains `dfrc: {white, black}` when the start position is one.

### Engines

No new capability check: an engine with `UCI_Chess960` may enter, as in F14. Engines that support Chess960 through
Shredder-FEN play DFRC, as the engines of TCEC's DFRC events (Stockfish, Lc0 among them) do. An engine that
mishandles asymmetric castling makes an illegal move and loses by F02's rule, as with any bug; known cases go into
`bestnode-engine-quirks` notes, not into code.

### Rankings and auto-join

- DFRC games count in the Chess960 ranking (F18 part 2), because the variant is Chess960 (open question 3).
- Auto-join (F21): an engine whose criteria include `chess960` joins DFRC tournaments too; no new criterion
  (open question 3).

## Acceptance criteria

1. Numbers: `dfrcStartFen(w, b)` and `dfrcNumbers` are inverse for all 921 600 pairs (one fast test over all),
   `dfrcStartFen(n, n)` equals F14's `startFen(n)`; a FEN that is a later position gives empty.
2. Settings: `dfrcPositions` with a number outside 0 to 959, more than 100 entries, together with
   `chess960Positions`, `startFens` or a book, or in a standard tournament is refused with 400 naming the field;
   `chess960Draw` `dfrc` in a standard tournament likewise; stored settings without the fields read as before.
3. Draw: 1 000 drawn DFRC positions contain no symmetric pair and no repeated pair; positions are secret until the
   first game with their position number starts (API test as in F14).
4. Rules: perft to depth 4 matches the recorded values for the 12 or more DFRC positions; castling with kings on
   different files is legal for each side by its own rook squares; SAN writes `O-O`/`O-O-O` correctly.
5. Colours: in a round robin with 2 games per encounter every pairing plays each DFRC position with both colours;
   with 1 game and 2 cycles likewise.
6. Display: game page, list, mini board and PGN show "DFRC w/b"; a Chess960 start position still shows
   "Chess960 #n". Screenshots in light and dark in `verification.md`.
7. By hand: a tournament of two engines with `UCI_Chess960` (Stockfish and one more), `chess960Draw` `dfrc`, 2 games
   per encounter, 4 rounds, played to the end without illegal moves; described in `verification.md`.
8. `./gradlew build` is green in CI, ArchUnit rules unchanged or added to, no test disabled.

## Decisions

- **DFRC is a kind of Chess960 position, not a variant** in the protocol: the rules and the engine option are the
  same, so older clients play it, and no capability is added.
- **Named by two Chess960 numbers** instead of one number 0 to 921 599: "518/312" says which arrangement each side
  has, a single number says nothing.
- **Drawn DFRC leaves out the symmetric positions**, because those are plain Chess960, which the owner can choose as
  such.

## Open questions

Peter answered them on 2026-12-15: every recommendation below is taken, and the build follows it.

1. **Symmetric positions in a DFRC draw.** Recommendation: left out. Alternative: draw from all 921 600, which
   includes a symmetric one about once in 960 games.
2. **PGN tag.** Recommendation: an extra `[DFRC "518/312"]` tag; tools that do not know it ignore it, the FEN stays the
   authority. Alternative: no extra tag, the number only on the web page.
3. **Rankings and auto-join.** Recommendation: DFRC counts as Chess960 in the rankings and in auto-join. Alternative:
   a ranking of its own and an auto-join value `dfrc`, which needs a protocol change for the criterion.
