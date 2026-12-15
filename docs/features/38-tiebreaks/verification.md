# F38: Selectable tiebreaks — verification

Built on branch `claude/project-thread-ryuz2h` (2026-12-15). `./gradlew build` green locally (JDK 25), CI on the pull
request.

| # | Criterion | How it was checked |
|---|---|---|
| 1 | Keys accepted; six, repeated or unknown keys refused with 400 `tiebreaks`; empty accepted | `StandingsTests.refusesMoreThanFiveOrRepeatedTiebreaks`; `TournamentApiTests` (unknown `lots`, repeated `wins` → 400 `tiebreaks`; `wins, buchholz` → 201). A knockout does not exist yet; dropping the setting there comes with F36. |
| 2 | Defaults per format; settings stored before F38 read as their format's default; old standings unchanged | `StandingsTests.settingsWithoutTiebreaksTakeTheirFormatsDefault`, `TournamentRepositoryTests.settingsStoredBeforeF38UseTheirFormatsTiebreaks`, `TournamentApiTests` (a request without tiebreaks gets SB, DE, W; an edit without them keeps the chosen ones); `StandingsTests.aRoundRobinStoredBeforeF38KeepsItsStandings` reads settings JSON as stored before F38 and checks places, SB, DE and wins against fixed values. |
| 3 | Definitions on hand-checked examples incl. bye, forfeit win, forfeit loss, withdrawn opponent, 2 games per encounter, 2 cycles | `StandingsTests.computesEveryTiebreakWithAByeAForfeitAndBlackGames` (bye, forfeit win; BH, BH-C1, MBH, PS, Koya, WB, GB) and `countsOneBuchholzTermPerEncounterAndAWithdrawnOpponentWithItsPoints` (2 games per encounter over two rounds as two cycles, a win with Black, forfeit losses, a withdrawn opponent, an encounter with one game on the board and one forfeit). Values worked out in the tests' comments. |
| 4 | Order: first separating tiebreak; DE only among those still tied; else shared | `StandingsTests.ordersByTheChosenTiebreaksInTheirOrder`, `theDirectEncounterTakesTheEntriesTiedOnEveryTiebreakBeforeIt`, `anEmptyListSharesEveryTieOnPoints`, and the existing DE tests. |
| 5 | API: columns and per-row values in order; old fields stay | `StandingsTests.showsTheDefaultTiebreaksOfARoundRobinAsColumnsWithTheirValues`; `TournamentApiTests` (`$.standings.tiebreaks[0].label` = `W`). `sonnebornBerger`, `directEncounter`, `wins` unchanged. |
| 6 | Table: one column per tiebreak, tooltips, deciding value emphasised | `lib/tiebreaks.test.ts` (formatting, deciding column, shared places, gauntlet tables); screenshots below (mocked API, 6 entries, BH-C1 · SB · W). |
| 7 | Build green, rules unchanged, nothing disabled | `./gradlew build` exit 0. |

Screenshots: [light](verification/standings-light.png), [dark](verification/standings-dark.png). In row 3 the
BH-C1 value is in the normal text colour (it put Obsidian below Berserk on equal points), in row 5 the SB value
(BH-C1 was equal); the rest are muted. Both colours are existing palette names (`text-foreground` by default,
`text-muted-foreground`).

Deviations: the separate *SB* and *Wins* columns of the table are replaced by the tiebreak columns (SB and W appear
when chosen, as by default). The first tiebreak column is always visible, the others from the wide layout on, as SB was.
An encounter counts as won by forfeit for Buchholz only if all its games were forfeits; one game on the board makes
it a played term (the spec does not say; this is the reading of "an encounter won by forfeit"). Only the chosen
tiebreaks are computed, so default standings cost what they cost before. Byes give a Buchholz term of the entry's own points in every format, including the sit-out round of an odd round robin;
since round robins do not use Buchholz by default, nothing existing changes.
