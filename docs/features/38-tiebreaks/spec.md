# F38: Selectable tiebreaks

- **Status:** built (the Swiss and knockout rows of the defaults come with F36)
- **Repositories:** server only. The protocol and the client do not change.
- **Builds on:** F04 (standings: points, Sonneborn-Berger, direct encounter, wins, shared places), F17 (gauntlet
  groups, games and percentage), F36 (Swiss and knockout, specified with this one).

## Goal

Today the order of entries with equal points is fixed: Sonneborn-Berger, then direct encounter, then wins, then a
shared place. That is right for a round robin, but a Swiss needs Buchholz, and owners have their own taste: TCEC
breaks ties differently from a club, and "most wins first" rewards the brave engine. Afterwards the owner chooses
**which tiebreaks apply, in which order**, from a list of the common ones, and every standings table shows each chosen
tiebreak as a column, so that everyone sees why one entry is above the other.

## Scope

In:

- A tournament setting `tiebreaks`: an ordered list of up to five tiebreaks from a fixed set.
- Defaults per format, equal to today's order for round robin and gauntlet, so existing tournaments look the same.
- Exact definitions of every tiebreak, with byes, forfeits, withdrawn entries and games per encounter.
- Standings API and the standings table with one column per chosen tiebreak.

Not in:

- **The tournament form.** It will be designed again as a whole once the specs of the open tournament settings stand
  (Peter, 2026-12-14). Here only the setting, API and behaviour.
- **Playoff games** for a tie on first place: the tiebreak games of F36's knockout could do it later, as its own
  feature (open question 4).
- Random draws ("lots") as a tiebreak: a place that no result separates stays shared.
- Tiebreaks in a knockout: the bracket decides the places (F36).
- Elo estimates (F18) are not a tiebreak: they follow from the same results and are shown as they are.

## Behaviour

### The tiebreaks

Each has a key (API), a short label (column header) and a full name (header tooltip). For each entry, over its
counted encounters: games played on the board and forfeits (F04); byes and games that do not count are left out
unless the definition says otherwise. "Points" are an entry's points in the tournament, as in the standings.

| Key | Label | Definition |
|---|---|---|
| `sonneborn-berger` | SB | Sum over every game of the opponent's points × the entry's score in that game (1, ½, 0), forfeits included. Today's definition. |
| `direct-encounter` | DE | Points in the games among the entries tied on everything before, only if all of them met equally often; otherwise it does not separate them. Today's definition. |
| `wins` | W | Games won on the board; forfeits do not count. Today's definition. |
| `wins-black` | WB | Games won on the board with Black. |
| `games-black` | GB | Games played on the board with Black (more is better, as in FIDE Swiss rules). |
| `buchholz` | BH | Sum of the points of every opponent met, one term per encounter. |
| `buchholz-cut-1` | BH-C1 | Buchholz without the lowest term. |
| `median-buchholz` | MBH | Buchholz without the lowest and the highest term. |
| `progressive` | PS | Sum of the entry's running score after each of its rounds (1, 1½, 2½ … adds up to 5). Rounds in which it sat out add its unchanged score. |
| `koya` | KS | Points against the entries that scored at least half of their possible points. |

**Buchholz terms.** Each encounter gives one term: the opponent's points. With 2 games per encounter or many cycles
an opponent met several times gives one term per encounter. A **bye** or an encounter the entry **won by forfeit**
gives a term equal to the entry's own points (the opponent "is as strong as the entry"), and these terms are the
first ones cut by `buchholz-cut-1` and `median-buchholz`. An encounter **lost by forfeit** gives the opponent's
points as usual. A **withdrawn** opponent counts with the points it had at the end.

**Direct encounter** keeps F04's rule, including the condition that all tied entries met equally often. In a gauntlet
group (F17) and often in a Swiss the tied entries never met; then it does not separate them and the next tiebreak
decides.

**Order.** Entries are ordered by points, then by each chosen tiebreak in turn (higher first), then the place is
shared. A tiebreak that does not separate the tied entries passes them on to the next one; direct encounter is
evaluated on the entries still tied at that point, as today.

### The setting

`tiebreaks`: a list of 0 to 5 distinct keys, in order. Empty means points only, ties shared. A repeated or unknown key
is refused with 400 naming `tiebreaks`. In a knockout the setting is dropped on save.

**Defaults** when a request leaves it out:

| Format | Default |
|---|---|
| round robin | `sonneborn-berger`, `direct-encounter`, `wins` (today's) |
| gauntlet | `sonneborn-berger`, `wins` (today's, direct encounter is never possible within a group) |
| Swiss (F36) | `buchholz-cut-1`, `buchholz`, `sonneborn-berger`, `direct-encounter`, `wins` |
| knockout (F36) | none (the bracket decides) |

Settings stored before F38 have no `tiebreaks` and read as the default of their format, so a finished tournament
shows the same standings as before.

Like every setting it can be changed until the start (open question 1).

### Standings API

`StandingsView` gains `tiebreaks`: the keys in order, with label and name, so the UI needs no table of its own. Each
row gains `tiebreaks`: the values in the same order (numbers; direct encounter `null` where it does not apply, as
today). The existing fields `sonnebornBerger`, `directEncounter` and `wins` stay, so older pages and scripts keep
working.

### Standings table

One column per chosen tiebreak after the points, headed by the label with the full name as tooltip, values with up
to two decimals (halves as ½). The tiebreak that decided between a row and the row above is shown in the normal text
colour, the others muted, both existing palette names (no new colour), so that "why is B above C" can be read at a
glance. A shared place shows the same number, as today.

## Acceptance criteria

1. Settings: every key is accepted; six keys, a repeated or an unknown key are refused with 400 naming `tiebreaks`;
   an empty list is accepted; a knockout drops the setting.
2. Defaults: a request without `tiebreaks` gets its format's default; settings stored before F38 read as the default
   of their format; the standings of a finished round robin before and after the upgrade are equal (stored test
   data).
3. Definitions (unit tests on prepared result sets): each tiebreak computes the values of a hand-checked example,
   including a bye, a forfeit win, a forfeit loss, a withdrawn opponent, 2 games per encounter and 2 cycles.
4. Order: entries tied on points are separated by the first tiebreak that separates them; direct encounter only
   among those still tied and only if they met equally often; ties after all of them share the place.
5. API: `tiebreaks` keys and per-row values in setting order; the old fields still present.
6. Table: one column per tiebreak, tooltips with the full name, the deciding value emphasised; Vitest for the logic,
   screenshots in light and dark in `verification.md`.
7. `./gradlew build` is green in CI, ArchUnit rules unchanged or added to, no test disabled.

## Decisions

- **A fixed set, chosen and ordered by the owner.** Every tiebreak in the set has one definition here; a formula
  language would be powerful and unreadable.
- **Today's order stays the default**, so nothing existing changes.
- **Unplayed encounters count as an opponent with the entry's own points** in Buchholz: simple, explainable, and it
  neither rewards nor punishes a bye. FIDE's current rules use a similar "own score" idea; BestNode does not copy
  their special cases.

## Open questions

Peter answered them on 2026-12-15: every recommendation below is taken, and the build follows it.

1. **When tiebreaks can change.** Recommendation: only before the start, like every setting, so that the leader does
   not change by an edit. Alternative: until the tournament finishes, since the order is computed from the results
   and nothing is stored.
2. **Swiss default.** Recommendation: Buchholz cut 1, Buchholz, Sonneborn-Berger, direct encounter, wins, close to
   FIDE's usual order.
3. **The set.** Recommendation: the ten above. Should "most games with Black" stay (meaningful only in a Swiss with
   single games), or should an Elo performance be added?
4. **Playoff for first place.** Recommendation: not in this feature; later the owner could choose "playoff" as the
   last step for a tie on first place, played with F36's tiebreak games.
