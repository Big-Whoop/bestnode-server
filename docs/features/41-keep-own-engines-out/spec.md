# F41: Keep one's own engines out of one's own tournaments

- **Status:** draft
- **Repositories:** server only. The protocol and the client do not change.
- **Builds on:** F05 (owners, slots, withdrawing), F09 (engines per client), F21 (auto-join), F30 (fillers, open
  slots shared per user), F34 (series), F40 (tournament form).

## Goal

Peter, 2026-12-15: "Es muss die Möglichkeit geben, eigene Engines von eigenen Turnieren ausschliessen zu können."
Today an owner who opens slots and leaves auto-join on gets their own engines in their own tournament whenever those
engines' auto-join criteria fit, and in a series (F34) every occurrence fills itself that way. Two configured engines
of one client (F09) can also both enter and play each other on the same machine. Afterwards the owner says per
tournament **whose engines join**, with three checkboxes (Peter, 2026-12-15 08:02):

- **Same client**: several of the owner's engines from one client, to test on one machine;
- **My other clients**: the owner's engines from their other clients, to test machine against machine;
- **Other users**: other users' engines, to play with others.

The default is **Other users** only: the owner's own engines stay out of their own tournament.

## Scope

In:

- A tournament setting `engineJoin`: the set of the three choices, at least one.
- Every way into a tournament obeys it: the owner's engine slots, entering a slot by hand, asking for a slot (F05),
  fillers (F30) and auto-join (F21, F30).
- Three checkboxes in the form's **Entries** section (F40), the summary line, the tournament page's settings.

Not in:

- A criterion on the engine's side in the client ("never in my own tournaments"): not wanted (Peter, 2026-12-15).
- Rules for how other users' engines share a tournament: they stay as F05 and F30 say (one open slot each by hand,
  more through fillers and auto-join, own engines of that user may meet).
- Removing entries: the owner (or an admin) already removes any entry before the start and withdraws one after it
  (`Tournaments.remove`); the setting itself never removes an entry.

## Behaviour

### Setting

| Field | Values | Default |
|---|---|---|
| `engineJoin` | a non-empty set of `same-client`, `other-clients`, `other-users` | `["other-users"]` for a new tournament; settings stored before F41 read as all three (today's behaviour) |

- `POST /api/tournaments` without it stores the default; `PUT /api/tournaments/{id}` without it keeps the stored
  value (as `tiebreaks`, F38). An empty set is refused ("choose whose engines join"). It may be changed until the
  start; a change that the current entries break is refused, naming the entries (the owner removes them first).
- Clone and series keep it; a series' occurrences (F34) get it from the series' settings.
- In yolo mode (no owner, every client its own user) only `other-users` counts; the form hides the checkboxes.

### Whose engines may be in the tournament

"The owner's engines" are the engines on clients of the tournament's owner (F05 `Account.userOf`).

| Checked | The owner's engines in the tournament | Other users' engines |
|---|---|---|
| `other-users` only (default) | none | as F05/F30 |
| `same-client` | any number, all from **one** client | none unless `other-users` |
| `other-clients` | at most **one per client**, from any number of clients | none unless `other-users` |
| `same-client` and `other-clients` | any number from any clients | none unless `other-users` |

So `same-client` alone is a test on one machine, `other-clients` alone a test of one engine per machine, and either
with `other-users` mixes the owner's engines with everyone's.

- An entry, engine slot, request or filler that the setting does not allow is refused with the reason ("this
  tournament takes no engines of its owner", "only one client of the owner", "one engine per client of the owner",
  "this tournament takes only its owner's engines").
- Without `other-users`, open slots and user slots make no sense: the API refuses `openSlots` > 0 and user slots, the
  form disables them, and auto-join only considers the owner's engines.
- **Auto-join** (F21, F30): an engine that the setting does not allow is not a candidate; it is left out of
  `autoJoinCandidates` while registering and out of the draw at the start. Within the draw, the `fits` check that
  already counts engines drawn earlier also checks the setting, so the draw never takes two engines of one owner
  client when only `other-clients` is checked, or a second owner client when only `same-client` is.
- An invited-user slot for the owner themselves counts as the owner's engine like any other.

### Web UI

- **Form, Entries section** (F40), at the top: "Engines that may join" with three checkboxes **Same client**,
  **My other clients**, **Other users**, with the hint "Same client: test your engines on one machine. My other
  clients: your machines against each other. Other users: play with others." Unchecking all three shows the problem
  "Choose whose engines join" in the summary and blocks saving. Without Other users, open slots, invited users and
  the auto-join switch are disabled with the hint "Only your own engines play." Only named palette tokens.
- **Summary line** of the section: adds "your engines on one client", "one engine per client of yours", "your
  engines" or "only your engines", whichever applies; nothing for the default.
- **Tournament page**, settings: "Engines: other users only" (or the chosen combination).
- Templates (F40) leave it at the default.

## Acceptance criteria

1. A new tournament without `engineJoin` stores `["other-users"]`; settings stored before F41 read as all three; a
   `PUT` without it keeps the stored value; an empty set is refused; clone and series occurrences keep it.
2. Default: the owner's engine slot, the owner entering an open slot, the owner's request and filler are refused;
   auto-join does not list or draw the owner's engines; other users' engines join as before (F21/F30 tests green).
3. `same-client` (with or without `other-users`): two engines of one owner client both enter; an engine of a second
   owner client is refused; auto-join draws accordingly.
4. `other-clients`: engines of two owner clients both enter; a second engine of the same owner client is refused.
5. Both owner checkboxes: any owner engines enter.
6. Without `other-users`: `openSlots` > 0 and user slots are refused; another user's entry is refused.
7. A change of `engineJoin` that the current entries break is refused, naming the entries.
8. A series with the default opens occurrences whose auto-join leaves the owner's engines out.
9. The form shows the three checkboxes in Entries, sends them, blocks an empty choice, disables open and invited slots
   without Other users, shows the summary words; the tournament page shows the setting; `palette.test.ts` stays
   green.

## Decisions

- **Per tournament, on the server.** The tournament's owner decides whose engines fill it; no protocol change, no
  client release.
- **Relative to the owner.** The checkboxes say where the owner's own engines may come from; other users keep the
  rules of F05 and F30 (subject to the open question).
- **Default other users only** (Peter, 2026-12-15): one's own engines are out unless the owner asks for them.

## Answers

1. ~~Default?~~ Own engines **out** by default (Peter, 2026-12-15).
2. ~~Also a criterion in the client?~~ **No** (Peter, 2026-12-15).
3. ~~How?~~ Three checkboxes Same client, My other clients, Other users; default Other users (Peter, 2026-12-15
   08:02).

## Open questions

4. **Do the checkboxes apply only to the owner's engines** (recommended; other users keep F30's several engines per
   user), **or to every user's engines** (then by default every user brings at most one engine, and F30's 4/3/3 needs
   "My other clients")? Asked on a decision card.
