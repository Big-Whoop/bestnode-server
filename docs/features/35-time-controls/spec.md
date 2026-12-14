# F35: Time controls

- **Status:** draft (Peter answered the open questions on 2026-12-14; merged only after the tournament form's
  redesign)
- **Repositories:** server (the spec lives here), protocol (minor 0.16: `movestogo` and `movetime` in `go`, both
  sides' time control in `assign`, auto-join with time per move), client (builds the new `go` lines, auto-join
  criterion).
- **Builds on:** F04 (tournament settings, capability checks), F06 (replacement games), F12 (tolerance budget, ADR
  0014 lag allowance), F17 (gauntlet), F18 (rated tournaments), F19 (book moves before the clock), F21/F22
  (auto-join time per side), F24 (hold), F26 (mini boards), F27 (cutoff estimate).

## Goal

Today every game is played with one base time plus increment (Fischer), the same for both sides. Afterwards a
tournament owner can choose the time controls that engine tournaments commonly use, each with one exact definition:

1. **Fischer**, as today: base time plus increment.
2. **Moves per period**: for example 40 moves in 5 minutes, repeating (UCI `movestogo`).
3. **Several stages** (FIDE and TCEC style): for example 120 min for 40 moves, then 60 min for the rest of the
   game with 15 s increment.
4. **Time per move** (UCI `movetime`): a fixed time for each move, nothing carried over.

And on top of every one of them, **time odds**: the owner gives single entries more or less time, for example a
weak computer with double time against a strong one.

## Scope

In:

- One model for clocks: a list of **stages**, each with a number of moves, a time and an increment. Fischer, moves
  per period and several stages are all stages.
- Time per move.
- Time odds per entry, as a percentage.
- The arbiter (clock, flag, F12 budget) for both types, replacement games (F06) with the stage state.
- Protocol 0.16: `go` carries `movesToGo` and `moveTimeMs`; `assign` carries each side's time control; older
  clients are not assigned games they cannot play.
- The client: the UCI `go` line for both types, checked, in pondering too.
- The settings API, the settings line, game list, game page, mini boards, PGN `TimeControl`.
- Every formula that today reads `initialMs` and `incrementMs` (F12 gain, F21 time per side, F27 cutoff) reads one
  estimate of the time control instead.

Not in:

- Fixed depth and fixed nodes (`go depth`, `go nodes`): left out (Peter, 2026-12-14).
- Delay (Bronstein, simple delay) and hourglass: UCI has no field for them, so an engine cannot plan with them.
- Odds by colour instead of by entry: in a double round robin both entries play both colours, so colour odds even
  out; per entry is what a hardware duel needs.
- Different types for the two sides (one side with a clock, the other with time per move): odds scale one type,
  the type is the tournament's.
- The tournament form: it is redesigned as a whole once the specs that add tournament options are settled (Peter,
  2026-12-14). This spec defines settings, API and behaviour only.
- Changing the time control of a running tournament: like every setting, only before the start.
- Single games outside a tournament (the F02 lobby) keep Fischer.

## Behaviour

### Words

- **Type**: `clock` or `movetime`.
- **Stage**: `{moves, timeMs, incrementMs}` of a `clock`. `moves` is a number of moves, or empty for "the rest of the
  game".
- **Clock moves**: the moves a side has played on the clock in this game. Book moves (F19) are played before the
  clock starts and are not clock moves.
- **Odds**: an entry's percentage, 100 by default, by which its times, increments or move time are scaled.

### The setting

`TournamentSettings` gains `timeControl`:

```json
{
  "type": "clock",
  "stages": [
    { "moves": 40, "timeMs": 7200000, "incrementMs": 0 },
    { "moves": null, "timeMs": 3600000, "incrementMs": 15000 }
  ],
  "moveTimeMs": null
}
```

| Field | Type | Values |
|---|---|---|
| `type` | `clock`, `movetime` | required |
| `stages` | for `clock` only | 1 to 5 stages; `moves` 1 to 200 or empty, only the last may be empty; `timeMs` 1 s to 6 h for the first stage, 0 to 6 h for later ones; `incrementMs` 0 to 60 s |
| `moveTimeMs` | for `movetime` only | 100 ms to 10 min |

A field that does not belong to the type is a 400 for that field. Settings stored before F35 have only
`initialMs` and `incrementMs` and read as one stage `{moves: null, timeMs: initialMs, incrementMs}`; the settings
are JSON (V3), so they need no migration. Requests may still send only `initialMs` and `incrementMs` (scripts, the
current form) and get the same; a request with both forms is a 400. Responses carry `timeControl` and, for a single
open stage, `initialMs` and `incrementMs` as before. A clone copies `timeControl` and the odds.

Fischer, moves per period and several stages are only shapes of `stages`:

| Name | Stages |
|---|---|
| Base + increment | one open stage |
| Moves per period | one stage with moves; it repeats |
| Several stages | 2 to 5 stages; the last one repeats if it has moves, otherwise it runs to the end |

### Clock rules (`clock`)

1. A side starts with the time of stage 1.
2. After each of its clock moves it gets the increment of the stage that move was played in.
3. When it has completed the moves of a stage, the time of the next stage is added to what it has left, right after
   that move (with that move's increment). After the last stage, if it has moves, the last stage starts again.
4. The flag falls as today: when the side to move uses more than its remaining time, the lag allowance (ADR 0014)
   and its F12 budget.
5. Each side counts its own clock moves; White and Black are in the same stage unless one side's book moves or a
   replacement game shift them.

Example: stages `40 / 120 min`, then `rest / 60 min + 15 s`. White starts with 120 min; after White's 40th clock move
60 min are added; from White's 41st clock move on every move adds 15 s.

### Time per move (`movetime`)

- Each move has `moveTimeMs`; unused time is lost.
- The F12 budget works as with a clock (gain 5 % of the move time, see below); a move later than move time, lag
  allowance and budget loses on time. Nothing is passed to the opponent, since it has no clock to receive it.
- Pondering works as with a clock: after `ponderhit` the engine has the move time from then on.

### Time odds

Each entry has `timeOdds`, a whole percentage from 25 to 400, default 100. The owner sets it per entry before the start
(`PUT /api/tournaments/{id}/entries/{entry}/odds`; where to edit it in the web UI belongs to the form redesign); the
entries list shows it ("Time ×1.5"). Fillers and auto-join entries start at 100. It scales, for that entry's side of
each game:

- `clock`: every stage's time and increment (moves stay);
- `movetime`: the move time.

The scaled values are rounded down to whole milliseconds and checked against the same limits as above (at least
100 ms per stage time and move time). A gauntlet (F17) gives its challengers odds the same way. A tournament with any
entry not at 100 % shows "with time odds" in its settings line and cannot be rated (F18), so that rankings compare
setups on equal time.

### Estimate per side

One function replaces the three formulas that read `initialMs` and `incrementMs`:

`timePerSide(control, n)` = the time a side gets for its first n clock moves: the times of every stage started within
n moves plus the increments of those n moves. For `movetime` it is n × move time.

| User | Today | With F35 |
|---|---|---|
| F12 gain per move | (initial + 40 × increment) × 5 % / 40 | `timePerSide(side, 40)` × 5 % / 40 |
| F21 time per side | initial + 40 × increment | `timePerSide(side, 40)` (`AutoJoin.msPerSide`) |
| F27 estimate | 2 × initial + 120 × increment | `timePerSide(white, 60)` + `timePerSide(black, 60)` |

For a single open stage every row gives today's value.

### Protocol 0.16

- `TimeControl` keeps `initialMs` and `incrementMs` (stage 1, for older readers) and gains `type`, `stages` and
  `moveTimeMs`, as in the setting.
- `Assign` gains `blackTimeControl`; `timeControl` is White's. Empty means the same as White's.
- `Go` gains `movesToGo` (the moves left in the side to move's current stage including this one; empty in an open
  stage) and `moveTimeMs`. For `clock` it carries the times and increments as today, each side's own (odds are
  already possible with today's fields).
- `AutoJoin` gains `moveTime`, whether the engine may join tournaments with time per move; missing means yes. Its
  seconds per side apply to both types.
- A client below 0.16 is assigned a game, and its engine can enter a tournament, only if the time control is one open
  stage (odds allowed). Otherwise the capability check (ADR 0012) says "the client is too old for this time control
  (protocol 0.16 needed)", as for Chess960.

### Client

`UciCommands` builds the `go` line from the typed fields, never from text:

| Type | Line |
|---|---|
| `clock` | `go wtime … btime … winc … binc …` and `movestogo n` when given |
| `movetime` | `go movetime n` |

Pondering puts `ponder` after `go` as today. The client checks the ranges of the table above and refuses a `go` with
both `moveTimeMs` and clock fields (`Go` from a broken server is a protocol error, as today). On the Play tab (F22)
each engine's auto-join criteria gain a checkbox "Time per move", on by default.

### Server: arbiter and storage

- The arbiter keeps per side: remaining time, stage and clock moves in the stage (for `clock`), and builds `go` from
  them.
- `MoveMade` and the live game (SSE) gain per side `movesToGo` (empty in an open stage) for `clock`.
- `game` and `running_game` keep each side's time control as JSON, and `running_game` the stage and clock moves of
  each side (one new migration, the next free number). A replacement game (F06) continues with each side's
  remaining time, stage and clock moves, so a control is added at the same move as it would have been.
- A hold (F24) changes nothing: the move in progress is finished; after the resume a `movetime` move gets its whole
  move time again.
- Adjudication (F15) and tablebases (F16) do not depend on the type.

### Web UI

- **Tournament form**: not designed here (see Scope). Until the redesign the settings of this spec can be set
  through the API only, and the existing form keeps base and increment.
- **Short form** (settings line, game list, tournament list, mini boards), the same in every place:

| Control | Short form |
|---|---|
| 60 s + 1 s | `60+1` (as today) |
| 40 moves in 5 min, repeating | `40/300` |
| 40 / 120 min, then 60 min + 15 s | `40/7200, 3600+15` |
| 5 s per move | `5 s/move` |

With odds the entry's short form is shown beside its name in the standings and on the game page ("×2: 120+2").

- **Game page**: the player bar shows "12 moves to the control" under a clock in a stage with moves. With time per
  move the clock shows the current move's time counting down. Colours stay the named palette tokens: a running clock
  is blue as today, nothing new is added.
- **PGN**: `TimeControl` as in the PGN standard, stages joined by `:` and each `moves/seconds` or `seconds`, with
  `+increment` (`40/7200:3600+15`, `40/300`, `60+1`); `movetime` as cutechess writes it, `5/move`. With odds the two
  sides differ, and `WhiteTimeControl` and `BlackTimeControl` replace `TimeControl`, as cutechess does.

## Acceptance criteria

1. Settings stored before F35 read as one open stage; a request with only `initialMs`/`incrementMs` gives the same,
   and the response carries both forms.
2. Each field outside its range, a field of the other type, an empty `moves` before the last stage and both forms in
   one request each give a 400 naming the field.
3. Two stages `40/120 min` and `rest/60 min + 15 s`: after White's 40th clock move White has its remaining time plus
   60 min; from the 41st move each move adds 15 s; `go` carries `movesToGo` 40 down to 1, then none (arbiter test).
4. A repeating stage `40/300`: after every 40th clock move 300 s are added and `movesToGo` restarts at 40.
5. Book moves (F19) do not count as clock moves: with an 8-ply book the control comes after each side's 40th own
   move.
6. `movetime` 1 s: a move after 1 s within the budget is played; one beyond move time, lag allowance and budget
   loses on time; the remaining time never carries over.
7. Odds 200 % for one entry: its stages' times and increments or move time are doubled in each of its games, with
   either colour; the other side gets 100 %. A tournament with odds cannot be rated (F18) and says so.
8. `timePerSide` gives today's values for one open stage; F12, F21 and F27 use it (tests per row of the table).
9. A client below 0.16 gets no game with stages with moves or with `movetime`, and its engine cannot enter such a
   tournament; it does get Fischer games with odds.
10. The client sends exactly the line of the table for each type, with `ponder` when pondering, and refuses a `go`
    with conflicting fields (client tests).
11. A server restart during stage 1 continues the replacement game with each side's remaining time and clock moves;
    the control comes at the same move as without the restart.
12. The PGN tag is as in the table for each type, and `WhiteTimeControl`/`BlackTimeControl` with odds.
13. Each type and shape can be created through the API; the settings line, game list, mini boards and game page
    show the short forms of the table; the game page shows moves to the control and the move time counting down
    (screenshots light and dark).
14. Auto-join: an engine with `moveTime` false does not join a `movetime` tournament; one without the field behaves
    as today.

## Decisions

- One stage model covers Fischer, moves per period and several stages; only their names differ, not the data
  (ADR 0053).
- Stage moves count clock moves, without book moves, as cutechess and fastchess count them: a book of any length
  shortens no side's first period.
- Fixed depth and fixed nodes are not offered (Peter, 2026-12-14).
- Odds are per entry and by percentage; odds tournaments are not rated (Peter, 2026-12-14).
- Delay and hourglass are left out (Peter, 2026-12-14).
- An older client keeps playing Fischer, with odds; everything else needs 0.16.
- The tournament form is not part of this spec; the feature is merged after the form's redesign (Peter,
  2026-12-14).

## Open questions

None. Peter answered them on 2026-12-14: no fixed depth or nodes (questions 1, 3 and 5 fall away), odds per entry,
no delay, odds tournaments not rated.
