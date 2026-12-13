# F16: Tablebase adjudication

- **Status:** draft, approved when this pull request is merged
- **Repositories:** server only (the spec lives here). The protocol already has `Termination.ADJUDICATION` from
  F15; the client does not change.
- **Builds on:** F15 (adjudication settings, the arbiter's checks, `adjudication` termination, end sentences, the
  tournament form's *Adjudication* section and presets), F14 (Chess960: X-FEN castling rights), F06 (replacement
  games), F07 (configuration and the Compose proposal, ADR 0010).

## Goal

A tournament owner can let the server end a game as soon as its position is in the **Syzygy endgame
tablebases**: a won position is a win, a drawn one a draw, exactly and without asking the engines, as
cutechess-cli, fastchess and TCEC do. The server reads the tables from local directories that its operator
configures; a site without tables works as before and does not offer the rule.

## Scope

In:

- Server configuration: one or more directories with Syzygy WDL files (`*.rtbw`), found and checked at start.
- A WDL prober in the server: a Java port of Fathom's WDL probing (ADR 0028), reading the tables through
  memory-mapped files, up to 7 pieces.
- Tournament settings: `adjudication.tablebase`, with a piece limit, which results it may decide, and whether the
  50-move rule is ignored.
- Arbiter: probes after every move and ends the game with termination `adjudication`.
- Web UI: the rule in the tournament form (only when the site has tables) and on the tournament page; end
  sentences; the tables' state on the admin's *Site settings* page.
- PGN: `Termination "adjudication"` and a comment naming the tablebase and its verdict.

Not in:

- **DTZ tables** (`*.rtbz`) and playing out tablebase positions perfectly: adjudication needs only WDL. The
  server ignores DTZ files that lie in the same directory.
- **Tablebases for the engines.** Each engine uses the tables of its own machine, configured on the client
  (`SyzygyPath` is an ordinary UCI option, F10). Nothing here changes that.
- **A live tablebase verdict in the game page's info box** while a game goes on (see Open questions).
- **Downloading tables** or any online tablebase (lichess API): the server only reads local files.
- Adjudication of games outside a tournament (F02 test matches), as in F15.
- How a particular site gets its tables onto its disk: the repositories ship the configuration and a commented
  volume in the Compose proposal (ADR 0010), not anyone's deployment.

## Behaviour

### Words

- **Pieces**: all men on the board, kings and pawns included, as the tables count them (KRPvKR has 5).
- **WDL**: the tablebase value of a position for the side to move: *win*, *cursed win* (a win that the 50-move rule
  turns into a draw), *draw*, *blessed loss* (a loss that the 50-move rule saves), *loss*. A WDL table assumes
  that the 50-move counter has just been reset.
- **Halfmove clock**: the 50-move counter of the position, as the FEN counts it (0 after a capture or pawn move).
- **Available pieces** of the server: the largest *n* for which every WDL table with *n* or fewer pieces is in the
  configured directories (3 to 7), or 0 when no complete set is there.

### Server configuration

```yaml
bestnode:
  tablebases:
    syzygy-paths:            # empty: no tablebases (the default)
      - /syzygy/3-4-5
      - /syzygy/6
    max-pieces: 7            # optional cap below what the files allow, 3 to 7
```

Environment form: `BESTNODE_TABLEBASES_SYZYGYPATHS_0=/syzygy/3-4-5` and so on, as Spring binds lists. Only the
WDL files are read. Sizes of the WDL files alone, for the operator's planning (chessprogramming.org): 3 to 5
pieces 378 MiB, 6 pieces 67.8 GiB, 7 pieces 8.5 TiB. With DTZ the sets are 939 MiB, 149 GiB and 16.7 TiB; the
server needs none of the DTZ part. The tables are memory-mapped: the operating system keeps the parts in use in
its page cache, so RAM need not hold the whole set, but a set on a slow disk makes the first probes into a table
slow.

At start, the server lists the directories, matches the file names against the table names (`KRPvKR.rtbw`),
computes the available pieces, capped by `max-pieces`, and logs one line: *Syzygy WDL tables complete up to 6
pieces (510 files in 2 directories)*. Missing directories, unreadable files and a set that is complete only
partly (some 6-piece files) are logged as warnings; tables beyond the available pieces are not used, so that a
tournament never depends on which odd files happen to be there. A table file is opened and its header checked
on its first probe; a file with a wrong magic number or size is logged once and treated as missing.

Listing directories and reading mapped files is blocking I/O: it runs on the virtual-thread scheduler of the
`@SchedulerWrapper` at the edge (`BlockingEdge`), never on an event loop thread, and the start-up scan is part of
a `Lifecycle` start, as the working rules ask.

`GET /api/site` gains `tablebasePieces` (0 to 7), so that the web UI knows whether to offer the rule. The admin's
*Site settings* page shows a read-only line, *Syzygy tablebases: complete up to 6 pieces* or *none configured*.

### Settings

F15's `adjudication` gains `tablebase`, `null` or absent when it is off:

```json
"adjudication": {
  "draw": { "fromMove": 34, "moves": 8, "withinCp": 20, "quietOnly": false },
  "win": null,
  "maxMoves": null,
  "tablebase": { "maxPieces": 6, "results": "all", "ignore50": false }
}
```

| Field | Meaning | Allowed |
|---|---|---|
| `tablebase.maxPieces` | positions with this many pieces or fewer are probed | 3 to the server's available pieces |
| `tablebase.results` | which verdicts end a game: `all`, `decisive` (wins and losses only), `draws` (draws only) | those three |
| `tablebase.ignore50` | cursed wins count as wins and blessed losses as losses | `true`, `false` |

A tournament with `tablebase` on a server without tables, or with `maxPieces` above the available pieces, is
refused with `invalid` naming `adjudication.tablebase.maxPieces`. Settings stored before F16 have no `tablebase`
and play as before.

If the server later starts with fewer available pieces than a tournament asked for (tables removed or a
directory not mounted), its games probe up to what is there, and the tournament page shows the warning
*Tablebases are available only up to 5 pieces on this server; positions with 6 pieces are played out.* Games are
never stopped for it.

### The probe

After every move, once the rules of chess have not ended the game, the arbiter probes the position **before** the
F15 rules (the tables are exact, the scores are not), when all of these hold:

- the tournament has `tablebase` on;
- the position has **no castling rights** for either side (in Chess960 too: X-FEN rights count as rights), because
  the tables know no castling;
- the position has at most `min(maxPieces, available pieces)` pieces.

An en passant square is passed to the prober, which resolves the capture as Fathom does.

The verdict, for the side to move:

| WDL | `ignore50: false` | `ignore50: true` |
|---|---|---|
| win | win, only when the halfmove clock is 0 | win |
| cursed win | draw | win |
| draw | draw | draw |
| blessed loss | draw | loss |
| loss | loss, only when the halfmove clock is 0 | loss |

With the 50-move rule observed, a win or loss with a halfmove clock above 0 is not decided, because the counter
already used may turn it into a draw: the game goes on and is probed again after every move, and is decided at
the next capture or pawn move (when the counter is 0 again) or by the rules of chess. Draw verdicts hold at any
counter, since a running counter can only turn wins into draws. A position normally enters the tables by a
capture, so this case comes up only for start positions and for positions with too many pieces for `maxPieces`
before a pawn move; it costs nothing but moves played out.

`results` then filters: `decisive` ignores draw verdicts, `draws` ignores win and loss verdicts. An ignored
verdict lets the game go on, and the F15 rules still apply.

A probe that fails (a missing or broken table, an I/O error) decides nothing: the game goes on, the failure is
logged once per table, and the F15 rules apply. A failed probe never ends a game.

The verdict depends only on the position and the settings, and on the tables, which never change their content.
The PGN comment names the table and its value, so anyone with the tables can check the verdict.

### Ending the game

As F15: `End` with termination `adjudication` (`normal` for clients of an older protocol minor version, as F15
specifies), `GameEnded`, standings as an ordinary win or draw.

- `reason`: `tablebase: KRPvKR, win for white` or `tablebase: KRvKB, draw`, with `, 50-move rule ignored` when
  the verdict came from a cursed win or blessed loss under `ignore50`, and `, cursed win` (or `, blessed loss`)
  when the 50-move rule turned a tablebase win into the draw.
- PGN: `[Termination "adjudication"]` and `{Adjudicated: tablebase, KRPvKR win for white}` before the result.

### Web UI

- **Tournament form**, F15's *Adjudication* section: a fourth switch, *Tablebases*, shown only when
  `tablebasePieces` is above 0, with a choice *up to n pieces* (3 to the available pieces), *Decide*:
  *wins and draws*, *only wins*, *only draws*, and a box *Ignore the 50-move rule*. Switched on by hand it starts
  with the available pieces, *wins and draws* and the 50-move rule observed (fastchess's defaults). The *TCEC*
  preset switches it on the same way, since TCEC adjudicates by tablebase; the *Fishtest* preset leaves it off.
- **Tournament page**: the settings summary adds *Tablebases: up to 6 pieces, wins and draws* (and *, 50-move
  rule ignored*); and the warning above when the server has fewer pieces now.
- **End sentences** (game page and follow dialogs):
  - *White wins by adjudication: the tablebase shows the position (KRPvKR) as won for White.*
  - *Drawn by adjudication: the tablebase shows the position (KRvKB) as drawn.*
  - *Drawn by adjudication: the tablebase shows the position (KRPvKR) as won for White, but not within the
    50-move rule.*
- **Site settings**: the read-only tables line.
- Colours: none new.

### Tests and test tables

The prober is tested against positions whose WDL is known: a JSON file of cases (FEN, expected WDL) produced
with an independent prober (python-chess or Fathom) over the full 3 to 5 piece set, together with a few small WDL
files checked into `server/src/test/resources/syzygy/` (3- and 4-piece tables of some kilobytes up to a few
hundred, among them one with pawns, one with an en passant case and one symmetric table). Cases that need tables
not in the repository run only when the environment variable `BESTNODE_TEST_SYZYGY` names a directory with a full
set, and are skipped otherwise by an assumption, not by `@Disabled`. The Syzygy tables are free to redistribute.

## Acceptance criteria

1. With no `syzygy-paths`, the server starts as before, `/api/site` reports `tablebasePieces: 0`, and the form
   does not offer the rule; a tournament asking for it is refused with `invalid`.
2. With a directory holding the complete 3 to 5 piece WDL set, the log names *complete up to 5 pieces* and
   `/api/site` reports 5; with a few 6-piece files added, still 5, and a warning names the incomplete set;
   `max-pieces: 4` caps it at 4. DTZ files in the directory are ignored.
3. The prober returns the expected WDL for every case of the cases file, including positions with pawns, en
   passant and both sides to move, from the test tables in the repository (and from a full set when
   `BESTNODE_TEST_SYZYGY` is set).
4. A game that reaches a won position within `maxPieces` with the halfmove clock at 0 ends at once with the side to
   move's win (or loss) and termination `adjudication`; a drawn position ends in a draw.
5. With the 50-move rule observed: a cursed win ends in a draw with the reason naming it; a win with a halfmove
   clock above 0 is not decided until the next capture or pawn move; with `ignore50` the same positions end as
   wins at once.
6. `results: decisive` lets drawn tablebase positions play on (F15 rules still apply), `results: draws` lets won
   ones play on.
7. A position with castling rights, or with more pieces than `maxPieces`, is not probed; in a Chess960 game a
   position with X-FEN rights is not probed, the same position without rights is.
8. The probe comes after the rules of chess (a mating move ends by mate) and before the F15 rules (a position that
   would also satisfy the draw rule ends with the tablebase reason).
9. A missing or broken table file makes its probes decide nothing, logs one warning, and the game goes on.
10. Probing never runs on an event loop thread (a test checks the thread of a probe), and no ArchUnit rule changes.
11. A server restarted with fewer available pieces than a tournament's `maxPieces` plays its games, probes up to
    the pieces it has, and the tournament page shows the warning.
12. PGN of a tablebase adjudication has `Termination "adjudication"` and the comment with table and verdict.
13. The form offers the rule only with `tablebasePieces` above 0, with the defaults and the TCEC preset as described;
    the tournament page lists it; the end sentences appear on the game page and in the follow dialogs (frontend
    tests); screenshots of the form and an adjudicated end in `screenshots/`, light and dark; `palette.test.ts`
    passes without a new colour.
14. The Compose proposal (F07) carries a commented read-only volume for the tables and the setting, and the
    operations notes give the file sizes above.

## Decisions

- **A Java port of Fathom's WDL probing in the server** (ADR 0028), not a JNI bridge (a native library in the
  image, and a crash in it takes the JVM down), not an external prober (the server starts no processes) and not
  the lichess API (an online dependency with rate limits). Fathom is MIT-licensed, its notice is kept in the port.
- **WDL only.** Adjudication needs win, draw or loss, not the way there; DTZ would double the disk.
- **Memory-mapped tables through `MemorySegment`** (Java's foreign memory API), which has no 2 GiB limit per
  mapping, as 7-piece files need.
- **Complete sets only**: the available pieces are the largest complete level, so the same position is probed or
  not regardless of stray files.
- **Before the score rules**: the tables are exact where they apply.
- **The 50-move rule observed by default**, as the rules of chess and fastchess's default; a win is decided only
  when the counter is 0, the one moment the WDL value is exact under the rule.
- **No castling rights, both variants**, since the tables know no castling (F15 already noted it).
- **Same termination as F15**, no new protocol value: the reason and the PGN comment say that a tablebase decided.

## Open questions

1. **Tables missing later.** A tournament asks for 6 pieces, and the server restarts with only 5. Recommendation:
   play on, probe up to 5, show a warning on the tournament page (as above). Alternative: do not start new
   games of that tournament until the tables are back.
2. **Incomplete sets.** Recommendation: use only the largest complete level (as above). Alternative: probe every
   table that is there, which gives more adjudications with a partial 6-piece download but makes the rule depend
   on which files happen to be present.
3. **TCEC preset.** Recommendation: it switches tablebases on with the server's available pieces, wins and draws,
   50-move rule observed, since TCEC adjudicates by tablebase; on a server without tables it leaves the rule off.
4. **Live tablebase verdict in the info box.** The browser cannot probe, so a line *Tablebase: win for White* would
   need a new field per move from the server. It would show only when a position is in the tables but not
   decided (counter above 0, or the verdict filtered out by `results`). Recommendation: not in F16; a later
   feature if wanted.
5. **Test tables in the repository.** Recommendation: a handful of 3- and 4-piece WDL files (well under 1 MiB in
   all) in the test resources, plus the full-set cases when `BESTNODE_TEST_SYZYGY` is set (for example on the
   llmb runners, if a set is mounted there). Alternative: download the tables in CI, which needs network access
   to a mirror.
