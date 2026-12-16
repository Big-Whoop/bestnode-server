# F44: Changing the limits while connected

- **Status:** built (server #161, client #50)
- **Repositories:** client, server, protocol (the spec lives here, in server)
- **Builds on:** F12 (away engines, the clock), F22 (hard limits, footprints, reservations, the lock while
  connected), F33 (queued start), F34 (series), F43 (online overview).
- **Decision record:** [ADR 0060](../../decisions/0060-limits-change-while-connected.md), which amends ADR 0035:
  the three limits are no longer locked while connected; engines and auto-join criteria stay locked.

## Goal

Today the client's three hard limits (threads, memory, auto-join share) are locked while the client is connected
(F22): to give BestNode more of the machine, or to take some back for other work, its owner has to disconnect,
which costs every running game its clock, and when the limits come back lower, the server silently withdraws the
newest tournament entries. Afterwards (Peter, 2026-12-16):

- the owner changes the limits on the Play tab **while connected**;
- **raising** them takes effect at once: the server may start more games on the machine right away;
- **lowering** them takes effect at once when what the client is committed to still fits. If not, the client asks
  whether to lower **now**, **after the running games** or **after the running tournaments**, and shows for each
  choice which games and tournament entries it would cost.

## Scope

In:

- Client: the Limits card on the Play tab editable while connected; the check against what the client is
  committed to; the dialog with the three choices; a pending lowering on the Status tab, with *Lower now* and
  *Keep the current limits*; the guard working with the limits the server works with.
- Protocol (next free minor, 0.17 unless F37 takes it first): `limitsCheck`, `limitsImpact`, `limitsChange` and
  `limitsState`; `Limits` in `engines` gains the pending lowering.
- Server: the new limits for scheduling and admission at once or later, as chosen; ending games and withdrawing
  entries for a lowering *now* or *after the running games*; nothing lost for *after the running tournaments*.
- Limits lowered while the client was offline: on connect the server no longer withdraws entries silently (below).

Not in:

- Engines (add, change, remove, enable, measure) and the auto-join criteria and pick mode stay locked while
  connected (ADR 0035): they change what the server already scheduled and entered. A later feature can open them.
- Pausing single engines or a whole client without disconnecting (F24 pauses tournaments, not machines).
- A GPU limit (F22: later feature).

## Terms

- **Committed** on a client = **in use** (the cost of its running games, F22) plus the **reservations** of its
  entries without a running game (one game's footprint per active entry with games left in a running tournament,
  F22). The same split for auto-joined entries against the auto-join share.
- **Current limits** = what the server schedules and admits with. **New limits** = what the owner saved.
- A change is a **raise** when no limit is lower than the current one (threads, memory and the auto-join share
  in threads and memory as F22 rounds them), otherwise a **lowering**; a change that raises one limit and lowers
  another is a lowering.

## Behaviour

### Raising

The client saves the new limits to the settings file and sends `limitsChange` without `when`. The server takes
them as the current limits at once and runs a scheduling pass: games that waited for room start, auto-join
candidates (F21) and admission (entering, Ask, starts, F33's queue, F34's retries) see the new room. The Play
tab confirms "✓ Saved at 10:42:15 · in force now".

A raise also ends a pending lowering (below): the new limits replace it.

### Lowering

When the owner saves lower limits, the client first sends `limitsCheck` with them; the server answers with
`limitsImpact`: what is committed now and what each of the three choices would cost. Then:

- **Everything committed fits the new limits** (in use and reservations, the share too): the client sends
  `limitsChange` without `when` and the new limits are in force at once, as for a raise. No question.
- **Otherwise** the client shows the dialog below. Nothing is saved until the owner picks a choice and confirms;
  *Cancel* leaves the fields as typed and unsaved.

The three choices:

| Choice | Games | Tournament entries | In force |
|---|---|---|---|
| **Now** | Running games that do not fit are ended at once and **lost** (below). | Entries whose reservations do not fit are **withdrawn**, their remaining games lost (F04). | At once. |
| **After the running games** | No new game starts beyond the new limits; running games play to their end. Nothing is ended. | Entries whose reservations do not fit are **withdrawn** as soon as their running game ended (none if the reservations fit). | When in use fits the new limits. |
| **After the running tournaments** | Nothing changes for the running tournaments. | Nothing is withdrawn. The client enters no new tournament meanwhile (below). | When the last tournament that ran at the time of the change has ended for this client. |

Which games and entries go, so that the dialog can name them and the server does exactly that:

- **Games (now): the owner picks them** (Peter, 2026-12-16). The dialog lists every running game of the client
  with what it costs here; the owner ticks the games to end. *Lower the limits* is enabled only once the ticked
  games free enough: in use without them fits the new limits, and, when the auto-join share is lowered, the
  auto-joined games without them fit the new share. Nothing is preselected. A game with one seat on the
  client is lost by that seat, termination `abandoned`, reason "its owner lowered the client's limits" (as F22's
  guard, which ends a seat as `abandoned`). A game with both seats on the client costs nobody but its owner: it is
  **aborted** and its pairing goes back to pending and is played again from its start position.
- **Entries (now, after the running games):** F22's existing rule: while the reservations do not fit, the latest
  entry of the tournament that started last goes (only auto-joined entries when only the share is exceeded).
- An **interrupted** game (F06) or a game whose engine is away (F12) counts with its footprint like a running one.

### The dialog

Title: "Lower the limits while games run?" Above the choices one sentence with the numbers:
"This client is committed to 12 threads and 18.4 GB now (5 running games and 2 reserved for tournament entries).
The new limits are 8 threads and 16 GB." For the share, a second sentence in the same form.

The choices are radio cards, each with what it costs, from `limitsImpact`:

- **Now**: "Withdraws 1 entry and loses its remaining 6 games: obsidian-16 in Cup B." and below it the games to
  pick from, one row each with a check box: white and black, tournament and round, moves played, started, and its
  cost here ("4 threads · 4.1 GB", "auto" for an auto-joined seat). Above the rows a meter in the words of the
  limits: "Free at least 4 threads and 2.4 GB: ticked 4 threads and 4.1 GB ✓" (the missing part in the error
  colour until enough is ticked, then the success colour). Each ticked row says "ends and is lost" or, with
  both seats here, "aborted and played again". A game with both seats here is sorted first, since it costs no
  one else a result.
- **After the running games**: "Starts no new game beyond the new limits. The limits drop when 3 running games
  have ended (about 12 min by their clocks). Withdraws 1 entry when its game ends: obsidian-16 in Cup B." or
  "Nothing is lost."
- **After the running tournaments**: "The running tournaments go on with the current limits: Cup A (round 4 of 9),
  Cup B. The limits drop when they have ended. Until then this client enters no new tournament. Nothing is lost."

Under the choices, always: "Lowering now or after the running games can cost games and tournaments." A cost
("Ends and loses …", "Withdraws …") is written in the error colour, "Nothing is lost." in the success colour; only
existing named palette colours (ADR 0024, 0036). The preselected choice is **After the running tournaments**, the
one that loses nothing. Buttons: *Cancel* and *Lower the limits*.

If what is committed changed between the check and the confirmation (a game ended or started), the server answers
`limitsChange` with the fresh `limitsImpact` instead of applying it when the chosen choice would now cost more; the
dialog updates and says "Updated: the games changed meanwhile."

### While a lowering is pending

- The settings file keeps the **new limits** as the limits and the current ones as `lowering.from`, with
  `lowering.when` (`after-games`, `after-tournaments`) and, for the latter, the tournaments waited for. So a
  restart of the client or the server, or a reconnect, continues the same lowering: the client announces both in
  `engines`.
- **After the running games:** the server schedules and admits with the new limits at once; the client's guard
  uses them too (both count the same running games, so the server never assigns what the guard refuses). The
  lowering is done when in use fits.
- **After the running tournaments:** the server keeps the current limits for the games of the tournaments that
  were running at the time of the change, and refuses every **new** entry of this client (by hand, Ask, auto-join,
  filler) with "<client> is lowering its limits after its running tournaments". The lowering is done when none of
  those tournaments has an active entry of this client with games left; it may be done earlier when everything
  committed already fits the new limits. A tournament queued (F33) or due in a series (F34) with an entry of this
  client that registered before the change keeps it, and starts under the new limits; if they do not carry it,
  F22's start refusal applies as today.
- The **Status tab**'s Load card shows, above the bars, "Lowering to 8 threads and 16 GB after the running
  tournaments: Cup A, Cup B." with two buttons: **Lower now…** (opens the dialog with only *Now*, its cost freshly
  checked) and **Keep the current limits** (ends the lowering and writes the current limits back as the limits).
  The Play tab shows the same line in its Limits card. The bars keep showing the current limits.
- A new change replaces a pending one: a raise above the current limits ends it; another lowering asks again.
- The server sends `limitsState` whenever the current limits or a pending lowering change, so the client's Status
  tab, its guard and F43's online overview show the same.

### Limits lowered while the client was offline

Today the server withdraws the newest entries silently when a client comes back with limits that its reservations
do not fit (F22, `fitLimits`). Afterwards:

- The client remembers the limits it last connected with to each server (in the settings file, per server). If the
  limits are lower now, it connects with the **previous** limits as current and the new ones as a pending lowering
  **after the running tournaments**: nothing is lost, and the Status tab shows the line above, so the owner can
  still choose *Lower now…*.
- Against a server it never connected to, the new limits apply at once; and when the server finds that
  everything committed fits the new limits, it applies them at once and nothing is pending.
- The server's withdrawal stays as a safeguard for limits that do not carry the reservations without a pending
  lowering (a client that is not 0.17).

### Locked while connected, amended

- The Play tab's **Limits** card is editable while connected; the engines matrix, the pick mode, *Measure all
  again* and the Engines tab stay locked.
- The banner becomes: "**Engines locked while connected.** dev uses these engines. You can change the limits
  above; disconnect on the Servers tab to change engines or auto-join."
- A value above the machine is refused as before (F22).

### Client UI API

| Method and path | Body | Answer |
|---|---|---|
| `POST /api/play/limits/check` | `{"threads", "memoryGb", "autoJoinPercent"}` | 200 `{"lowering": true\|false, "impact": <limitsImpact>}`; offline: `{"lowering": false}` |
| `PUT /api/play` | as F22, with `"when": "now"\|"after-games"\|"after-tournaments"` | 200 with the settings; while connected only the limits may differ from the saved settings (409 "Disconnect first: engines and auto-join are locked while connected."); a lowering that needs a choice without `when`: 409 with the impact |
| `DELETE /api/play/lowering` | | 200: keep the current limits, end the pending lowering |

### Protocol

All from client to server unless noted; each answered as named. `Limits` in a message is F22's
`{threads, memoryMb, autoJoinPercent, autoJoinPick}`.

- `limitsCheck {requestId, limits}` → `limitsImpact {requestId, committed, now, afterGames, afterTournaments}`
  (server to client), where `committed` is `{inUse, reserved, autoInUse, autoReserved}` in footprints, and each
  choice lists `games` (`gameId`, tournament id and name, round, white and black display names, moves,
  started, cost on this client, whether both seats are here; for `now` every running game of the client to pick
  from, with the footprint that must be freed) and `entries` (tournament id and name, engine, games left) it would cost; `afterGames` also the running games it
  waits for; `afterTournaments` the tournaments it waits for.
- `limitsChange {requestId, limits, when, endGames}` with `when` missing (apply at once), `NOW`, `AFTER_GAMES` or
  `AFTER_TOURNAMENTS`; for `NOW`, `endGames` lists the game ids the owner ticked, and the server refuses a
  selection that does not free enough (or names a game that is no longer running) with a fresh `limitsImpact`
  → `limitsState` on success, or `limitsImpact` when the choice now costs more than the
  impact the client last received (the client sends that impact's `requestId`).
- `limitsState {current, lowering}` (server to client) with `lowering` = `{limits, when, tournaments}` or missing.
- `Engines.limits` gains `lowering` (the same shape), so a reconnect continues a pending lowering.
- A `limitsChange` without `when` that is a lowering and does not fit is refused with `limitsImpact` too: the
  server never ends a game nobody chose to end.
- A client older than 0.17 cannot change limits while connected; it keeps F22's lock and is not refused.

### Server

- The lobby keeps per client the current limits and a pending lowering in memory (from `engines` and
  `limitsChange`); nothing is stored in the database. Scheduling (`Usage`) and admission read the current limits,
  and during *after the running games* the new ones.
- A lowering *now* is applied in one step of the tournaments' state: ending the games (each as its arbiter's
  `end`, so results, standings and PGN follow F04/F12), then the withdrawals, then the new limits, then a
  scheduling pass.
- Log at INFO per change: client, current and new limits, choice, and every game ended and entry withdrawn.
- F43's online overview shows a pending lowering at the client ("lowering to 8 threads · 16 GB after Cup A, Cup
  B").

## Acceptance criteria

1. While connected, the Limits card is editable and the engines matrix, pick mode, *Measure all again* and the
   Engines tab stay locked (UI and API 409); the banner names what is locked.
2. A raise is in force at once: a game that waited for room starts in the next scheduling pass (test with a
   client whose limits allow one game, raised to two, two pending games).
3. A lowering that everything committed fits applies at once, without a dialog.
4. A lowering that does not fit shows the dialog with the committed numbers and, per choice, exactly the games and
   entries the server then ends and withdraws (test: the impact's lists equal what happens).
5. *Now*: the dialog lists every running game of the client; *Lower the limits* is enabled only when the ticked
   games free enough (threads, memory and the share, at the boundary exactly); exactly the ticked games end, a
   selection that no longer frees enough is refused with a fresh impact; one seat on the client loses as
   `abandoned` with the reason; both seats on the client abort and the pairing is played again; then entries are withdrawn by F22's
   rule; only auto-joined games and entries when only the share is exceeded.
6. *After the running games*: no game starts beyond the new limits; no running game is ended; entries that do not
   fit are withdrawn after their game; the lowering is done when in use fits; the client's guard never refuses an
   assign meanwhile.
7. *After the running tournaments*: nothing is ended or withdrawn; new entries of the client are refused with the
   message; the lowering is done when the last of those tournaments has no games left for the client, or earlier
   when everything fits.
8. A pending lowering survives a client restart, a server restart and a reconnect, and shows on the Status tab and
   the Play tab with *Lower now…* and *Keep the current limits*, both working.
9. Limits lowered offline: on connect nothing is withdrawn; the lowering is pending after the running tournaments.
10. A changed commitment between check and confirmation returns a fresh impact instead of costing more than shown.
11. Protocol 0.17 messages round-trip in the protocol tests; a 0.16 client keeps F22's lock.
12. Only existing named palette colours (`palette.test.ts`), no new colour.
13. `verification.md` has screenshots: the Limits card while connected, the dialog with each choice selected
    (light, dark), the pending line on the Status tab.

## Decisions

- **Limits open, engines locked** while connected: limits only move a boundary the server already schedules by;
  an engine change would change what was measured, announced and entered (ADR 0060 amends ADR 0035).
- **The server says what a choice costs**, the client only shows it: the server is the authority on games and
  entries, and the dialog shows exactly what then happens.
- **The safe choice is preselected** (after the running tournaments, nothing lost).
- **Offline lowering is no longer silent:** it becomes a pending lowering after the running tournaments.

## Open questions

All answered (Peter, 2026-12-16): question 2 as below, the rest as recommended. The questions stay below for the record.

1. **Games ended by *Now*:** lost by the client's side as `abandoned`, as you described (recommended, taken); or
   interrupted and continued later as replacement games from their position (F06), which loses no game but keeps
   the pairing open until there is room again?
2. **Order of ended games:** answered (Peter, 2026-12-16): the owner picks the games from a list; OK only once
   the selection frees enough.
3. **New tournaments during *after the running tournaments*:** refused until the lowering is done (recommended, taken:
   simple and predictable), or allowed if they fit the new limits together with everything committed?
4. **Offline lowering:** pending after the running tournaments (recommended, taken), or keep today's silent withdrawal?
5. **Engines while connected:** stay locked (recommended for this feature, taken), or also open adding an engine (it
   cannot touch anything running) in a follow-up?
