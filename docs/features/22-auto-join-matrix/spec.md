# F22: Auto-join matrix

- **Status:** draft
- **Repositories:** client (the spec lives here, in server)
- **Builds on:** F10 (client web UI), F21 (auto-join criteria per engine). No protocol change, no server change.

## Goal

F21 put each engine's auto-join criteria into that engine's dialog on the Engines page. With several engines,
setting them up means opening one dialog after the other, and nobody sees how the engines compare: which one joins
blitz, which one only Peter's tournaments, which one is off. "Das Autojoinen an jeder einzelnen Engine zu
konfigurieren ist unübersichtlich" (Peter, 2026-12-14). Afterwards the client web UI has a tab **Auto-join** that
shows the criteria of all engines at once in a matrix, engines as rows and criteria as columns, where they are
compared, changed and saved together, and a row **All engines** sets a column for every engine at once.

## Scope

In:

- Client web UI: a new tab "Auto-join" with the matrix; the auto-join section of the engine dialog replaced by a
  summary and a link to the tab.
- Client UI API: one endpoint that saves the criteria of several engines in one go.

Not in:

- **New criteria or other meanings**: the columns are exactly F21's criteria, with F21's ranges, defaults and
  checks. The settings file (`autoJoin` per engine) and the protocol stay as they are.
- **A preview of matching tournaments** ("which registering tournaments on the connected server would this engine
  join now"): it needs a new server API; see open question 7.
- The server's web UI: unchanged.

## Behaviour

### The tab

The navigation becomes Status · Engines · **Auto-join** · Servers · General; the tab's address is `#/auto-join`.
The page is one card:

- **Header:** "Auto-join", and on the right "3 of 5 engines join by themselves" (engines whose switch is on).
- **Intro:** "When a tournament with auto-join starts on the connected server and has a free slot, the server may
  enter an engine whose row is on and fits the tournament. Empty cells mean any. The row *All engines* sets a column
  for every engine at once."
- **The matrix** (below), then a hint line ("Time per side is the base time + 40 × increment: 1+0 = 1:00, 3+2 =
  4:20, 10+0.1 = 10:04. No variant or format ticked means any. Tournaments an engine already joined are not left when
  its row changes."), the list of problems, and the buttons **Save auto-join** and **Discard changes** with a status
  text: "Saved; the client tells connected servers at once." or "3 changes in 2 engines not saved".
- With no engine configured: "No engine yet. Add engines on the Engines tab first." with a link.

![The matrix, light](screenshots/01-matrix-light.png)
![The matrix, dark](screenshots/02-matrix-dark.png)

### The matrix

One row per engine, in the order of the Engines page, including engines disabled there. Columns, in two header
rows where a criterion has parts:

| Column | Header | Cell | Empty means |
|---|---|---|---|
| Engine | Engine | name, below it `id name` (or "not read yet"); a disabled engine shows "disabled: never joins" in muted text | |
| `enabled` | Auto-join | switch | |
| `variants` | Variant: Std, 960 | one check box each; 960 disabled with the tooltip "Chess960 needs an engine with UCI_Chess960" when the engine lacks it | any variant |
| `minSecondsPerSide`, `maxSecondsPerSide` | Time per side: from, up to | text, `m:ss` or `h:mm:ss`; the header's tooltip explains base + 40 × increment | no limit |
| `maxMultiPv` | MultiPV up to | number | whatever the engine supports |
| `ponder` | Pondering | select Any / With / Without | Any |
| `formats` | Format: RR, Gauntlet | one check box each; Gauntlet's tooltip "Field of a gauntlet; auto-join never fills challenger slots" | any format |
| `maxGames` | Games per tournament | number | no limit |
| `maxTournaments` | Tournaments at once | number | 1 |
| `owners` | Only tournaments of | user names, comma separated | anyone's |

- Empty cells show what they mean as a muted placeholder: "any", "1", "anyone's".
- A row whose switch is off shows its criteria dimmed, but they stay editable, so that a row can be prepared before
  it is switched on; its values are kept and saved as today (F21 keeps the criteria of an engine that is off).
- The same values, labels and parsing as F21's engine form (`lib/autoJoin.ts`): the matrix is a new layout of the
  same form, not a new model.

### The row "All engines"

The first row, on the muted background, sets a column for every engine:

- A check box column (Auto-join, Std, 960, RR, Gauntlet) shows ticked when every engine has it, empty when none has
  it, and the indeterminate state otherwise; a click sets it on or off for every engine.
- A text column shows the common value when all engines have the same one, otherwise an empty field with the
  italic placeholder "mixed". What is typed there is applied to every engine when the field is left or Enter is
  pressed, not while typing.
- The Pondering select shows the common value or "mixed".
- "Every engine" includes engines whose switch is off and engines disabled on the Engines page; 960 is not ticked for
  an engine without `UCI_Chess960` (its cell stays empty, and the All row then shows the indeterminate state).
- The All row only changes the rows; nothing is saved until **Save auto-join**.

### Editing and saving

- Every cell whose value differs from the saved one is marked with the accent's tint (`bg-primary/10`, a named
  token, no new colour). The status text counts the changed cells and engines.
- A wrong value frames its cell in the danger colour, with the message as tooltip, and is listed under the matrix as
  "integral-8 · Time per side up to: At least the shortest time." Save is disabled while there is one. Messages and
  ranges are F21's.
- **Save auto-join** sends the rows that changed in one request; **Discard changes** returns every row to the saved
  values.
- Leaving the tab (another tab, reload, closing) with unsaved changes asks "Discard the auto-join changes?" first.
- When the settings change underneath (an engine added, renamed or removed in another browser tab, or the settings
  file changed): rows of new engines appear with their saved values, rows of removed engines disappear with their
  unsaved changes, and unsaved changes of the other rows are kept.

![Editing: changed cells, a wrong value, the All row](screenshots/03-editing-light.png)
![Editing, dark](screenshots/04-editing-dark.png)

### Narrow screens

Below the width of the matrix (phones), the matrix scrolls sideways inside the card, and the engine column stays at
the left edge (`position: sticky`), so that each row stays recognisable. The header, intro, hint and buttons stay
in the card's width.

![Phone](screenshots/05-phone-dark.png)
![Phone, scrolled sideways: the engine column stays](screenshots/07-phone-scrolled-dark.png)
![Phone, light](screenshots/06-phone-light.png)

### Engines page

- **Engine dialog:** the section "Auto-join" with F21's form is replaced by one line, the engine's summary (F21's
  `summary`, e.g. "Auto-join: Standard, Chess960 · 1:00–10:04 per side · MultiPV ≤ 4 · …" or "Auto-join off"), and
  the link "Edit on the Auto-join tab", which opens `#/auto-join`. Criteria are edited in one place only.
- **Engines list:** the summary line per engine stays and links to the tab.

### Client UI API

| Method and path | Body | Answer |
|---|---|---|
| `PUT /api/auto-join` | `{"engines": {"<engine name>": <AutoJoin>, …}}`, the changed engines only | 200 with the settings view, as every change (F10) |

- `AutoJoin` is F21's JSON (`enabled`, `variants`, `minSecondsPerSide`, …).
- All or nothing: every engine's criteria are checked first, with F21's ranges and the `UCI_Chess960` check; one
  problem refuses the whole request with 400 naming engine and property, e.g.
  `engines.integral-8.auto-join.maxSecondsPerSide: …`. An unknown engine name is 400 too. Otherwise the settings file
  is written once.
- After the write the client sends `engines` to the connected server once, as F21 does after one engine's change.
- F21's `PUT /api/engines/{name}/auto-join` is removed: the dialog no longer edits criteria, and the UI is its only
  user.

## Acceptance criteria

1. The tab "Auto-join" is in the navigation between Engines and Servers, at `#/auto-join`, and shows one row per
   configured engine, disabled engines included, with F21's criteria as columns; with no engine it shows the hint and
   link.
2. The cells show the saved criteria; empty values show their placeholder; Chess960 is disabled for an engine
   without `UCI_Chess960`.
3. The All row: check boxes show ticked / empty / indeterminate correctly and set every row; a text typed there is
   applied to every row when the field is left, not before; "mixed" is shown where rows differ; the All row saves
   nothing by itself.
4. Changed cells are marked and counted; Discard returns every row to the saved values.
5. A wrong value frames its cell, is listed under the matrix with engine and column, and disables Save; the
   messages and ranges are F21's (`lib/autoJoin.ts` tests cover the matrix too).
6. Save sends only the changed engines in one `PUT /api/auto-join`; the settings file is written once; the connected
   server receives `engines` once with the new criteria (test on the client side, as F21's).
7. `PUT /api/auto-join` with one invalid engine changes nothing and answers 400 naming engine and property; an
   unknown engine is 400; `chess960` for an engine without `UCI_Chess960` is 400.
8. Leaving the tab with unsaved changes asks first; engines added or removed meanwhile appear or disappear while the
   unsaved changes of the other rows stay.
9. On a phone (390 px) the matrix scrolls sideways with the engine column fixed; the page itself does not scroll
   sideways.
10. The engine dialog no longer edits auto-join; it shows the summary and the link; the old endpoint is gone.
11. Only named palette colours (`palette.test.ts` passes, no new colour).
12. `verification.md` has screenshots: the matrix light and dark, editing with a wrong value, the phone view, the
    engine dialog with the link.

## Decisions

- **Engines as rows, criteria as columns**: engines are what a user adds over time and compares; the ten criteria
  are fixed and fit as columns on a desktop screen (1440 px shows the whole matrix without scrolling).
- **One Save for the whole tab**, not saving per cell: a change across engines (the All row) reaches the server as
  one `engines` message, and half-typed values are never sent.
- **One place to edit**: the matrix replaces the engine dialog's section rather than duplicating it.
- **Client only**: the criteria, their storage and the protocol stay F21's; no ADR needed.

## Open questions

Each with a recommendation; the prototype in the screenshots follows the recommendations.

1. **Engine dialog:** remove the auto-join form there and link to the tab (recommended), or keep both?
   *Recommendation: remove; two places to edit the same criteria drift apart in the user's head.*
2. **Orientation:** engines as rows and criteria as columns (recommended), or transposed (criteria as rows, engines
   as columns, which suits two or three engines but not ten)?
3. **Phones:** the matrix scrolls sideways with the engine column fixed (recommended), or on phones one card per
   engine with the criteria stacked (more readable, but then it is not a matrix and the All row needs its own card)?
4. **Saving:** one Save for the tab (recommended), or every cell saved on its own as soon as it is left?
5. **All row scope:** it sets every engine, also those switched off and those disabled (recommended), or only the
   rows whose switch is on?
6. **Engines disabled on the Engines page:** shown, greyed and editable (recommended), or left out of the matrix?
7. **Matching preview:** a column "Would join now" listing the registering tournaments on the connected server each
   engine matches. *Recommendation: a separate small feature later; it needs a server endpoint and fits better
   once scheduled tournaments exist.*
