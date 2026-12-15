# F41: Keep one's own engines out of one's own tournaments

- **Status:** draft
- **Repositories:** server only. The protocol and the client do not change.
- **Builds on:** F05 (owners, slots, withdrawing), F21 (auto-join), F30 (fillers, open slots shared per user),
  F34 (series), F40 (tournament form).

## Goal

Peter, 2026-12-15: "Es muss die Möglichkeit geben, eigene Engines von eigenen Turnieren ausschliessen zu können."
Today an owner who opens slots and leaves auto-join on gets their own engines in their own tournament whenever those
engines' auto-join criteria fit: they take open slots at the start like anyone's (F21, F30), and in a series (F34)
every occurrence fills itself that way. The owner who runs a tournament for others cannot stop that except by
turning auto-join off for the engine everywhere, or by withdrawing it after the start, which forfeits its games.
Afterwards the owner says per tournament **"my engines do not join by themselves"**, and auto-join then fills the
slots only with other users' engines.

## Scope

In:

- A tournament setting `ownerAutoJoin`: whether the owner's own engines may join the tournament by themselves.
- The auto-join draw and the auto-join candidates leave the owner's engines out when it is off.
- One switch in the form's **Entries** section, the summary line, the tournament page's settings.

What already works and stays as it is (checked in `Tournaments.remove`):

- The owner's **engine slots** are chosen by hand; an owner who wants none adds none.
- **Before the start** the owner (or an admin) removes any entry, also one of their own that took an open slot by
  hand; **after the start** they withdraw it, its remaining games are forfeited (F04).
- **Fillers** (F30) are offered by hand, by the user themselves; the owner removes any filler.
- Entering an open slot by hand: an owner who enters their own engine wants it there.

Not in:

- A criterion on the engine's side in the client ("never in my own tournaments"): open question 2. It would change
  the protocol's `AutoJoin` and the client's Play tab, for the same owner who can already say it per tournament.
- Keeping out the engines of other chosen users (a block list): not asked for.
- A rule that a tournament may not have the owner's engines at all: the owner still adds engine slots by hand.

## Behaviour

### Setting

| Field | Values | Default |
|---|---|---|
| `ownerAutoJoin` | true, false | **true** for a new tournament (today's behaviour, open question 1); `null` in settings stored before F41 reads as true |

- `POST /api/tournaments` and `PUT /api/tournaments/{id}` take it in the settings; a `PUT` without it keeps the
  stored value (as `tiebreaks`, F38). It may be changed until the start, like the other settings.
- Clone and series keep it: a series' occurrences (F34) get it from the series' settings.
- In yolo mode (no owner) it has no effect; the form hides it.
- It only matters when `autoJoin` is on and the tournament has open slots or invited users' slots.

### Auto-join

With `ownerAutoJoin` false, an engine whose user (F21: the client's owner) is the tournament's owner is **not a
candidate**: it is left out of `autoJoinCandidates` on the tournament page while registering, and out of the draw at
the start (F21, F30), as if its criteria did not fit. The free open slots go to the other users' candidates; slots
nobody takes are dropped at the start as today (F05).

An invited-user slot for the owner themselves is filled only by the owner's own engine, so with `ownerAutoJoin` false
it is not filled by auto-join either and stays for the owner to fill by hand.

The owner's engines that are entered by an engine slot, by hand in an open slot or as fillers stay entries as they
are; the setting never removes an entry.

### Web UI

- **Form, Entries section** (F40), under the switch "Fill free slots with auto-join engines": a second switch
  **"My engines may join by themselves"**, on by default, greyed out while auto-join is off or there are no open or
  invited slots, with the hint "Off: only other users' engines take the free slots by themselves. Your engine slots
  and the engines you enter by hand stay." Only named palette tokens, no new colour.
- **Summary line** of the section: "auto-join" becomes "auto-join, not mine" when it is off.
- **Tournament page**, settings: "Auto-join: on, not the owner's engines" when it is off. The candidates line
  ("Auto-join: 7 engines …", F21) counts only the candidates that may join.
- Templates (F40) leave it at the default.

## Acceptance criteria

1. A new tournament without `ownerAutoJoin` stores true; settings stored before F41 read as true; a `PUT` without it
   keeps the stored value; clone and series occurrences keep it.
2. With `ownerAutoJoin` false, open slots and auto-join on, and the owner's and two other users' engines connected
   with fitting criteria: `autoJoinCandidates` lists only the other users' engines, and at the start only they fill
   the open slots (test on `AutoJoins`/`Tournaments` and one controller test).
3. With `ownerAutoJoin` true the same tournament fills open slots with the owner's engines too, exactly as before F41
   (existing F21/F30 tests stay green unchanged).
4. With `ownerAutoJoin` false, the owner's engine slots, the owner's engine entered by hand in an open slot and the
   owner's fillers are entries at the start.
5. An invited-user slot for the owner stays empty at the start with `ownerAutoJoin` false (and is dropped, F05).
6. A series with `ownerAutoJoin` false opens occurrences with it false, and their auto-join leaves the owner's engines
   out.
7. The form shows the switch in Entries, sends it, shows "auto-join, not mine" in the summary when off; the tournament
   page shows the setting; `palette.test.ts` stays green.

## Decisions

- **Per tournament, on the server.** The owner of the tournament decides who fills it; the owner of an engine already
  decides what it joins with its criteria. A per-tournament switch needs no protocol change and no client release.
- **Only auto-join.** Everything else that brings the owner's engines in is done by the owner by hand, and they can
  already undo it before the start.
- **Default unchanged** (subject to open question 1), so existing tournaments and series behave as before.

## Open questions

1. **Default for new tournaments?** Recommended: **on** (own engines may join, as today), because with few users the
   owner's engines are often what fills a tournament, and F30 decided that one's own engines may meet. Alternative:
   off for new tournaments, so an owner gets their own engines only by asking for them.
2. **Also a criterion in the client** ("this engine never joins its owner's own tournaments")? Recommended: **no**,
   the per-tournament switch covers it for the same person without a protocol change; it could follow later.
3. **Name of the switch:** "My engines may join by themselves" (recommended) or "Keep my engines out of auto-join"
   (the inverted switch, off by default)?
