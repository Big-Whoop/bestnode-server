# F36: Swiss and knockout

- **Status:** approved; part 1 (Swiss) built, part 2 (knockout) open
- **Repositories:** server (the spec lives here), client (two more values in the auto-join format list). The protocol
  does not change: `AutoJoin.formats` are strings that the server names.
- **Builds on:** F04 (tournaments, standings), F05 (slots), F11 (round modes), F14 (Chess960 positions), F17 (format,
  games per encounter, cycles, `max-games`, ADR 0029), F18 (ratings and rankings of setups), F19 (positions per round
  or encounter), F21/F30 (auto-join at the start), F24 (admin pause), F06 (replacement games). Interacts with F35
  (time controls, specified in parallel) for the time control of tiebreak games, and with F38 (selectable tiebreaks,
  specified with this one) for the order of the Swiss standings.

## Goal

Today a tournament is a round robin or a gauntlet: every pairing is known at the start, and with many entries the
schedule explodes (32 entries are 496 encounters). Regular events for fun need two more formats, which every
engine community knows from TCEC and from human chess:

- **Swiss:** many entries, few rounds. Each round pairs entries with the same score, nobody meets the same opponent
  twice, and after 7 rounds a field of 40 has a clear top, in 140 encounters instead of 780.
- **Knockout (cup):** entries play matches in a bracket, the winner goes on, the loser is out. A tied match is
  decided by **tiebreak games**, faster, until one side leads, and in the end by one **Armageddon** game. The final
  is the event everyone follows.

Both are made for an evening or a weekend: "Friday Swiss, 7 rounds, 3+1" or "the 32-setup cup".

## Scope

In:

- Two new `format` values, `swiss` and `knockout`, and their settings: rounds of a Swiss, games of a knockout match,
  tiebreak games, Armageddon, third-place match.
- **Seeding** for both: by the setups' ranking (F18), at random, or in the order of the slots.
- Swiss pairing by weighted matching: no repeat pairings, equal scores first, colours balanced, one bye per round
  when the number is odd.
- The knockout bracket with byes for the top seeds when the number of entries is no power of two.
- Pairings created round by round (Swiss) and match by match (knockout) while the tournament runs, stored, so that a
  restart continues them.
- API and stream: the bracket, the Swiss round pairings, the final places.
- Web UI: bracket view and Swiss standings on the tournament page; the settings line and the list.

Not in:

- **The tournament form.** It will be designed again as a whole once the specs of the open tournament settings
  stand (Peter, 2026-12-14). This spec defines settings, API and behaviour only; the form shows the new settings
  in whatever way that redesign decides.
- Double elimination, round robin groups before a knockout (a "group stage"), Swiss followed by a knockout final:
  each would be its own feature; the owner can run them as two tournaments.
- FIDE-certified pairings (the Dutch system of the FIDE handbook, C.04.3): engines do not need a federation's
  rules, and the rules are hundreds of lines of special cases. See "Decisions".
- Selectable tiebreaks for the Swiss standings: F38. Here the Swiss standings use F38's Swiss defaults; until F38 is
  built they use points, Buchholz cut 1, Buchholz, Sonneborn-Berger, wins (see "Standings").
- Cycles in a Swiss or knockout: `cycles` stays 1 (a second Swiss is a second tournament).
- Changing the format or its settings of a running tournament: only before the start, like every setting.

## Behaviour

### Settings

| Setting | Values | Default |
|---|---|---|
| `format` | `round-robin`, `gauntlet`, `swiss`, `knockout` | `round-robin` |
| `seeding` | `ranking`, `random`, `slots` | `ranking` |
| `swiss.rounds` | 1 to 30, at most entries − 1 | ⌈log₂ entries⌉ + 2, at most entries − 1 |
| `knockout.matchGames` | 1 to 20 | 2 |
| `knockout.finalGames` | 1 to 40, or none for `matchGames` | none |
| `knockout.tiebreak.pairs` | 0 to 5 | 2 |
| `knockout.tiebreak.timeControl` | a time control as the tournament's | a quarter of the base time, the same increment |
| `knockout.armageddon` | true, false | true |
| `knockout.thirdPlace` | true, false | false |

- `gamesPerEncounter` (F17) applies to a Swiss: 1 game, or 2 with colours swapped from the same position, as TCEC's
  Swiss plays game pairs. In a knockout it is ignored; `matchGames` says how a match is played.
- `cycles` must be 1 in a Swiss and a knockout (400 `cycles`). The challenger mark (F17) is dropped on save, as in a
  round robin.
- `roundMode` (F11): a Swiss always plays **round by round**, because a round's pairings need the results of the
  round before; the setting is stored as `round-by-round` and a request with `available-opponents` gets a 400
  `roundMode` "a Swiss plays round by round". A knockout honours both modes (see "Knockout schedule").
- `swiss` and `knockout` are objects in the settings JSON, present only with their format; settings of another format
  carry neither (they are dropped on save, as the challenger mark is).
- `rounds` above entries − 1 is only known at the start: the start then plays entries − 1 rounds and the tournament
  page says so ("7 rounds asked, 5 entries: 4 rounds").

### Seeding

Both formats need an order of the entries at the start: Swiss round 1 and the colours of the bye, the knockout
bracket.

- `ranking`: by the setup's rating in the ranking of the tournament's variant (F18 part 2), highest first. Entries
  without a rating (new or provisional setups count with their provisional rating; no rating at all) follow, in a
  random order.
- `random`: one random order.
- `slots`: the order of the slots in the settings, the owner's own seeding; open slots and auto-joined entries
  follow in the order they joined.

The random part uses a seed logged at INFO with the resulting order, as F21 does. The **seed number** of each entry
(1 = top) is stored with the entry and shown in the standings and the bracket.

### Swiss

**Rounds.** `swiss.rounds` rounds of encounters. Each round's pairings are made when the round before is done (the
first at the start) and stored at once as the pending pairings of that round. Labels stay `round.board.game`;
boards are numbered by the higher score of the pair, then the higher seed.

**Pairing.** Among the active entries (withdrawn ones are no longer paired), one pairing is chosen that minimises,
in this order of weight:

1. **No repeat**: two entries that met before meet again only if no pairing without a repeat exists (possible
   only late in a small field).
2. **Score groups**: the sum over all pairs of the squared score difference, so that equal scores meet and a pair
   one point apart is preferred to two pairs half a point apart.
3. **Colours** (1 game per encounter only): whoever has had White more often gets Black; nobody gets the same
   colour three times in a row unless no other pairing exists. With 2 games per encounter colours are balanced by
   the pair itself and this criterion falls away.
4. **Seeds within a score group**: the top half of a score group meets the bottom half (1 against n/2 + 1, as in
   every Swiss), measured as the distance from that ideal.

This is one minimum-weight perfect matching on the complete graph of the active entries, each edge weighted by the
criteria above with weights that keep their order (a repeat costs more than any score difference, and so on). It is
computed with a blossom algorithm (JGraphT's `KolmogorovWeightedPerfectMatching`, LGPL 2.1 / EPL 2.0), O(n³), so a
field of 64 is paired in milliseconds. The same results and seeds always give the same pairing.

**Bye.** With an odd number of active entries, the entry with the lowest score that has had no bye yet sits out,
lowest seed first among equals; that is a matching with one "bye" node whose edges carry the same criteria. A bye
scores the points of a won encounter (1, or 2 with 2 games per encounter) once per entry; a second bye scores
nothing (only when every entry has had one). A bye is listed in the round as today and counts as no game, no win and
no opponent for Sonneborn-Berger and Buchholz (F38 says how a bye enters those).

**Colours in round 1** follow the seed: in board k the higher seed has White when k is odd.

**Positions.** The rules of F17 and F19 apply unchanged: position number p per round (or per encounter with F19's
`positionsPer` `encounter`); F14's drawn positions stay secret until the round's first game starts. Since pairings
of a later round are not known in advance, nothing can be prepared anyway.

**Late entries and withdrawals.** Entries are fixed at the start (F04); auto-join fills slots at the start (F21).
A withdrawn entry's games still pending in the current round are forfeited to the opponent (F04), and it is not
paired in later rounds. An entry that is away (F12) is paired as usual; it only loses on its clock.

**Interrupted games and pauses.** A round is done when all its pairings are done, replacement games included (F06,
F11). F24's pause holds the next round's pairing: it is made when the tournament resumes and the round before is
done.

**End.** After the last round the tournament is finished. The winner is the first of the standings.

### Knockout

**Bracket.** With n entries the bracket has 2^k slots, 2^k the smallest power of two ≥ n. The 2^k − n top seeds get a
**bye** in round 1 and enter round 2 directly. Seeds are placed in the standard bracket order (1 v 16, 8 v 9, 5 v 12,
4 v 13, … for 16), so that seeds 1 and 2 can only meet in the final. The bracket is fixed at the start and stored:
every match has a number, its two feeders (entries or earlier matches) and the match its winner moves to.

**A match** is `matchGames` games between two entries (`finalGames` in the final): the games are played in pairs
from the same position with colours swapped, the higher seed with White in the first game; an odd last game has
the higher seed with Black. A match is decided as soon as one side cannot be caught any more (3–1 after 4 of 6
games ends it; the remaining games are not played and are marked "not needed").

**Tiebreaks.** A match that is tied after its games goes to tiebreak games:

1. Up to `tiebreak.pairs` **pairs** of games at `tiebreak.timeControl`, each pair from a new position with colours
   swapped. After each pair the side ahead wins the match.
2. Still tied, and `armageddon` on: one **Armageddon** game at the tournament's time control (or the tiebreak one if
   there were tiebreak pairs): a draw counts as a win for Black. The colours are drawn with the logged seed. With
   F35's time odds, Armageddon gives White 25 % more time (open question 3); without F35, both have the same clock.
3. Still undecided (`armageddon` off and the pairs used up): the higher seed goes on. The match is shown as "won on
   seed".

Tiebreak games are games like any other: stored, streamed, followed, adjudicated by the tournament's rules, in the
PGN with `[Round "2.3.5"]` and `[Event "… tiebreak"]`, and counted for the ratings (F18) at their own time control.
An Armageddon game counts for the ratings with its board result (a draw is a draw), only the match gives the win to
Black.

**Forfeits.** A withdrawn entry loses all its remaining games of its match by forfeit (F04), so its opponent goes
on; an entry withdrawn before its next match is drawn loses that match without a game.

**Third place.** With `thirdPlace` the two losers of the semi-finals play a match like the final.

**Knockout schedule.** The games of a match are pairings with label `round.match.game` (round 1 = first bracket
round; tiebreak games continue the game numbers). A match's pairings are created when both its entries are known.

- **Round by round:** a bracket round starts when every match of the round before is decided.
- **Available opponents:** a match starts as soon as both its entries are known, so one half of the bracket can be
  ahead of the other. F11's two-rounds look-ahead (ADR 0044, since superseded by 0067) does not apply: a match can start only when its feeders
  are decided anyway.

The games of one match are played one after another: the next game starts when the one before ends, so that the
match can end early and the tiebreaks know the score. Matches of a round run in parallel, within the clients' limits
as every game.

**End.** The tournament is finished when the final (and the third-place match) is decided.

**Places.** 1 the winner, 2 the finalist, 3 and 4 the semi-finalists (or 3 and 4 from the third-place match), then
shared places per round of elimination: 5–8, 9–16 and so on. Within a shared place entries are listed by seed.

### Games, limits and estimates

- `max-games` (F17) is checked with an upper bound: a Swiss plays rounds × ⌊n/2⌋ × `gamesPerEncounter`; a knockout
  at most (n − 1 + thirdPlace) × (`matchGames` + 2 × `pairs` + 1), the final with `finalGames`.
- F27's cutoff and F33/F34 work on games and need nothing new. F21's `maxGames` criterion is checked against the
  most games one entry can play: rounds × `gamesPerEncounter` in a Swiss, rounds of the bracket × the longest match
  in a knockout.
- Auto-join (F21) offers the formats `swiss` and `knockout` in the client's format criterion; an engine whose
  criteria name formats joins only the named ones, as today. Older clients that name formats do not join them.

### Standings and views

**Swiss standings.** One table ordered by points, then the tiebreaks (F38's Swiss defaults: Buchholz cut 1,
Buchholz, Sonneborn-Berger, direct encounter, wins; until F38 these are fixed). Each row also shows the seed and the
opponents round by round: "R1 +12w (1) R2 =5b (1½) …" in the crosstable, which for a Swiss is this round-by-round
table instead of the all-against-all grid.

**Knockout.** No points table: the tournament page shows the **bracket**, round by round from left to right, each
match with the two names, seeds, the score ("1½–½"), tiebreaks in brackets ("2–2 (1½–½)"), "A" for an Armageddon
decision and the match's games as links. A running match is marked as running in F11's blue (an existing palette
name, no new colour). Below the bracket the final places.

`TournamentView` gains `seeds` (entry → seed number) and, for a knockout, `bracket`: a list of matches
`{match, round, feeders, entries, score, tiebreakScore, decidedBy: games|tiebreak|armageddon|seed|forfeit, winner,
pairings}`. `StandingsView` gains `place` ranges for a knockout ("5–8"). The tournament stream (F04) sends the
changed match with every result, and the new round's pairings when a Swiss round is paired.

**Progress (F11).** A Swiss shows one segment per round like a round robin; rounds not yet paired are grey.
A knockout shows one segment per bracket round; the label reads "Quarter-finals: 2 of 4 matches decided".

**Settings line and list.** "Swiss · 7 rounds · 2 games"; "Knockout · 32 · 2 games, final 4 · 2 tiebreak pairs ·
Armageddon".

### Persistence

A Flyway migration (next free version) adds:

- `entry.seed` (smallint, null for formats without seeding);
- a table `knockout_match` (tournament, match number, round, feeder a/b as entry or match, entry a/b, winner,
  decided_by), filled at the start;
- `pairing.match` (nullable reference) and `pairing.kind` (`game`, `tiebreak`, `armageddon`), null for older rows.

Swiss pairings need no new table: each round's pairings are ordinary pairings, created when the round is paired.
Pairing a round and storing it is one transaction, so a restart either has the round paired or pairs it again from
the same results; the matching is deterministic, so the outcome is the same.

## Acceptance criteria

1. Settings: `swiss` and `knockout` are accepted with their defaults; `cycles` 2 in either is refused with a 400
   naming `cycles`; a Swiss with `available-opponents` is refused naming `roundMode`; the objects of another format
   are dropped on save; out-of-range values are refused with the field named.
2. Seeding: `ranking` orders by the setups' ratings of the variant, unrated setups after them in the logged random
   order; `random` and `slots` as described; the seed is stored and shown.
3. Swiss pairing (unit tests, generated fields of 3 to 64 entries and up to entries − 1 rounds): no repeat pairing
   while one without repeat exists; within score groups top half meets bottom half in round 1; colour differences
   stay within ±2 and no three equal colours in a row while avoidable; one bye per round for an odd field, never a
   second bye for an entry while another has none; the same inputs give the same pairing.
4. A Swiss of 9 entries over 4 rounds is paired round by round, each round only when the one before is done, the
   bye scores the points of a won encounter and counts no game; a withdrawn entry is no longer paired.
5. Knockout bracket: for 5 to 33 entries the top seeds get the byes, seeds 1 and 2 are in different halves, 1 and
   4 meet at the earliest in the semi-final (for 4 or more entries).
6. Match decisions: a match of 2 games won 1½–½ ends after 2; a match of 6 ends as soon as it is decided and marks
   the rest "not needed"; a tie goes to tiebreak pairs at their time control, then Armageddon (a draw wins for
   Black), then the higher seed when Armageddon is off; each case in a test with prepared results.
7. Knockout scheduling: in round by round mode round 2 starts only when round 1 is decided; with available
   opponents a match starts as soon as both its entries are known; games of a match are played one after another.
8. Forfeits: a withdrawn entry loses its match, the opponent goes on.
9. Restart: a Swiss whose round was paired and a knockout with matches in every state continue after a server
   restart with the same pairings (embedded database).
10. Places: a knockout of 8 lists 1, 2, 3–4 (or 3 and 4 with `thirdPlace`), 5–8; a Swiss orders by points and the
    Swiss tiebreaks.
11. `max-games` refuses a knockout or Swiss above the limit with the upper bound in the message.
12. Auto-join: an engine whose criteria name only `round-robin` does not join a Swiss; one with `swiss` does; the
    client's format list offers both new values.
13. Views: the bracket and the Swiss round table render from the API (Vitest for the logic, screenshots in light and
    dark in `verification.md`); the stream sends match changes.
14. By hand: a Swiss of 7 fake or real engines over 3 rounds and a knockout of 6 with one tiebreak, followed to the
    end in the browser; described in `verification.md`.
15. `./gradlew build` is green in CI, ArchUnit rules unchanged or added to, no test disabled.

## Decisions

- **Swiss pairing by weighted matching instead of the FIDE Dutch rules** (ADR 0054). The FIDE rules are made for
  human events with norms and appeals; their implementations (JaVaFo, bbpPairings) are closed or native programs,
  and the server starts no processes. A minimum-weight perfect matching with ordered criteria gives the properties
  that matter (no repeats, equal scores, balanced colours, deterministic) in a few dozen lines on a known library.
  (Lichess runs bbpPairings as a program next to its server, which BestNode's server may not do.)
- **Pairings are made while the tournament runs**, stored per round (Swiss) or per match (knockout). The bracket
  itself is fixed at the start, so that everyone can see the path of each seed.
- **A Swiss is always round by round**; a knockout can play available opponents, since a match depends only on its
  own feeders.
- **Tiebreaks before Armageddon before seed**: the board decides as long as possible; Armageddon guarantees an end.
- **Seeding by the ranking** by default: the ranking of setups (F18) is what BestNode is about, and seeding by it
  keeps the strongest setups apart until late.

## Open questions

Peter answered them on 2026-12-15: every recommendation below is taken, and the build follows it.

1. **Swiss pairing system.** Recommendation: our own weighted matching (above), documented as "BestNode Swiss",
   not FIDE Dutch. Alternative: port the Dutch rules, weeks of work for the same feel in an engine event.
2. **Bye value in a Swiss.** Recommendation: a won encounter (1 point, or 2 with game pairs), once per entry, not
   counted as a game or win. Alternative: half the points (FIDE's "half-point bye" is for requested byes).
3. **Armageddon.** Recommendation: on by default, colours drawn, a draw wins for Black, White gets 25 % more time
   once F35's time odds exist and the same clock before. Alternatives: White chooses nothing and the higher seed
   gets Black; or no Armageddon by default and "won on seed".
4. **Default match length.** Recommendation: 2 games (one pair) per match, the final as long as the others unless
   `finalGames` says more; 2 tiebreak pairs at a quarter of the base time. TCEC's cup plays 8 games per match;
   for an evening event 2 is enough.
5. **Seeding default.** Recommendation: `ranking`; for a new server without ratings it is random anyway.
6. **Swiss rounds default.** Recommendation: ⌈log₂ n⌉ + 2 (7 rounds for 20 to 32 entries), so that one clear winner
   is likely.
7. **Knockout games one after another.** Recommendation: yes, so that a match ends as soon as it is decided and the
   tiebreak games know they are needed. The alternative, all games of a match at once, is faster with F20's
   parallel games but plays games that are not needed.
