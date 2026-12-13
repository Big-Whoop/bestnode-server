# F17: Gauntlet and cycles

- **Status:** built (see `verification.md`)
- **Repositories:** server (the spec lives here). The client and the protocol do not change.
- **Builds on:** F04 (tournaments, Berger schedule, standings), F05 (slots), F09 (limits, one game per entry at a
  time), F11 (round modes) and the rounds list that shows who sits a round out (PR 43). Interacts with F14
  (Chess960 positions by round) and with the opening book feature specified in parallel (positions per encounter).

## Goal

Today a tournament is a round robin, played once or twice. Engine authors mostly need something else: **one
engine, or a few, against a field** ("does my new version do better against these five engines than the old
one?"), and **more games per pairing** than two, because two games say almost nothing about an engine's
strength. Afterwards the owner chooses:

- the **format**: round robin (everyone plays everyone) or **gauntlet** (the challengers play every engine of the
  field; the field engines do not play each other);
- the **games per encounter**: 1, or 2 played back to back from the same position with colours swapped;
- the number of **cycles**: how often the whole schedule is played, 1 to 100.

In BestNode the setup competes, engine and machine together, for the fun of it (Peter, 2026-12-13). A gauntlet
is therefore a **challenge**: one setup, or a few, against everyone who comes. The field is filled through the slots
of F05 (the owner's engines, invited users, open slots), and later by engines that join matching tournaments by
themselves (Auto-Join, its own feature). Cycles give each challenge enough games to mean something.

So "double round robin" becomes round robin with 2 games per encounter, and "a gauntlet of my engine against six
others, 50 game pairs each" is gauntlet, 2 games per encounter, 50 cycles.

## Scope

In:

- The settings `format` (`round-robin`, `gauntlet`), `gamesPerEncounter`, `cycles`, and `challenger` on a slot;
  `double-round-robin` stays readable (see "Compatibility").
- The gauntlet schedule and the cycle schedule, with colours and start positions.
- Standings and crosstable for a gauntlet and for many games per pairing.
- Form, settings line, tournament list, rounds list (grouped by cycle), crosstable in the web UI.
- A limit on the games of one tournament.

Not in:

- **Several games of one entry at the same time.** An entry is an engine on one machine and still plays one game at
  a time (F09), so a gauntlet with one challenger plays one game at a time, however many clients the field has. See
  open question 2.
- Elo and error bars (the Elo feature specified in parallel), SPRT, Swiss and knockout formats.
- Opening books: positions stay "one per round" as in F04, with the cycle rule below; the opening book feature
  replaces the source of the positions, not the schedule.
- Changing format, games per encounter or cycles of a running tournament: like every setting, only before the start.
- Protocol and client changes: clients see only the games they are assigned.

## Behaviour

### Settings

| Setting | Values | Default |
|---|---|---|
| `format` | `round-robin`, `gauntlet` | `round-robin` |
| `gamesPerEncounter` | 1, 2 | 1 |
| `cycles` | 1 to 100 | 1 |
| `slots[].challenger` | true, false; only in a gauntlet | false |

An **encounter** is one meeting of two entries in a cycle: 1 game, or 2 back to back with colours swapped from the
same start position (today's double round robin pairing). Total games:

- round robin with n entries: n(n − 1)/2 × `gamesPerEncounter` × `cycles`;
- gauntlet with k challengers and m field engines: k × m × `gamesPerEncounter` × `cycles`.

The total may not exceed `bestnode.tournament.max-games` (default 10 000, at most 100 000): the start answers 409
with "this schedule has 12 600 games, at most 10 000", and the form shows the total as the slots and settings change
("6 entries · 15 encounters · 300 games"), using the slots, since the entries are only known at the start.

### Challengers

In a gauntlet the owner marks slots as **challengers** (F05 slots: one of the owner's engines, or an invited user who
fills it with one of theirs). Every other entry is in the **field**: unmarked slots and every open slot. An entry's
side follows from its slot, so a user who fills an invited challenger slot enters as a challenger. Entries from before
F05 have no slot and play round robins only.

The start needs at least one challenger and one field engine among the active entries ("a gauntlet needs at least
one challenger and one other engine"). In a round robin `challenger` is ignored and dropped when the settings are
saved, so that switching the format back and forth in the form keeps nothing hidden.

Challengers do not play each other (open question 1).

### Schedule of one cycle

Rounds are numbered across the whole tournament: with 7 rounds per cycle, cycle 2 has rounds 8 to 14. The label
`round.board.game` (PGN `Round`) is unchanged, so nothing is stored differently: the cycle of a round is
`(round − 1) / roundsPerCycle + 1`, derived like F11's released round.

**Round robin:** the Berger table of F04, unchanged: n − 1 rounds (n even, bye included).

**Gauntlet:** challengers numbered 1..k and field engines 1..m, each in entry order. R = max(k, m) rounds. In round
r, challenger i meets field engine j exactly when (j − i) mod R = r − 1, for i ≤ k and j ≤ m. So every challenger
meets every field engine once per cycle and nobody plays twice in a round; a round has min(k, m) boards, numbered
in challenger order. Whoever has no opponent in a round sits it out and is listed as such in the rounds list, as an
odd round robin's bye is since PR 43. No bye pairings are created for a gauntlet: there is no odd number to fill.

Example, one challenger C against A, B, D: round 1 C–A, round 2 C–B, round 3 C–D. Two challengers C1, C2 against
A, B, D: round 1 C1–A, C2–B (D sits out); round 2 C1–B, C2–D; round 3 C1–D, C2–A.

### Colours

- In an encounter of 2 games, the second has the colours of the first swapped, as today.
- **Round robin, cycle 1:** the Berger table's colours.
- **Gauntlet, cycle 1:** the challenger has White in the first game of its encounters in odd rounds and Black in even
  rounds. With one challenger its colours alternate; with an odd number of rounds it has one White more in the
  cycle.
- **Every even cycle swaps all colours of the cycle before.** With 1 game per encounter and 2 cycles, each pairing
  plays once with each colour; with 2 games per encounter, the side that starts with White alternates per cycle.

### Start positions

The rule of F04 (round r uses `startFens[(r − 1) mod size]`) would give cycle 2 new positions. With 1 game per
encounter that throws away the colour swap: the pairing would play a different position with the other colours. So
the position is chosen by a **position number** p instead of the round:

- 2 games per encounter: p = round (every cycle continues the list, as today).
- 1 game per encounter: cycles are taken in pairs, and both cycles of a pair use the same positions: for round t of
  cycle c (t = 1..roundsPerCycle), p = ((c − 1) div 2) × roundsPerCycle + t. Cycle 2 replays cycle 1's positions
  with the colours swapped, cycle 4 replays cycle 3's, and so on.

Round r then starts from `startFens[(p − 1) mod size]`. With one cycle nothing changes from F04. F14's drawn Chess960
positions are drawn per position number instead of per round, so a pair of cycles plays the same drawn position with
both colours; a drawn position stays secret until the first game with its position number starts. The opening book
feature (F19), once built, takes p as the index into the book. F19's setting `positionsPer` `encounter`
numbers p per encounter instead of per round; the cycle-pair rule above applies under both values, and whichever
feature is built second applies the other's rule.

### Scheduling and round modes

The scheduler is unchanged: it works on rounds, and cycles are only more rounds.

- **Round by round (F11):** round 8 is released when round 7 is done; a new cycle is just the next round.
- **Available opponents:** games start across rounds and cycles as engines become free, as today.
- A gauntlet with one challenger plays one game at a time in either mode, because every game needs the challenger.
  With several challengers, up to min(k, m) games of a round run at once.

### Standings

Points per entry as today. The tie-breaks of F04 apply with two changes:

- **Gauntlet:** the standings are two tables, **challengers** and **field**, each ordered on its own (points,
  Sonneborn-Berger, wins, shared place). Direct encounter is skipped, because entries of the same table never meet.
  With one challenger the challengers table is a single row with its score.
- **Score percentage:** every row gains `games` (counted games played or forfeited) and the percentage of points;
  with many cycles that is the number people compare.

`StandingsView` gains `group` (`challenger`, `field`, or absent in a round robin) per row.

### Crosstable

- **Round robin:** rows and columns are all entries, as today. A cell with at most 2 games shows each result as
  today (`1`, `½`, `0`, `+`, `−`); with more games it shows the score, "7½/12", with the games in a tooltip
  "+5 =5 −2" and a link to the games list filtered to the pairing.
- **Gauntlet:** rows are the challengers, columns the field engines, the same cells, and a last column with the
  challenger's total. Field engines have no row of their own: their results are the columns.

### Compatibility

`Format` keeps reading `double-round-robin`, from stored settings and from requests, as `round-robin` with
`gamesPerEncounter` 2. Settings stored before F17 have no `gamesPerEncounter` and no `cycles`; they read as
`format` round robin, 1 or 2 games by the old format, and 1 cycle, so a running tournament keeps its schedule.
Responses always use the new form. No migration: settings are JSON (V3), pairings keep their columns, and the
`challenger` mark lives in the slots of the settings.

`gamesPerEncounter` replaces `Format.gamesPerPairing()`; F14's form hint "Double round robin plays every position
with both colours" becomes "2 games per encounter play every position with both colours", and F14's preselection
sets `gamesPerEncounter` 2.

### API

- `TournamentSettings`: `format`, `gamesPerEncounter`, `cycles`; `Slot.challenger`. A 400 names the field: `format`
  for an unknown value, `gamesPerEncounter` for anything but 1 or 2, `cycles` outside 1 to 100, `slots` for a
  gauntlet whose slots are all challengers and that has no open slots. A challenger mark in a round robin is no
  error; it is dropped.
- `TournamentView` gains `roundsPerCycle` and `cycles`, so that the UI can group rounds without counting. Pairings
  and events are unchanged.
- `TournamentSummary` (list): `format`, `gamesPerEncounter`, `cycles`, and for a gauntlet the challengers' names.

### Web UI

- **Form.** "Format: Round robin / Gauntlet"; "Games per encounter: 1 / 2 (colours swapped, same position)";
  "Cycles" (1 to 100). With Gauntlet each slot row gets a "Challenger" switch, open slots are labelled "field",
  and the hint reads "Challengers play every other engine; the other engines do not play each other." Choosing
  Gauntlet once preselects 2 games per encounter (the owner can change it back). Below, the total: "2 challengers ×
  5 field · 20 games per cycle · 1 000 games", red with the limit when it is over it.
- **Settings line and tournament list.** "Round robin · 2 games · 3 cycles"; "Gauntlet: Stockfish 17 vs 5 · 2
  games · 50 cycles". One cycle and one game are not mentioned.
- **Rounds list.** With more than one cycle the rounds are grouped under "Cycle 2 of 50", with the cycle's progress
  "(completed / running / pending)" in F11's colours; finished cycles are folded by default.
- **Progress (F11).** Unchanged: one segment per round, with the existing fall back to a plain bar for many rounds.
  The round by round label reads "Cycle 2, round 3, Games: (1 / 3 / 0)" when there is more than one cycle.
- **Standings and crosstable** as above; on a phone the gauntlet crosstable scrolls sideways like today's.

### Configuration

```yaml
bestnode:
  tournament:
    max-games: 10000        # games one tournament may schedule, at most 100 000
```

## Acceptance criteria

1. Settings: defaults round robin, 1 game, 1 cycle; `gamesPerEncounter` 3, `cycles` 0 or 101 and an unknown format
   are refused with a 400 naming the field; `double-round-robin` in a request and in stored settings reads as
   round robin with 2 games; settings stored without the new fields read as before; responses carry the new form.
2. Round robin with n = 2 to 9 entries and 1 to 3 cycles, 1 and 2 games: every pair meets `gamesPerEncounter` ×
   `cycles` times, nobody plays twice in a round, rounds are numbered across cycles, cycle c's rounds are the
   Berger rounds of cycle 1 with colours swapped in even cycles.
3. Gauntlet with k = 1 to 4 challengers and m = 1 to 6 field engines: every challenger meets every field engine
   once per cycle, challengers never meet each other nor field engines each other, each round has min(k, m)
   boards, max(k, m) rounds per cycle, and who sits a round out is listed.
4. Colours: a single challenger alternates colours round by round in cycle 1; even cycles swap every colour; with 1
   game per encounter and 2 cycles every pairing has played once with each colour.
5. Positions: with 1 game per encounter, round t of cycle 2 has the same start FEN as round t of cycle 1, and cycle
   3 continues the list; with 2 games per encounter the list continues every round; with 1 cycle the positions
   are those of F04.
6. The start refuses a gauntlet without a challenger or without a field engine among the active entries, and a
   schedule above `max-games`, with 409 and the reason; a challenger mark in a round robin is dropped on save.
7. A user filling an invited challenger slot enters as a challenger; an entry in an open slot is in the field.
8. Round by round over cycles: with 3 entries and 2 cycles, round 4 (cycle 2) starts only when round 3 is done;
   available opponents starts games of cycle 2 while cycle 1 still runs, as far as engines are free.
9. Standings: in a gauntlet two groups, each ordered by points, Sonneborn-Berger, wins, without direct encounter;
   every row has games and percentage; checked on prepared result sets.
10. Crosstable: cells with 3 or more games show the score and "+w =d −l"; a gauntlet crosstable has challengers as
    rows, the field as columns and a total column.
11. A tournament that was running as `double-round-robin` before the upgrade continues with the same pairings
    (test with the embedded database and stored settings in the old form).
12. UI logic (Vitest): the form's total of games and the limit, grouping of rounds by cycle, the settings line,
    the crosstable cells; screenshots of form, rounds list, standings and crosstable in light, dark and phone width
    in `verification.md`.
13. By hand: a gauntlet of one Stockfish against three others (fake engines if needed), 2 games per encounter, 3
    cycles, followed to the end in the browser; described in `verification.md`.
14. `./gradlew build` is green in CI, ArchUnit rules unchanged or added to, no test disabled.

## Decisions

- **Three independent settings instead of more formats:** who meets whom (`format`), how a meeting is played
  (`gamesPerEncounter`) and how often the schedule repeats (`cycles`). They combine freely and match the
  vocabulary of cutechess-cli and fastchess (`-tournament gauntlet`, `-games 2`, `-rounds N`). ADR 0029.
- **Cycles are only more rounds:** round numbers continue, the label and the stored pairings stay as they are, and
  the scheduler, round modes, restarts and replacement games need nothing new.
- **Challengers are a mark on the slot**, so the owner decides who is tested, also for invited users' engines; open
  slots are the field, which fits "my engine against whoever wants to play".
- **Positions follow a position number**, so that with single games a pair of cycles plays each position with both
  colours.
- **A limit on games per tournament** (10 000 by default): with 100 cycles a schedule grows fast, and every
  pairing is a row in the database and in the tournament view.

## Open questions

1. **Do challengers play each other?** Recommendation: no, as in cutechess-cli's gauntlet; whoever wants that plays
   a round robin among them as a second tournament.
2. **Several games of one entry at the same time.** A gauntlet with one challenger plays one game after another,
   however many machines the field has, because an entry plays one game at a time (F09). In BestNode an entry is an
   engine on one machine, so parallel games cost it speed. Peter measured it on 2026-12-13 (Ryzen 9 9950X, 16 cores,
   Stockfish 19, Threads 1, idle machine): per copy 98 % of the nps with 2 copies, 96 % with 6, 94 % with 8, 85 %
   with 16 (one per core), 64 % with 24 and 51 % with 32. Up to the number of cores, parallel games are therefore
   cheap. Recommendation: keep F17 at one game per entry and specify "several games per entry" as its own feature
   right after it: the engine's owner allows up to n games at once per engine, the client starts one process per
   game, and F09's `loaded` and `busy` count each of them.
3. **Single games and cycles in pairs.** With 1 game per encounter, cycle 2 replays cycle 1's positions with colours
   swapped (see "Start positions"). Recommendation: yes; the alternative, new positions in every cycle, gives more
   variety but loses the colour balance per position.
4. **Defaults and limits.** Recommendation: 1 game and 1 cycle as default (as today), 2 games preselected when
   Gauntlet is chosen, at most 100 cycles and 10 000 games per tournament, configurable.
5. **Gauntlet standings.** Recommendation: two tables (challengers, field), points, Sonneborn-Berger, wins, plus
   games and percentage for all; Elo with error bars comes from the Elo feature.
