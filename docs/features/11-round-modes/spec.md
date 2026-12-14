# F11: Round modes

- **Status:** built
- **Repositories:** server (the spec lives here). The client and the protocol do not change.
- **Builds on:** F04 (tournaments, Berger schedule), F09 (limits, greedy schedule across rounds, ADR 0019) and
  F06 (interrupted games, replacement games, `overtime`).

## Goal

Since F09 the server starts every game whose two engines are free, whatever its round. That uses the machines
well, but not everyone likes it: several rounds are played at the same time, and the standings never show a
completed round. A tournament now chooses one of two **round modes** (Peter, 2026-12-12):

- **Round by round:** all games of a round are played to the end before the next round is released.
- **Available opponents:** as today, a game starts as soon as both engines are free.

In available opponents mode "Round x/y" is wrong, because several rounds run at once. The progress display
becomes a bar with one segment per round, the same in both modes, with a label that fits the mode.

## Scope

In:

- The tournament setting `roundMode`, in the API, the form, the settings line and the stored settings.
- The scheduler releases pending games by round in round by round mode.
- F06's waiting interrupted games in round by round mode (see "Interrupted games").
- The progress display in the compact tournament column of the game page and in the tournament page's header;
  the count of each round in the rounds list.

Not in:

- Changing the mode of a running tournament: like every setting, it can be changed only before the start.
- Other formats (Swiss, knockout) or reordering rounds.
- Protocol or client changes: the clients only see the games they are assigned.

## Behaviour

### The setting

| Setting | Values | Default |
|---|---|---|
| `roundMode` | `round-by-round`, `available-opponents` | `round-by-round` for a new tournament |

`TournamentSettings` gains `roundMode` (enum `RoundMode`, JSON values as above). Settings stored before F11
have no `roundMode`; they read as `available-opponents`, so a tournament that is running during the upgrade
keeps its behaviour. The settings are stored as JSON (V3), so there is no migration. A clone copies the mode.

### Scheduling

A round is **done** when none of its pairings is open (pending, playing or interrupted; F04's
`Tournament.open`). Byes, played and forfeited pairings are done.

- **Available opponents:** unchanged (ADR 0019): replacement games first, then pending games of every round in
  playing order, as far as engines and limits allow.
- **Round by round:** the **released round** is the lowest round that is not done. `Tournaments.schedule`
  starts replacement games as before (they always belong to the released round, because their round is not
  done), and pending games only of the released round. A game that does not count and is played again (F04)
  stays in its round, so the round waits for it. When the last open pairing of the released round ends, the
  next round is released in the same step that records the result: the scheduler runs after every result
  already.

What holds a round back:

- **Limits (F09):** games of the released round that do not fit their clients' limits wait inside the round,
  as today; games of later rounds do not fill the gap.
- **An absent entry:** its games of the released round cannot start; the round waits until the entry is back
  or the absence timeout withdraws it, which forfeits its open games (F04) and so finishes the round. The
  absence timeout (default 10 min) therefore bounds how long one missing client holds up a round.
- **Interrupted games** (F06), see below.

Several tournaments do not hold each other back: an engine that waits for the next round of tournament A may
play in tournament B, as today.

Nothing new is stored: the released round follows from the pairings, so a restart (F06) continues with the
same round.

### Interrupted games

A replacement game after a server restart starts by itself, first, and belongs to the released round, so the
round simply waits for it.

A game a client interrupted waits for a resume. F06 waits `overtime` for such games once every other game of
the **tournament** is done, then forfeits them for the interrupting side. In round by round mode the round
cannot wait that long, because nothing else would be played in the meantime. In round by round mode the same
rule applies per **round**: once the only open pairings of the released round
are interrupted ones waiting for a resume, the tournament's `overtime` runs (as a per-tournament timer, keyed
by the round), and when it runs out they are forfeited for the interrupting side and the next round is
released. With `overtime` 0, the default, they are forfeited as soon as the rest of the round is done, just
as F06 does at the end of the tournament. A resume within the overtime ends the overtime; the replacement game
then finishes the round. In available opponents mode F06 is unchanged.

### API and events

- `TournamentView.settings.roundMode` and `TournamentSummary.settings.roundMode`; requests may send it, an
  unknown value is a 400 for `roundMode`.
- No new event: the existing `GAME_STARTED` events show the next round being released.

### Progress display

Screenshot of the proposals: [`screenshots/progress-proposals.png`](screenshots/progress-proposals.png).

![Progress display proposals](screenshots/progress-proposals.png)

Three options were drawn first, for available opponents mode:

- **A, games count with a plain bar:** "6/28 games · 4 live" and one bar. Simple, but it hides that rounds 2
  to 5 are being played at once.
- **B, range of rounds:** "Rounds 2–5 of 7" and the count below. Text only; hard to read with many rounds.
- **C, one segment per round:** the label "6/28 games · 4 live" and a bar with one segment per
  round; each segment fills with its finished games (foreground colour) and its live games (red, as the
  `live` badge), the rest grey. Below the bar "R1" and the last round. It shows the overall progress and how
  far the rounds overlap at a glance.

Peter chose C on 2026-12-12, with the colours everyone knows instead of white and red (red means an
error, white is a player's colour): **completed green, running blue, pending grey.** The final design:
[`screenshots/progress-colours.png`](screenshots/progress-colours.png).

![Progress display, final colours](screenshots/progress-colours.png)

One component (`RoundProgress`) for both modes:

- **Label**, with each number in its colour:
  - Available opponents: "Games: (6 / 4 / 18)", completed / running / pending over the whole tournament.
  - Round by round: "Round 2, Games: (1 / 3 / 0)", the same counts for the released round only.
- **Bar:** one segment per round; each fills from the left with its completed games (green), then its running
  games (blue), the rest grey. In round by round mode the released round's segment is outlined.
- **Legend** below the bar, as coloured text: "(completed / running / pending)".
- Finished and cancelled tournaments show the same, with nothing running.

Counted are pairings without byes. Completed means played or forfeited, as in the tournament list; running
means playing; pending is everything else (pending, interrupted). Each segment has a tooltip "Round 4: 0
completed, 2 running, 2 pending".

Engine failures (Peter, 2026-12-14): a played game whose termination is a rules infraction or abandoned (the
loser's engine played an illegal move, crashed, did not get ready, or its side left the game, which includes a
withdrawal during the game) counts as failed instead of completed. Once a tournament has one, every count reads
"(completed / failed / running / pending)", the failed number red when not 0, the bar has a red segment after
the green one, the legend says "failed" in red, and the round list shows the failed engine and the result red.
A fallen flag is a chess result and no failure. With more rounds than fit at 4 px each, the bar falls back to one plain bar with the same colours. The
colours are theme tokens with light and dark values that meet WCAG AA contrast as text on the card.

Where it appears:

- The compact tournament column on the game page (`LiveTournament`), replacing "Round x/y".
- The tournament page's header, below the settings line.
- The rounds list (`Rounds`): each round heading shows its own "(completed / running / pending)" in the same
  colours, in both modes.
- The settings line names the mode ("Round by round" or "Available opponents"); the form gets a select
  "Rounds" with the hint "Round by round: a round starts when every game of the round before has ended.
  Available opponents: a game starts as soon as both engines are free."

## Acceptance criteria

1. A tournament created without `roundMode` has `round-by-round`; one created with `available-opponents` keeps
   it; an unknown value is refused with a 400 for `roundMode`; settings stored without the field read as
   `available-opponents`.
2. The mode can be changed before the start and not after it (409, as every setting).
3. Round by round: with four entries on two clients that allow two games each, the two games of round 1 start;
   when one of them ends, no game of round 2 starts; when the other ends, the games of round 2 start.
4. Round by round: a game of the released round that does not count (F04) is played again before the next round
   is released.
5. Round by round: an absent entry holds its round until the absence timeout withdraws it; then its games are
   forfeited and the next round starts.
6. Round by round: games of the released round that do not fit their clients' limits wait; no game of a later
   round starts in their place.
7. Round by round with an interrupted game waiting for a resume as the last open game of the round: with
   `overtime` 0 it is forfeited for the interrupting side at once and the next round starts; with `overtime` > 0
   the next round starts when the overtime runs out, or after the replacement game if it is resumed in time.
8. Round by round: after a restart in the middle of round 3 the replacement games of round 3 start first and
   no game of round 4 starts before round 3 is done.
9. Available opponents: the scheduler behaves as before F11 (the F09 scheduling tests pass unchanged).
10. Two tournaments, one in each mode, sharing clients: an engine waiting for the next round in the one plays in
    the other.
11. The compact column and the tournament header show the progress bar, the coloured label by mode and the
    legend; with 8 entries, 6 games done and 4 running in rounds 2, 4 and 5 it reads "Games: (6 / 4 / 18)" in
    available opponents mode, and "Round 2, Games: (1 / 3 / 0)" in round by round mode with round 2 at 1
    done and 3 running. Checked with a frontend test of the label and segments and with screenshots in light, dark and phone
    width in `verification.md`.
12. The rounds list shows "(completed / running / pending)" per round in the same colours; the settings line and the form show the
    mode.

## Decisions

- **Default round by round for new tournaments:** it is what most people expect from
  a round robin, and available opponents is a deliberate choice for speed. Old settings read as available
  opponents so that nothing changes under a running tournament.
- **The released round is derived, not stored:** it follows from the pairings, so restarts and replacement
  games need nothing new.
- **One progress component for both modes** with a label by mode, instead of two displays; completed green,
  running blue, pending grey, with the legend as coloured text (Peter, 2026-12-12).
- No ADR: the mode is an option of the existing scheduler (ADR 0019 stays as the rule for available opponents),
  easy to change later.

## Open questions

None. Peter merged the spec on 2026-12-12 with the three recommendations: round by round is the default for a
new tournament; `overtime` applies per round in round by round mode; the red `live` and `running` badges
become blue, so that running is blue everywhere and red is left to errors (the clock under 10 s stays red).
