# F19: Opening books

- **Status:** built (see `verification.md`)
- **Repositories:** server only (the spec lives here). The protocol and the client do not change: book moves reach
  the engines as moves of the game, in `go.moves`, as every move does today.
- **Builds on:** F04 (tournaments, a start position per round, a double round robin pairing's two games back to
  back with colours swapped), F05 (accounts, owners), F06 (replacement games), F11 (rounds in both round modes),
  F13 (the admin), F14 (Chess960: variants, X-FEN, positions drawn at the start and kept secret until their round),
  F15 (adjudication) and the game page of PR 39 (game info box, start position dialog). Fits the gauntlet and
  cycles feature specified in parallel (F17 there, its "position number" p), whichever is built first.

## Goal

A tournament can be played from an **opening suite** instead of the start position, as engine testing does with
cutechess-cli, fastchess, Fishtest and TCEC. A user uploads a book once, as an **EPD** file (one position per
line) or a **PGN** file (one opening line per game), and picks it in the tournament form: the openings are taken
**in order or at random**, a PGN line can be **cut to a number of plies**, every round plays one opening on all
its boards, and in a double round robin **each pairing plays it once with each colour**. Results then say how
engines play from varied, balanced positions rather than how they play the same opening over and over, and the
game page shows which opening a game came from.

## Scope

In:

- A user's **book library**: upload (EPD, PGN; plain or as `.gz`/`.zip` with one file), validation with a report,
  rename, preview, delete. The admin can **share** a book with every user (for example the common suites).
- The tournament setting `openings`: which book, order (in order from a given line, or random), and for PGN lines
  a ply limit.
- Standard and Chess960 books (F14): a book has a variant and a tournament offers only books of its own.
- Book moves played by the server at the start of the game, without clocks, sent to the engines as moves of the
  game; marked as book moves in the API, the game page and the PGN.
- The opening's line and name on the game page, the rounds list and in the PGN; revealed per round as in F14.
- Replacement games (F06) and adjudication (F15) with book moves.
- The tournament setting `positionsPer` (`round`, `encounter`): one start position per round, as today, or one per
  encounter (the games of one pairing). It applies to every source of start positions: `startFens`, Chess960
  positions given or drawn (F14) and books.

Not in:

- **Tree books** (Polyglot `.bin`, ABK, CTG), where each move is drawn by weight from a tree: they are for playing
  engines without their own book, not for test suites, and need a second kind of selection. A later feature if
  wanted.
- **Engine-side books**: an engine's own `OwnBook`/`BookFile` options stay the user's business on the client, as
  every option does (F10).
- Single games outside a tournament (the F02 lobby) keep the start position.
- Bundled suites in the image: books are uploaded; the admin shares the ones every user should have (licences of
  the public suites differ and are not checked here).
- Changing a tournament's book after the start, like every setting.

## Behaviour

### Books

A **book** belongs to the user who uploaded it. It has a name (1 to 80 characters), a format (`epd` or `pgn`), a
variant (`standard` or `chess960`, chosen at upload, default `standard`), its openings numbered from 1 in file
order, the number of lines skipped and when it was uploaded. A book's openings never change after the upload; a
corrected file is a new upload.

An **opening** is a start FEN, a list of moves from it in UCI notation (empty for an EPD line) and an optional
name.

- **EPD:** a line is the four FEN fields (placement, side, castling, en passant), then optional opcodes. `hmvc` and
  `fmvn` give the half-move clock and the move number (otherwise 0 and 1); `id`, or `c0` when there is no `id`,
  gives the name, unquoted. Other opcodes (`bm`, `am`, `ce`, ...) are ignored. Empty lines and lines starting with
  `#` are skipped silently. Chess960 books take X-FEN (F14).
- **PGN:** each game is one opening. The start is its `[FEN]` tag or the start position; the moves are the main
  line in SAN, read with the variant's rules (castling `O-O`/`O-O-O` in Chess960); comments, NAGs, variations,
  move numbers and the result are ignored. The name is `[Opening]` and `[Variation]` joined with ", ", else `[ECO]`,
  else none. A `[Variant "Chess960"]` game in a standard book, or the reverse, is a skipped line.

**Validation.** Each opening must reach a position that is playable under the book's variant (one king each, the
side not to move not in check, at least one legal move: `TournamentSettings.playable` today, with the variant of
F14), and every PGN move must be legal. A line that fails is **skipped**; the upload answers with the number of
openings, the number skipped and the first 20 problems with their line numbers ("line 1234: illegal move Nf6 at
ply 7"). An upload with no valid opening is refused (400). Duplicate openings are kept: suites sometimes repeat a
line on purpose, and the order is the owner's.

**Limits** (`BookProperties`, configuration `bestnode.books.*`): at most `max-upload-bytes` uncompressed (default
256 MB), `max-openings` per book (default 4 000 000) and `max-books` per user (default 50); over a limit the
upload is refused (400) with the limit in the message. The defaults fit the largest public suite we know,
Stockfish's `UHO_Lichess_4852_v1.epd` (175 MB, 2 632 036 positions), with room to spare (amended 2026-12-14, see
the end).

**Upload on the reactive path.** The multipart body is read as a `Flux<DataBuffer>`, split into lines (EPD) or
games (PGN) and stored in batches, without holding the file in memory. A `.gz` or `.zip` is first written to a
temporary file with `DataBufferUtils.write` (non-blocking); unpacking and reading it use `java.util.zip` streams,
which block, so that part runs through `BlockingEdge.blocking`, the existing `@SchedulerWrapper` with virtual
threads (ADR 0003), and the temporary file is deleted afterwards, also on error or cancel.

**Storage.** `opening_book` holds a book (id, owner, name, format, variant, shared, openings, skipped, uploaded
at). Its openings are stored in **chunks** of 1 000 consecutive openings: `book_chunk` (book id, number of the
chunk's first opening, and three arrays of the same length: start FENs, moves as space-separated UCI, names),
keyed by book and first number. Postgres compresses each chunk's arrays (TOAST), so a book takes about a fifth of
the space of one row per opening, and an upload writes a statement per 1 000 openings. The server still reads
single openings by number without loading a book: it reads only the chunks that hold the numbers and unnests
them in the query. (Amended 2026-12-14; F19 was built with one row per opening in `book_opening`, see the end.)

**Who sees a book.** Its owner and the admin. A **shared** book (set by the admin) is listed for every signed-in
user to choose in a tournament, with its name, size and variant, but its lines stay visible only to the owner and
the admin, so that nobody can prepare against a book they are about to play.

**Deleting** a book is refused (409, naming the tournaments) while a tournament that has not started yet uses it.
A started tournament has its openings in its pairings already (below), so its games, PGN and replacement games
do not need the book any more.

### API

| Request | What it does |
|---|---|
| `GET /api/books` | the books the signed-in user may choose: their own and the shared ones, as `BookView` |
| `POST /api/books` (multipart: `file`, `name`, `variant`) | uploads; answers `201` with `BookView` and `problems` |
| `GET /api/books/{id}/openings?from=1&limit=50` | owner and admin: openings with number, FEN, moves (UCI and SAN), name |
| `PATCH /api/books/{id}` (`name`; `shared` admin only) | renames, shares or unshares |
| `DELETE /api/books/{id}` | owner and admin; 409 while an unstarted tournament uses it |

`BookView`: `id`, `name`, `format`, `variant`, `openings`, `skipped`, `owner`, `shared`, `uploadedAt`, `mine`,
and `usedBy` (the tournaments that have not started yet and use it; only for owner and admin).

### The tournament setting

```json
"openings": { "book": "<book id>", "order": "random", "start": 1, "plies": 16 }
```

| Field | Meaning | Values | Default |
|---|---|---|---|
| `book` | the book | a book the owner may choose (own or shared) | none: no book |
| `order` | how openings are taken | `sequential`, `random` | `sequential` |
| `start` | the first opening in order | 1 to the book's size; only `sequential` | 1 |
| `plies` | at most this many moves of a PGN line are played | 1 to 100, or none for the whole line | none |

`TournamentSettings` gains `openings` (record `Openings`); settings stored before F19 have none and read as "no
book" (JSON settings, no migration). A clone copies it. Problems are a 400 for `openings` (or `openings.start`,
`openings.plies`): a book that does not exist or that the owner may not choose, a book of the other variant, a
`start` beyond the book, `start` with `random`.

A tournament has **one source of start positions**: `startFens`, `chess960Positions` (F14) or `openings`, at most
one of them (400 for the second). With none, a standard tournament plays from the start position and a Chess960
tournament draws its positions (F14), as today.

### Positions per round or per encounter

Every source of start positions, `startFens`, Chess960 positions (F14) and books, assigns its positions by a
**position number** p. The new setting `positionsPer` says what p counts:

| `positionsPer` | p counts | Used by | Default |
|---|---|---|---|
| `round` | rounds: all boards of a round start from the same position | TCEC; BestNode today | yes |
| `encounter` | encounters: each pairing gets its own position | cutechess-cli, fastchess, Fishtest | no |

An **encounter** is one meeting of two entries in a cycle: 1 game, or 2 played back to back from the same position
with colours swapped (a double round robin pairing today). Both games of an encounter always share the position.

- **`round`:** p is the round, as today. Every engine meets the same positions, so the crosstable compares like
  with like; a tournament of n engines uses n − 1 positions per cycle.
- **`encounter`:** the encounters are numbered in playing order (by round, then board), skipping byes, and p is that
  number. A tournament of n engines uses n(n − 1)/2 positions per cycle, which gives far more variety: the usual
  choice for testing and for Elo estimates (F18), where many different positions matter more than every engine
  meeting the same ones.
- **Cycles** (the gauntlet and cycles feature specified in parallel, F17): with 1 game per encounter, cycles are
  taken in pairs and the second cycle of a pair replays the first's positions with colours swapped, so both rules
  above number the first cycle of a pair and the second reuses its p. Whichever of the two features is built second
  applies the other's rule.

`TournamentSettings` gains `positionsPer` (enum `PositionsPer`); settings stored before F19 read as `round`, a clone
copies it, an unknown value is a 400 for `positionsPer`. Without any source of positions (a standard tournament from
the start position) the setting has no effect; the form shows it only when a source is chosen.

What changes for the existing sources with `encounter`:

- **`startFens`:** encounter p uses `startFens[(p − 1) mod size]`.
- **Chess960 positions given by number:** likewise `chess960Positions[(p − 1) mod size]`.
- **Chess960 positions drawn (F14):** one number is drawn per p instead of per round, with the same rules (no
  repeats while numbers are left, no 518).
- **Secrecy (F14) per encounter:** a drawn Chess960 position or a book opening is revealed when the first game of
  its encounter starts, not of its round.

### Openings from a book

Each position number p gets one opening of the book:

- **`sequential`:** p uses opening `start + (p − 1)`, wrapping around after the book's last opening.
- **`random`:** when the tournament starts (when its pairings are created), the server draws one opening per
  position number with a `SecureRandom`, without repeating an opening while the book has unused ones (with more
  position numbers than openings, every opening is used before any repeats).

With `positionsPer` `round` all boards of a round play the same opening; with `encounter` each pairing plays its
own. Either way, in a double round robin both games of an encounter play it once with each colour.

The chosen opening is **stored in the pairing** at the start: its start FEN (the pairing's `startFen` today), its
book moves already cut to `plies`, its name and its number in the book. One Flyway migration adds the moves, name
and number to the pairings table. A server restart (F06) keeps them; deleting or changing a book cannot change a
started tournament.

**Secret until it is played**, as F14's drawn positions: before the first game with its position number starts
(of its round, or of its encounter with `encounter`), the API (`TournamentView` pairings) and the web UI show
neither the start FEN, the moves, nor the name or number, only "book"; from then on they are shown. This holds for both orders: a sequential order is
predictable from the settings, but the book's lines are not visible to entrants (see "Who sees a book"). The owner
and the admin see the book and can work it out; they set the tournament up.

A single round robin plays each opening with one colour per pairing only. The form therefore preselects **double
round robin** (with the gauntlet feature: 2 games per encounter) when a book is chosen, with the hint "Two games per
pairing play every opening with both colours." The API default stays as it is (as in F14).

### Book moves in the game

- `GameSetup` and `GameHeader` gain `opening`: `{ "name": ..., "book": <book name>, "number": 1234, "moves": [...] }`
  or none. The start FEN stays the opening's start FEN.
- When the game starts, before the first `go`, the arbiter **plays the book moves** in order: each is checked like
  any move, stored as a `PlayedMove` with `book: true`, no analysis, `chargedMs` 0 and the clocks unchanged, and
  sent to spectators as `MoveMade` events. A book move that is illegal (it cannot be, after validation, but the
  check stays) ends nothing: the game starts from the last legal position and the server logs a warning.
- A book line that already **ends the game** (mate, stalemate, a draw by rule) cannot happen, because validation
  requires a playable position after the last move.
- The engines then play on from there. Each `go` carries every move since the start FEN, book moves included, so
  the client sends `position fen <start> moves <book moves> <game moves>` (or `startpos moves ...`) exactly as
  today and the engine sees the history (repetitions, the 50-move counter). **The protocol does not change.**
- **Clocks** start with the first engine move; book moves take no time.
- **Adjudication (F15).** Move numbers, `draw.fromMove` and `maxMoves` count from the start FEN, book moves
  included, as cutechess-cli and TCEC count them. Book moves carry no score, so the draw and win rules count only
  engine moves; a run starts after the book.
- **Replacement games (F06)** start from the position the interrupted game reached, which is after the book; their
  header keeps the `opening`, with the moves of the book that were played before.

### PGN

A game from a book has its start position as today (`[SetUp]` and `[FEN]` when it is not the start position;
`[Variant "Chess960"]` from F14), `[Opening "..."]` when the opening has a name, and each book move followed by the
comment `{book}`, as cutechess-cli writes it, without `[%clk]` and `[%eval]`.

### API and events

- `GameView.header.opening` and the `book` flag on each move of `GameView` and of `MoveMade`; `GameSummary.opening`
  (the name) for the game list.
- `TournamentView.settings.openings` with the book's name; the pairings carry `opening` (name, number, moves) once
  their round has started.
- No new event.

### Web UI

- **Opening books page** (user menu "Opening books"): the list of the user's books and the shared ones, with
  name, format, variant, number of openings, skipped lines, uploaded, "shared" badge, used by. Upload with a file
  picker (`.epd`, `.pgn`, `.gz`, `.zip`), a name (the file name by default) and "Chess960 book". After the upload
  a report: "12 345 openings, 3 lines skipped", with the problems in a list. Rename, delete (with the 409 message)
  and, for the admin, "Share with all users".
- **Book preview**: the openings in pages of 50, with number, name and the moves in SAN (or the FEN for an EPD
  line); a row opens the existing start position dialog for the position after the book moves.
- **Tournament form**: the start positions field becomes a choice "Start position / FENs / Chess960 positions
  (Chess960 only) / Opening book". With "Opening book": a select of the books of the tournament's variant (own
  first, then shared), "In order from line [1]" or "Random", and "At most [ ] plies of each line" (for a PGN
  book). Choosing a book switches the format to double round robin once.
- **Settings line and tournament list**: "Book: UHO 2024 (random, 16 plies)".
- **Rounds list**: with `round`, each round heading names its opening once it has started, "Round 3 · Sicilian,
  Najdorf (line 1234)", or "Round 3 · book" before; with `encounter`, each pairing row names its own once played,
  and Chess960 numbers ("#345") move from the round heading to the pairing rows the same way. The line opens the
  start position dialog.
- **Tournament form**, for every source of positions: "Positions: per round (all boards the same) / per pairing",
  default per round.
- **Game page (game info box of PR 39)**: a line "Opening: Sicilian, Najdorf · UHO 2024 #1234" (without a name:
  "UHO 2024 #1234"); "(view)" opens the start position dialog for the position after the book.
- **Move list and graph**: book moves stand in the move list in the muted named colour of the palette (no new
  colour), with no time and no score; the score graph starts at the first engine move; stepping back through the
  game steps through book moves too.

## Acceptance criteria

1. Upload EPD: a file with 5 valid lines, one with `id "Name"`, one with `hmvc 3; fmvn 12;`, one illegal
   position, an empty line and a `#` line gives a book of 5 openings, 1 skipped with its line number, the name and
   the move counters read; an upload with no valid line is a 400.
2. Upload PGN: a file of 3 games, one with `[FEN]`, one with `[Opening]` and `[Variation]`, one with comments,
   NAGs and a variation, and one with an illegal move, gives 3 openings with the main line in UCI, the names, and 1
   skipped line with "illegal move ... at ply n".
3. A `.gz` and a `.zip` with one file are read as the plain file; a `.zip` with two files and a file over
   `max-upload-bytes` are refused with the reason; unpacking runs through `BlockingEdge.blocking` (a test checks
   the thread), and the temporary file is gone afterwards, also after a cancelled upload.
4. Chess960: a Chess960 book takes X-FEN lines and PGN with `O-O` from a Chess960 position; a standard book refuses
   them as skipped lines; a Chess960 tournament lists only Chess960 books and a standard one only standard ones
   (400 for the other variant through the API).
5. Settings: a tournament without `openings` has none; settings stored before F19 read as none; a clone copies
   them; a book the owner may not choose, a `start` beyond the book, `start` with `random`, `plies` outside 1–100,
   and `openings` together with `startFens` or `chess960Positions` are each a 400 for the right field.
6. Sequential order: with a book of 5 openings, `start` 4 and 7 rounds (one cycle), the rounds use openings 4,
   5, 1, 2, 3, 4, 5; both games of a double round robin pairing use the same opening with colours swapped.
7. Random order: a tournament of 7 rounds with a book of 10 openings gets 7 different openings; with a book of 3,
   every opening appears twice or three times and each of the 3 before any repeats; a restart keeps the drawn
   openings.
8. Secrecy: the API shows a round's opening only once a game of that round has started; to an entrant who is not
   the book's owner the book's openings are a 403.
9. Plies: with `plies` 8 a 20-ply PGN line is played to ply 8; without `plies` to its end.
10. A game from a book: the arbiter plays the book moves before the first `go`, the clocks are unchanged after
    them, the first `go` carries them in `moves`, the stored moves have `book: true` and no analysis, and the PGN
    has `[Opening]`, `{book}` after each book move and no `[%clk]` for them; the PGN read back reaches the same
    final position.
11. Adjudication: with a book of 10 plies and a draw rule from move 5, the draw rule counts only engine moves; the
    move limit counts the book moves.
12. A game with book moves interrupted by a server restart continues as a replacement game from its position with
    the `opening` in its header.
13. Deleting a book used by a tournament that has not started is a 409 naming it; after the start the book can be
    deleted and the tournament's games, PGN and rounds still show their openings.
14. Sharing: only the admin can share; a shared book is listed for another user and can be chosen in their
    tournament, but its openings are a 403 to them.
15. Web UI: the books page uploads a file and shows the report, the preview pages through the openings, the form
    offers the books of the variant and switches to double round robin, the rounds list and the game page show the
    opening, and book moves are muted in the move list and absent from the graph. Checked with frontend tests and
    with screenshots of a tournament of two Stockfish engines from a small PGN book in light, dark and phone width
    in `verification.md`.
16. `positionsPer`: settings without it read as `round`; with `encounter`, a double round robin of 4 entries and
    `startFens` of 6 FENs gives its 6 encounters FENs 1 to 6 and both games of each encounter the same FEN; a
    Chess960 tournament with `encounter` and drawn positions draws 6 different numbers and reveals each when its
    encounter's first game starts; a book with `encounter` and `sequential` gives encounter p opening
    `start + p − 1`.
17. A tournament without a book and with `positionsPer` `round` behaves as before F19: the existing tests pass
    unchanged.

## Decisions

- **Positions per round or per encounter**, a tournament setting for every source of positions, per round by
  default as today: per round is the fair crosstable (TCEC), per encounter the variety testing needs (cutechess-cli,
  fastchess, Fishtest). Both keep the colour swap of an encounter (ADR 0031).
- **Book moves are moves of the game**, played by the server without clocks and sent in `go.moves`: the engine
  sees the real history, the PGN is complete, and neither the protocol nor the client changes. The alternative,
  starting the game from the position after the book, would hide repetitions and the 50-move counter from the
  engine and lose the opening from the PGN.
- **Openings copied into the pairings at the start**: a book can be changed or deleted later without touching a
  started tournament, a restart keeps everything, and secrecy per round works as in F14.
- **A book's lines are visible only to its owner and the admin**, also when shared: a shared book is usable, not
  readable, so a public suite can be offered without making its order something to prepare for.
- **Suites only, no tree books**: the selection is "which line", never "which move", which is what testing needs.
- ADR 0031 records the first three.

## Open questions

1. **Default of `positionsPer`?** Recommendation: `round`, so that existing tournaments and the form behave as today
   and a crosstable compares like with like; `encounter` is one click away for testing. Peter asked on 2026-12-13
   whether per pairing exists: it does (cutechess-cli, fastchess and Fishtest give every game pair its own opening),
   so this spec makes it an option for all sources of positions, as he suggested.

Answered by Peter on 2026-12-13: a single round robin with a book is allowed and the form preselects double round
robin (2); bad lines are skipped and reported (3); shared books are usable but not readable by other users (4); the
limits are 100 MB, 1 000 000 openings per book and 50 books per user, configurable (5); raised on 2026-12-14
to 256 MB and 4 000 000 openings (amendment at the end).

## Amendment 2026-12-14: larger books

Peter asked on 2026-12-14 that Stockfish's `UHO_Lichess_4852_v1.epd` (from `official-stockfish/books`) can be
uploaded. Unpacked it has 175 MB and 2 632 036 positions, over the limits of answer 5 (100 MB, 1 000 000).

**New defaults.** `max-upload-bytes` 256 MB and `max-openings` 4 000 000, about 1.5 times UHO; `max-books` stays
50. The multipart limit for a part on disk keeps following `max-upload-bytes`. A larger file is refused with 400
naming the limit (PR 83 for a plain file over the multipart limit).

**Measured** with UHO, which F19 stores as one row per opening:

| | one row per opening (built) | chunks of 1 000 (amended) |
|---|---|---|
| table and index in Postgres 16 | 404 MB | 89 MB |
| insert statements for the upload | about 5 300 (500 rows each) | about 2 600 |
| reading 3 openings by number | index lookup | 1 ms (3 chunks unnested) |

Reading and checking the 2.6 million lines (`BookReader.epd`, each FEN checked for playability) takes about 22
seconds of one CPU core; the upload stays streamed, so memory does not grow with the file (one chunk of 1 000
openings at a time, plus the temporary file of a `.gz` or `.zip`). The upload is still one transaction, so a
failed or cancelled upload leaves nothing behind; with chunks it writes a fifth of the data to the WAL, which also
eases the load on the dev server's Postgres, which stalled under CPU load during the first UHO attempt.

**Migration.** A Flyway migration creates `book_chunk`, fills it from `book_opening` in SQL (grouping numbers by
`(number - 1) / 1000`), and drops `book_opening`. Books already uploaded keep their numbers, so tournaments that
use them are not affected. Tournaments copy their openings into their pairings at the start, so started ones do not
read books at all.

**Not changed:** the API, `BookView`, the tournament setting, the protocol and the client.

**Worst case per user:** 50 books of 4 000 000 openings would take about 7 GB; the admin can delete books, and a
quota per user is left for later, since today's servers have few users.
