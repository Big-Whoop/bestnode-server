# F40: Tournament form

- **Status:** draft
- **Repositories:** server (web UI only; the API, the protocol and the client do not change)
- **Builds on:** F04 (the form, Create, Change), F05 (slots, invitations, open slots, visibility), F11 (round modes),
  F14 (Chess960), F15 (adjudication presets), F16 (tablebases), F17 (gauntlet, cycles, game count), F18 (rated), F19
  (books), F20 (games per engine at once), F21 (auto-join fill), F33 (queue), F34 (`startsAt`, series), Clone, and the
  delete rules of server PR 134 (ADR 0056).
- **Followed by:** F35 (time controls, [PR 125](https://github.com/Big-Whoop/bestnode-server/pull/125)), F36 to F39
  (Swiss and knockout, hardware classes, tiebreaks, DFRC, [PR 127](https://github.com/Big-Whoop/bestnode-server/pull/127)).
  Each adds its fields to the section named below when it is built. F35 is merged after this form (Peter,
  2026-12-14).
- **Mockups:** [new, dark](mockups/new-dark.png), [new, light](mockups/new-light.png), [change, dark](mockups/edit-dark.png),
  [change, light](mockups/edit-light.png). They show the form with the options of F35 to F39 already in it; mock data.

## Goal

Today's form is one long two-column grid of about 20 fields in no particular order, and the option specs add about 25
more, several of which only apply to one format. Afterwards a tournament owner creates or changes a tournament on one
page that is sorted into eight named sections, sees every setting and its consequence (game count, duration, engines
that cannot play) in a summary that stays in view, and can start from a template so that a sound tournament takes two
clicks. Peter chose this layout on 2026-12-15 ("A plus C's templates and lines" of the
[proposals](https://claude.ai/artifact/DsoX6LEZoiEX1qgmcwPdUS)).

## Scope

In:

- The page layout: name, template chips, eight section cards, a contents list on the left, a summary card on the
  right.
- One summary line per section, used in the section's header, in the contents list and in the summary card.
- Fields that do not apply are hidden, by format and variant.
- Templates: a fixed set shipped with the web UI, and "From one of mine…" (Clone from a list).
- The start choice of F34 in the form: now, at a time (`startsAt`), or as a series (where the user may create one).
- Change mode on the same page, with Delete (server PR 134's rules and confirmation).
- Errors placed in their section, the contents list and the summary; a warning before leaving with unsaved changes.
- Phone layout.

Not in:

- New settings or API: every field writes a setting that exists. The fields of F35 to F39 come with those features.
- Owners saving their own templates (open question 2).
- Changing a running tournament: as today, the form is for tournaments that have not started.
- The tournament page, the series page and the list pages.
- New colours: only existing palette tokens (ADR 0036).

## Behaviour

### Routes

The same routes as today: `/tournaments/new`, `/tournaments/{id}/edit`, `/tournaments/{id}/clone`. The series edit page
`/series/{id}/edit` and `/tournaments/{id}/recurring` (F34's provisional form) show this form too, with the start
section fixed on "Repeat as a series" (open question 5).

### Layout (desktop, 1024 px and wider)

Three columns, the middle at most 46 rem wide, centred:

1. **Contents list** (left, 13 rem, sticky): "← Tournaments" (or "← Back" to the tournament), then the eight section
   names, each with its summary line shortened to one line below it. A click scrolls to the section; the section in
   view is highlighted (`bg-muted`). A section with an error shows its error in `text-danger` instead of its summary
   line.
2. **Form** (middle): the title ("New tournament", "Change the tournament", "Clone the tournament") as the label of the
   name field, the template chips (new and clone only), then the eight section cards. Each card's header holds the
   section name and its summary line in `text-muted-foreground`.
3. **Summary card** (right, 17 rem, sticky): the game count large ("112 games"), entries and duration below it, every
   section's summary line, the errors (`bg-danger/10 text-danger`) and warnings (`bg-warning/10 text-warning`), then
   Create (or Save) and Cancel; in change mode Delete tournament below Save.

Between 640 and 1024 px the contents list is hidden and the summary card sits above the form. Below 640 px (phone)
the summary becomes a bar fixed at the bottom of the screen: the game count, the number of errors in `text-danger` and
Create; tapping the count opens the whole summary as a sheet.

### The sections and their fields

Fields that exist today keep their wording, limits and hints unless said otherwise. "(F3x)" fields appear when that
feature is built.

| Section | Fields | Hidden when |
|---|---|---|
| **Format** | Four format cards with pictograms (Round robin, Gauntlet, Swiss (F36), Knockout (F36)); games per encounter; cycles; round mode; Swiss: rounds (F36); knockout: games per match, games in the final, tiebreak pairs and their clock, Armageddon, third place (F36); variant (Standard, Chess960) | cycles in Swiss and knockout; round mode in Swiss ("A Swiss plays round by round" as a hint instead); games per encounter in knockout; Swiss and knockout fields in the other formats |
| **Entries** | The slot list: own engines and invited users in one list, each row with its kind, name, owner and client or "invited, picks an engine", a challenger mark (gauntlet), time odds in % (F35), remove; "Add one of my engines…" and "Invite a user…"; open slots; seeding (F36: by ranking, random, slot order, which enables dragging rows); "Fill free slots with auto-join engines" | challenger mark outside gauntlet; seeding outside Swiss and knockout; drag handles unless seeding is slot order |
| **Clock** | Today: time (s) and increment (ms) as now. With F35: "Clock" or "Time per move", the stage table (moves or "rest of the game", time, increment, remove), "+ Add a stage", quick picks (1+0.1, 3+2, 10+5, 40/5′, TCEC 120′/40 + 60′+15″), and a line with the estimate per side | |
| **Openings** | "Start positions from": Initial position, FEN list, Opening book, Chess960 numbers, DFRC pairs (F39); the fields of the chosen source as today (book, order, from line, at most plies; numbers; FENs); positions per round or pairing | Chess960 numbers and DFRC in standard chess; positions per when there is only the initial position |
| **Engines and hardware** | Hardware class (F37); MultiPV; games per engine at once; ponder | |
| **Adjudication** | Preset as segments: None, Fishtest, TCEC, Custom (choosing a field by hand switches to Custom); one row per rule with its switch, a summary in words and Change, which opens the rule's fields in place: draw rule, win rule, move limit, tablebases | tablebases while the server has none (as today) |
| **Standings** | Tiebreaks (F38) as ordered chips with remove and "+ add", the format's default named; Rated | tiebreaks in knockout |
| **Start and audience** | Start: "When I press Start", "At a time" (date and time in the browser's zone, with "in 3 days" below), "Repeat as a series" (the F34 rule fields: weekdays, times, zone, first and last date, opens before, late start allowance, wait for the previous one); the queue hint of F33 when the owner already runs a tournament or has a queue; who may watch; wait for followers | "Repeat as a series" for users who may not create a series (F34) |

The format cards are buttons in a radio group; the chosen one has `border-primary bg-primary/10` and its pictogram
`text-primary`, the others `border-border` and `text-muted-foreground`. Segments (start source, preset, start choice)
are a radio group with the chosen segment `bg-primary text-primary-foreground`.

Changing the format or the variant keeps today's one-time adjustments (gauntlet and Chess960 set 2 games per
encounter, a variant change clears the book). Hidden fields keep their values while the page is open but are not sent.

### Summary lines

`summaryOf(form)` in `lib/tournamentForm.ts` gives one line per section in words, for example:

| Section | Line |
|---|---|
| Format | "Round robin · 2 cycles · game pairs · Chess960" / "Swiss · 7 rounds · game pairs · standard chess" |
| Entries | "3 engines, 2 invited, 11 open slots, auto-join" |
| Clock | "3+2" / "40/120′, then 60′+15″" / "5 s per move" |
| Openings | "UHO 2024 8 moves, random, each pairing its own" / "Initial position" / "Chess960, drawn" |
| Engines and hardware | "4 threads · 1 GB · MultiPV 1 · no ponder" / "Open class · MultiPV 3 · ponder" |
| Adjudication | "None" / "Fishtest" / "TCEC, tablebases up to 6" / "Custom: draw, win, 200 moves" |
| Standings | "Rated · SB, DE, W" / "Not rated" |
| Start and audience | "When you press Start · everyone" / "Fri 18 Dec, 20:00 · signed-in users" / "Series: Mon–Fri 20:00" |

### Game count and duration

The count is today's `totalGames` (F17), with F36's upper bounds once built; above the maximum it is `text-danger`
with today's sentence. The duration line is "about 3 h 10 min if every round's games run at once": rounds × the
estimate of one game (both whole clocks and 60 moves per side, `estimateMs` of F27; F35's `timePerSide` once built).
With open slots it counts every slot as filled; "with open slots filled" is added then.

### Templates

Under the name, "Start from" with one chip per template; a click sets every setting the template names and leaves the
name, the slots, the open slots, auto-join and the start section as they are. The chip stays highlighted until a field
of a section the template set is changed. Templates live in `lib/templates.ts`; a template whose format or option is
not built yet is not shown.

| Template | Settings |
|---|---|
| Blank | today's defaults |
| Blitz round robin | round robin, game pairs, 1 cycle, round by round, 3+2, initial position, Fishtest adjudication, rated |
| Chess960 evening | round robin, Chess960, game pairs, drawn positions, 3+2, Fishtest adjudication, rated |
| Swiss evening (F36) | Swiss, default rounds, game pairs, 3+2, TCEC adjudication, Swiss tiebreaks, rated |
| Knockout cup (F36) | knockout, 2 games per match, 6 in the final, 2 tiebreak pairs, Armageddon, 5+3, TCEC adjudication, rated |
| Gauntlet | gauntlet, game pairs, 1 cycle, available opponents, 3+2, Fishtest adjudication, not rated |
| TCEC-style league | round robin, game pairs, 2 cycles, round by round, 30+3, TCEC adjudication (tablebases when the server has them), rated |

"From one of mine…" opens a list of the signed-in user's own tournaments (from `GET /api/tournaments`, `owner`), newest
first, with name, status and the format line; choosing one fills the form exactly like Clone does today (its engines
only if they are the user's, invited users kept), and the name becomes "*Name* (copy)" if the name field is empty.

Templates are shown on new and clone, not when changing a tournament.

### Change mode

- Title "Change the tournament", the status next to it ("Registering · 4 entries in", "Queued (2nd)").
- Save instead of Create; Delete tournament (`variant="outline"`, `text-danger`) under Save, shown to whoever server PR
  134 lets delete, with the same confirmation (`deleteQuestion`).
- A tournament that has started opens the tournament page instead (as today).

### Errors and leaving

- Client checks (`settingsOf`, `slotLacks`) run on every change, not only on Create: an error shows under its field,
  in its section's header line, in the contents list and in the summary card. Create stays enabled; pressing it with
  errors scrolls to the first one.
- A 400 from the server with a `field` is mapped to its field and section (`formField`, extended to the new sections).
- Engines that cannot play (MultiPV, ponder, variant, F37's class) show the reason on their row in `text-danger`,
  and one line per engine in the summary.
- Warnings that do not block Create show in the summary in `text-warning`, for example "Rated, but an entry has time
  odds: odds games are not rated" (F35) or "Starts in 3 days; registration stays open until then".
- Leaving the page (link, back, closing the tab) with changes not saved asks "Leave without saving?" (the browser's
  `beforeunload` for closing; the in-app router for links).

### Colours

Only existing tokens: `primary` for chosen cards, chips and segments, `danger` for errors, `warning` for warnings,
`muted` and `muted-foreground` for secondary text and the highlighted contents entry. Nothing in the form is running,
so no blue. `palette.test.ts` stays unchanged.

## Acceptance criteria

1. `/tournaments/new` shows the name, the template chips and the eight sections in the order of the table, a
   contents list on the left and a summary card on the right at 1600 px; at 800 px the summary above the form and no
   contents list; at 390 px a bottom bar with game count and Create.
2. Every setting the old form had is in its section with the same limits and hints. Each template, applied to an
   empty form with two engines, gives settings that pass `settingsOf` without problems and match the template table
   (vitest), and the server accepts them (one API test per template).
3. Hidden fields follow the table: cycles and round mode are absent for Swiss, games per encounter for knockout,
   seeding for round robin and gauntlet, tiebreaks for knockout, Chess960 sources in standard chess (vitest on the
   visibility function once F36 to F39 exist; for today's fields from the start).
4. `summaryOf` gives the lines of the summary table for the examples given there (vitest).
5. A template sets only the settings it names; name, slots, open slots, auto-join and start stay; templates of
   formats not built are not shown (vitest).
6. "From one of mine…" lists only the user's own tournaments, newest first, and fills the form like Clone.
7. Change mode: same page, Save, status in the header, Delete only for those PR 134 allows, its confirmation; no
   templates.
8. An error (for example an engine that cannot play, MultiPV 9, too many games) shows at its field, in its section
   header, in the contents list and in the summary, before Create is pressed; Create scrolls to the first error.
9. A 400 with a field from the server lands at that field.
10. Leaving with unsaved changes asks; leaving after Save or without changes does not.
11. The start section sets and clears `startsAt`; "Repeat as a series" creates a series (admins, or users when allowed),
    and is not offered to others.
12. `palette.test.ts` passes unchanged; no colour literal is added.
13. Screenshots of new and change, dark and light, at 1600 px and 390 px are in `verification.md`.

## Decisions

- One page, not steps: the owner sees settings that depend on each other side by side (hardware class and the engine it
  rules out), and create and change are the same page (Peter, 2026-12-15).
- Templates are code in the web UI, not data on the server: they are a starting point, and nothing stores which template
  was used. No ADR; easy to move to the server when owners get their own templates.
- No API change. The form still sends the whole `TournamentSettings`.

## Open questions

1. **Templates.** Recommendation: the fixed set above plus "From one of mine…"; own templates later. Alternative: owners
   save their own templates now (needs storage and an API).
2. **Where time odds are set (F35).** Recommendation: a percentage on each entry's row in Entries, since odds belong to
   an entry. Alternative: a separate odds list under the clock.
3. **Hardware class placement (F37).** Recommendation: in Engines and hardware, with a ruled-out engine shown on its
   Entries row and in the summary. Alternative: next to the entries list.
4. **Duration line.** Recommendation: "about … if every round's games run at once", a lower bound from rounds × one
   game's estimate. Alternative: no duration, only the game count.
5. **Series in the same form.** Recommendation: the series edit page and F34's provisional "make recurring" page use this
   form with the start section fixed on "Repeat as a series", so a series template has every setting. Alternative: keep
   F34's separate pages and offer only "When I press Start" and "At a time" here.
