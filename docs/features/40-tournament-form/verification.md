# F40: Verification

- **Pull requests:** server #137
- **Built by:** Claude (project thread "Propose new create and edit tournament form")
- **Reviewed by:** a second Claude agent (see the pull request)

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Name, template chips, eight sections, contents left, summary right at 1600 px; summary above the form without contents at 640 to 1024 px; bottom bar with count and Create at 390 px | screenshots `new-filled-*-1600.png`, `new-filled-dark-390.png`, `phone-summary-*-390.png`; Playwright run against a local server (yolo) | pass |
| 2 | Every old setting in its section with the same limits and hints; each template gives settings that pass `settingsOf` and match the table, and the server takes them | `formSections.test.ts` "templates … give settings the server takes", "set only what they name", "the templates the server test creates"; `TournamentTemplatesTests` (one tournament per template, from the shared `tournament-templates.json`) | pass |
| 3 | Hidden fields follow the table (for today's fields: challenger only in a gauntlet, positions per not with one initial position, Chess960 numbers only in Chess960, tablebases only when the server has them or the rules use them) | `formSections.test.ts` "shows only the fields that apply"; screenshots | pass |
| 4 | `summaryOf` gives the lines of the table | `formSections.test.ts` "says every section in one line", "names the adjudication preset, the book and the start" | pass |
| 5 | A template sets only what it names; templates of formats not built are hidden | `formSections.test.ts` "set only what they name", "offer no template of a format not built yet" | pass |
| 6 | "From one of mine…" lists the user's own tournaments, newest first, and fills the form like Clone | code review of `PickOwn` (filters `owner`, sorts by `createdAt`, fills with `formOf(settings, {owner})` as Clone) | pass |
| 7 | Change mode: same page, Save, status, Delete only where PR 134 allows, its confirmation, no templates | `edit-*-1600.png`; Playwright: Delete asked "Delete Flow …? This cannot be undone.", went to `/tournaments`, the tournament answered 404 | pass |
| 8 | Errors at the field, the section header, the contents list and the summary before Create; Create scrolls to the first | `new-filled-light-1600.png` (MultiPV 9 in all four places) | pass |
| 9 | A 400 with a field lands at that field | `new-refused-dark-1600.png` ("no such user: anna, jonas" at the slots, Entries header, contents and summary) | pass |
| 10 | Leaving with unsaved changes asks; after Save it does not | Playwright: Back after a change asked "Leave without saving?"; Save navigated without asking | pass |
| 11 | The start section sets and clears `startsAt`; a series is created by those who may | Playwright: created with a start time (`startsAt` 2026-12-16T20:00:00Z), changed to "When I press Start" and saved (`startsAt` null); Make recurring created a series and `/series/{id}/edit` opened it in this form (`recurring-light-1600.png`, `series-edit-dark-1600.png`); in change mode "Repeat as a series" is not offered | pass |
| 12 | `palette.test.ts` unchanged and passing | `./gradlew build` | pass |
| 13 | Screenshots of new and change, dark and light, 1600 px and 390 px | `screenshots/` | pass |

`./gradlew build` passed locally (Java 25).

## Deviations from the spec

- **Clock quick picks** (1+0.1, 3+2, 5+3, 10+5, 30+3) are in the Clock section already; the spec listed quick picks
  with F35. They only fill today's two fields.
- **Start positions** are offered as Initial position (in Chess960: Drawn at the start), Chess960 numbers, FEN list and
  Opening book; DFRC pairs come with F39.
- **Seeding, hardware class, time odds, stages** are not shown: their backends come with F35 to F37 and F39, as the
  spec says.
- **Tiebreaks (F38)** came in a follow-up pull request after F38 was built: ordered chips in Standings with move left,
  remove and "+ add", the format's default named until the owner changes it, and "Back to the default"
  (`screenshots/tiebreaks-light.png`). The form always sends the list, since a change without it keeps the ones chosen
  before; a stored default reads as the default again, so that it follows a change of format; a clone keeps a choice.
  Checked by `tournamentForm.test.ts`, `tiebreaks.test.ts`, `TournamentTemplatesTests` and a Playwright run (chosen
  SB, BH, W stored, kept in a clone, "Back to the default" stored SB, DE, W).
- **Series pages:** `/tournaments/{id}/recurring` and `/series/{id}/edit` now open this form with the start section
  fixed on "Repeat as a series" (answer 5); F34's separate recurrence form is gone, its fields live in
  `RecurrenceFields`.
- **Warnings** today: fewer than two entries, and a start time ("Starts by itself in 4 days; entries stay open until
  then."). The F35 odds warning comes with F35.

## Notes for later features

- Each option feature adds its fields to its section in `TournamentFormPage.tsx`, its line to `summaryOf`, its fields
  to `sectionOf`/`shownFields`, and, for a new format, a card to `FORMAT_CARDS` and a pictogram to `FormatIcon`.
- New templates (Swiss evening, Knockout cup with F36) go into `lib/templates.ts`; regenerate
  `server/src/test/resources/tournament-templates.json` from `settingsOf(applyTemplate(…, 0))` so that the frontend
  test and `TournamentTemplatesTests` agree.
- The duration line is a lower bound (rounds × `estimateMs`); F35 replaces `estimateMs` by `timePerSide`.
- **`summaryOf`** lives in `lib/formSections.ts` with the other section helpers, not in `lib/tournamentForm.ts`.
- **Too many games** shows in red in the summary but does not block Create, as in the old form: the server checks
  its own (configurable) limit at the start, and open slots may never fill.

## Review

A second agent reviewed the pull request. Fixed after it: server errors for fields of no section (`rule`,
`maxParallel`, `gamesPerEncounter`, `followWaitSeconds`) now land at their field or in the summary; server errors clear
when the form changes; the name error is in the summary and the phone bar count; on a phone the sheet holds Cancel and
Delete and the bar says Save when changing; "Chess960 numbers" falls back to the initial position in standard chess and
a template or pick resets the openings and adjudication choices; Custom stays chosen in the adjudication presets; the queue status reads
"Queued (2nd)"; the old hints of the form and the series form are back; the templates test uses an owner of its own.
