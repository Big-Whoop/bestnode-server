# F22: Play tab

- **Status:** draft
- **Repositories:** client, server (the spec lives here, in server). No protocol change.
- **Builds on:** F09 (limits), F10 (client web UI), F20 (parallel games), F21 (auto-join).
- **Decision record:** [ADR 0035](../../decisions/0035-games-at-once-set-in-the-client.md), which amends ADR 0032:
  the tournament only lowers how many games an engine plays at once, and has no `auto` any more.

## Goal

Two things became hard to follow in the client and the tournament settings (Peter, 2026-12-14):

- Auto-join is set in each engine's dialog, one dialog after the other: "Das Autojoinen an jeder einzelnen Engine zu
  konfigurieren ist unübersichtlich."
- How many games run at once is set in five places: the engine (`parallel`), the tournament form (`maxParallel`,
  default `auto`), the running tournament (`maxParallel` again), auto-join (`maxTournaments`) and the General tab
  (`busy`, `loaded`). "Es ist unmöglich zu verstehen, wie das alles zusammenwirkt."

Afterwards the client has one tab **Play** where its owner sets everything about how much the machine plays: the
machine's limits, each engine's games at once, and each engine's auto-join, all engines at once in a matrix. The
page says in one sentence how the values work together. A tournament can only **lower** the games per engine at once,
never raise them; without a limit set by its owner, the client decides.

## Scope

In:

- Client web UI: a new tab Play with the machine's limits and a matrix of all engines (games at once and the auto-join
  criteria); the limits leave the General tab, games at once and auto-join leave the engine dialog.
- Client: every change on the tab reaches the connected server at once (today limits and `parallel` wait for the next
  connect).
- Client UI API: one endpoint that saves the tab in one go.
- Server: the tournament setting `maxParallel` becomes an optional limit (default none), `auto` goes away, and it is
  set only before the start.

Not in:

- **New criteria or limits:** the values are exactly F09's `busy`/`loaded`, F20's `parallel` and F21's criteria, with
  their ranges, defaults and checks. The settings file keeps its keys.
- `bestnode.limits.announced` stays a setting in the settings file only, shown on the General tab as today.
- A preview of which registering tournaments an engine would join now (open question 8).

## How the values work together

This is the rule the tab shows at its top, and the only rule there is:

> An engine plays at most as many games at once as the **smallest** of: its *Games at once*, the machine's *busy
> engines*, and the tournament's limit, if its owner set one. A tournament can only lower this, never raise it.

| Value | Where | Default | Counts |
|---|---|---|---|
| Busy engines (`busy`) | Play, machine | physical cores / 2, 1 to 4 (F20) | engines searching or pondering on this machine, all games of all engines |
| Loaded engines (`loaded`) | Play, machine | busy + 1 | engine processes on this machine, waiting ones too |
| Games at once (`parallel`) | Play, per engine | none of its own: up to busy | games of this engine, all tournaments together |
| Tournaments at once (`maxTournaments`) | Play, per engine, auto-join | 1 | running tournaments the engine joined **by auto-join** |
| Games per engine at once (`maxParallel`) | tournament form, before the start | no limit | games of each entry in this tournament |

Example: busy 4, stockfish's Games at once empty, a tournament without a limit: stockfish plays up to 4 games. The same
tournament with limit 1: one game at a time. Stockfish set to 2: at most 2, whatever the tournament allows.

## Behaviour

### The tab

The navigation becomes Status · Engines · **Play** · Servers · General; the tab's address is `#/play`. The page has
two cards and one Save for both.

**Card "How many games at once"**, header right "This machine: 16 cores / 32 threads":

- The rule above, in one paragraph, ending with "Every change on this page reaches the connected server at once."
- Busy engines and Loaded engines with their hints and "auto: …" placeholders (moved from the General tab, same
  checks: loaded ≥ busy ≥ 1). The placeholders follow what is typed: with busy 6 typed and loaded empty, loaded shows
  "auto: 7" (busy + 1). A loaded value typed below busy is shown in the danger colour under the field ("At least as
  many as busy engines (6).") and disables Save.
- F20's budget line, computed from the values as typed, its warnings (threads over the logical CPUs refuse the save;
  hash over 75 % of memory, `parallel` above busy as notes), and F20's heat notice, always shown.

**Card "Engines"**, header right "3 of 5 engines join tournaments by themselves", a short intro ("Games at once applies
in every tournament. With Auto-join on, the server enters the engine by itself when a tournament with auto-join starts
with a free slot and fits its row; Tournaments at once counts only those. Empty cells mean any. The row All engines
sets a column for every engine."), then the matrix, a hint line on time per side, the list of problems, and **Save** /
**Discard changes** with "Saved; the client tells connected servers at once." or "3 changes in 2 engines not saved".

With no engine configured, the Engines card says "No engine yet. Add engines on the Engines tab first." with a link.

![The tab, light](screenshots/01-matrix-light.png)
![The tab, dark](screenshots/02-matrix-dark.png)

### The matrix

One row per engine, in the order of the Engines page, including engines disabled there ("disabled: never joins",
greyed). Columns:

| Column | Header | Cell | Empty means |
|---|---|---|---|
| Engine | Engine | name, below it `id name` (or "not read yet") | |
| `parallel` | Games at once | number 1 to 64 | no cap of its own; the placeholder says "up to 4" with the current busy |
| `autoJoin.enabled` | Auto-join | switch | |
| `variants` | Variant: Std, 960 | a check box each; 960 disabled with a tooltip without `UCI_Chess960` | any variant |
| `min/maxSecondsPerSide` | Time per side: from, up to | `m:ss` or `h:mm:ss`; header tooltip: base + 40 × increment | no limit |
| `maxMultiPv` | MultiPV up to | number | whatever the engine supports |
| `ponder` | Pondering | Any / With / Without | Any |
| `formats` | Format: RR, Gauntlet | a check box each; Gauntlet's tooltip: auto-join never fills challenger slots | any format |
| `maxGames` | Games per tournament | number | no limit |
| `maxTournaments` | Tournaments at once | number | 1 |
| `owners` | Only tournaments of | user names, comma separated | anyone's |

- Games at once is separated from the auto-join columns by a vertical line: it applies to every tournament, entered by
  hand or by itself.
- A row whose auto-join is off shows its criteria dimmed but editable, so that a row can be prepared before it is
  switched on; the criteria are kept, as in F21.
- Values, labels and parsing are F20's and F21's (`lib/budget.ts`, `lib/autoJoin.ts`): a new layout of the same model.

### The row "All engines"

The first row, on the muted background, sets a column for every engine:

- A check box column shows ticked when every engine has it, empty when none has, and indeterminate otherwise; a click
  sets it for every engine.
- A text column shows the common value, or an empty field with the italic placeholder "mixed". What is typed there
  applies to every engine when the field is left or Enter is pressed.
- The Pondering select shows the common value or "mixed".
- "Every engine" includes engines with auto-join off and engines disabled on the Engines page; 960 is never ticked for
  an engine without `UCI_Chess960`.
- The All row only changes rows; nothing is saved until Save.

### Editing and saving

- Every changed field or cell, the machine's included, is tinted with the accent (`bg-primary/10`, a named token, no
  new colour); the status text counts the changes.
- A wrong value frames its cell in the danger colour (tooltip with the message) and is listed under the matrix as
  "integral-8 · Time per side up to: At least the shortest time."; Save is disabled meanwhile.
- **Save** sends the machine's limits and the changed engines in one request; **Discard changes** returns everything to
  the saved values. Leaving the tab with unsaved changes asks "Discard the changes on Play?" first.
- When the settings change underneath (an engine added, renamed or removed elsewhere): new rows appear, removed rows go
  with their unsaved changes, other unsaved changes stay.

![Editing: busy raised, games at once and an All-row value changed, a wrong value](screenshots/03-editing-light.png)
![Editing, dark](screenshots/04-editing-dark.png)

### Applied at once

After a save the client sends `engines` to the connected server once, with every enabled engine's current `parallel`,
`autoJoin` and the current `limits` (F21 already re-sends `engines` for auto-join; the server replaces a client's
players and limits on every `engines`). The client's own guard (F09, F20) uses the new values at once.

- Running games go on; a lowered value starts no new game beyond it and stops none.
- The banner "Engines or limits changed since the client connected … Reconnect" (F10) no longer counts limits and
  `parallel`; it stays for what still needs a reconnect: an engine's command, arguments, working directory, options,
  and enabling or disabling an engine.

### Narrow screens

On phones the machine's fields stack, and the matrix scrolls sideways inside its card with the engine column fixed at
the left edge (`position: sticky`). The page itself does not scroll sideways.

![Phone](screenshots/05-phone-dark.png)
![Phone, scrolled sideways: the engine column stays](screenshots/07-phone-scrolled-dark.png)
![Phone, light](screenshots/06-phone-light.png)

### Engines page and General tab

- **Engine dialog:** the fields "Games at once" and the section "Auto-join" go. In their place one line: "Up to 4
  games at once · Auto-join: Standard · 1:00–10:04 per side · …" (F20's and F21's summaries) and the link "Set on the
  Play tab".
- **Engines list:** the same summary line per engine, linked to the tab. F20's budget line, warnings and heat notice
  move to the Play tab.
- **General tab:** the card "Engines at once" goes; "This client" stays (settings file, web UI address, announced
  engines).

### Client UI API

| Method and path | Body | Answer |
|---|---|---|
| `PUT /api/play` | `{"limits": {"loaded", "busy"}, "engines": {"<name>": {"parallel", "autoJoin"}, …}}`, changed engines only | 200 with the settings view (F10) |

- All or nothing: limits, every engine's `parallel` (1 to 64, threads within the logical CPUs) and auto-join criteria
  (F21's ranges, `UCI_Chess960`) are checked first; one problem refuses the whole request with 400 naming the property,
  e.g. `engines.integral-8.auto-join.maxSecondsPerSide`. An unknown engine is 400. The settings file is written once.
- F21's `PUT /api/engines/{name}/auto-join` and F09's `PUT /api/limits` are removed; `parallel` leaves the engine body
  of `POST`/`PUT /api/engines` (a body that still has it is refused with 400). The UI is their only user.

### Tournament: a limit, not a setting that adds

| Setting | Values | Default |
|---|---|---|
| `maxParallel` | none (no limit), or 1 to `bestnode.tournament.max-parallel` (default 32) | none |

- The form shows it as "Limit games per engine at once" with the choices "No limit (the engines' owners decide)", 1, 2,
  3, … and the hint "Engines play as many games at once as their owners allow on their machines. Set a limit to lower
  that, e.g. 1 for one game at a time."
- It is set while `registering` only. A running tournament shows it in the settings line ("up to 2 games per engine
  at once" or "games at once: as the owners allow") and no longer has the select to change it; its
  `PUT /api/tournaments/{id}/max-parallel` is removed.
- `auto` goes away, with the server's use of `cores` from `limits`: the client's automatic busy (physical cores / 2,
  1 to 4) gives the same default on the engine's own machine. `cores` stays in the protocol and is ignored.
- Stored settings: `auto` (stored as 0) reads as none; a number stays as stored, so tournaments with 1 keep one game
  at a time. No migration of the database: the reading changes.
- The entries list shows each entry's resulting cap as today ("up to 4 games at once"): the smallest of the
  tournament's limit, the engine's `parallel` and its client's `busy`.
- Scheduling (F20) is unchanged except that a missing limit counts as no limit.
- F20's round-by-round hint on the form shows when the limit is none or above 1.

## Acceptance criteria

1. The tab Play sits between Engines and Servers at `#/play`, with the machine card (rule, busy, loaded, budget line,
   heat notice) and the engines matrix, one row per configured engine (disabled ones included); with no engine a hint
   and a link.
2. The matrix shows each engine's saved `parallel` and auto-join criteria; empty values show their placeholder
   ("up to 4" follows the busy value as typed); Chess960 is disabled without `UCI_Chess960`.
3. All row: check boxes show ticked / empty / indeterminate and set every row; typed text applies when the field is
   left; "mixed" where rows differ; nothing is saved by the All row itself.
4. Changes are tinted and counted; Discard restores the saved values; a wrong value frames its cell, is listed with
   engine and column, and disables Save; F09's, F20's and F21's ranges and messages.
5. Save sends limits and only the changed engines in one `PUT /api/play`; the settings file is written once; one
   invalid value changes nothing and answers 400 naming the property; an unknown engine is 400.
6. After a save the connected server receives `engines` once with the new `limits`, `parallel` and `autoJoin`; a
   test on the server shows a lowered busy and a lowered `parallel` taking effect for the next scheduled game without
   a reconnect, and running games going on.
7. The reconnect banner appears for command, arguments, working directory, options and enabling, but not for limits,
   `parallel` or auto-join.
8. Leaving the tab with unsaved changes asks first; engines added or removed meanwhile appear or disappear while the
   other unsaved changes stay.
9. At 390 px the matrix scrolls sideways with the engine column fixed; the page does not scroll sideways.
10. The engine dialog no longer edits games at once or auto-join, the General tab no longer edits limits; both show
    or link as described; the removed endpoints answer 404 (or 405).
11. Tournament: the form offers "No limit" (the default for a new tournament) and 1 to the maximum; a running
    tournament cannot change it; stored `auto` reads as no limit and stored numbers stay; the entries list shows the
    smallest of the three values; the scheduler never gives an entry more games at once than its engine's `parallel`
    or its client's `busy`, with or without a tournament limit.
12. Only named palette colours in both web UIs (`palette.test.ts` passes, no new colour).
13. `verification.md` has screenshots: the tab light and dark, editing with a wrong value, the phone view, the engine
    dialog with the link, the tournament form's limit and a running tournament's settings line.

## Decisions

- **One place in the client** for how much a machine plays: the machine's limits, each engine's games at once and its
  auto-join are on one tab, saved together (Peter, 2026-12-14).
- **The tournament only lowers** (Peter, 2026-12-14): its owner can ask for fewer games at once, e.g. one game at a
  time for clean conditions, but the engine's owner alone decides how much their machine carries. ADR 0035.
- **Engines as rows, criteria as columns:** engines are what grows and is compared; the eleven columns are fixed and
  fit on a desktop (1440 px shows the whole matrix).
- **One Save, applied at once:** a change across engines reaches the server as one `engines` message; half-typed
  values are never sent; nothing on the tab needs a reconnect.

## Open questions

Each with a recommendation; the prototype in the screenshots follows the recommendations.

1. **Tab name:** "Play" (recommended: what the engines play and how much), "Load", or "Auto-join"?
2. **Limits off the General tab:** move busy and loaded to Play entirely (recommended: one place), or show them on
   both?
3. **Running tournament:** its limit fixed at the start (recommended: one place less, the conditions stay as entered),
   or still lowerable while running?
4. **Orientation:** engines as rows and criteria as columns (recommended), or transposed (suits two or three engines,
   not ten)?
5. **Phones:** sideways scroll with the engine column fixed (recommended), or one card per engine with the values
   stacked (not a matrix any more)?
6. **Saving:** one Save for the tab (recommended), or each field saved on its own when left?
7. **All row and disabled engines:** the All row sets every engine, also those with auto-join off and those disabled,
   and disabled engines are shown greyed and editable (recommended), or only rows that are on, and disabled engines
   left out?
8. **Matching preview:** a column "Would join now" with the registering tournaments each engine matches.
   *Recommendation: a separate small feature later; it needs a server endpoint.*
