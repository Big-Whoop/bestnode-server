# F41: Keep one's own engines out of one's own tournaments

- **Status:** built
- **Repositories:** server only. The protocol and the client do not change.
- **Builds on:** F05 (owners, slots, withdrawing), F09 (engines per client), F21 (auto-join), F30 (fillers, open
  slots shared per user), F34 (series), F40 (tournament form).

## Goal

Peter, 2026-12-15: "Es muss die Möglichkeit geben, eigene Engines von eigenen Turnieren ausschliessen zu können."
Today an owner who opens slots and leaves auto-join on gets their own engines in their own tournament whenever those
engines' auto-join criteria fit, and in a series (F34) every occurrence fills itself that way. Two configured engines
of one client (F09) can also both enter and play each other on the same machine. Afterwards the owner says per
tournament **whose engines auto-join adds**, with three checkboxes (Peter, 2026-12-15 08:02):

- **Same client**: several of the owner's engines from one client, to test on one machine;
- **My other clients**: the owner's engines from their other clients, to test machine against machine;
- **Other users**: other users' engines, to play with others.

The default is **Other users** only: auto-join leaves the owner's own engines out of their own tournament.

The choice binds **only auto-join** (Peter, 2026-12-15 09:35: "Das ist nur gegen Autojoin"). Engines the owner adds
by hand (engine slots, entering a slot, fillers) and anyone's requests and entries by hand are never refused or warned
about for it. The first build (PR 147) also refused those; that was a misreading and is undone.

## Scope

In:

- A tournament setting `engineJoin`: the set of the three choices, at least one.
- Auto-join obeys it (F21, F30): the candidates while registering and the draw at the start.
- Three checkboxes in the form's **Entries** section (F40), under the auto-join switch, the summary line, the
  tournament page's settings.

Not in:

- A criterion on the engine's side in the client ("never in my own tournaments"): not wanted (Peter, 2026-12-15).
- Rules for how other users' engines share a tournament: they stay as F05 and F30 say (one open slot each by hand,
  more through fillers and auto-join, own engines of that user may meet).
- Engine slots, entering a slot by hand, requests (F05) and fillers (F30): never checked against it.
- Removing entries: the owner (or an admin) already removes any entry before the start and withdraws one after it
  (`Tournaments.remove`); the setting itself never removes an entry.

## Behaviour

### Setting

| Field | Values | Default |
|---|---|---|
| `engineJoin` | a non-empty set of `same-client`, `other-clients`, `other-users` | `["other-users"]` for a new tournament; settings stored before F41 read as all three (today's behaviour) |

- `POST /api/tournaments` without it stores the default; `PUT /api/tournaments/{id}` without it keeps the stored
  value (as `tiebreaks`, F38). An empty set is refused ("choose whose engines auto-join adds"). It may be changed
  until the start; a change never touches or refuses the current entries.
- Clone and series keep it; a series' occurrences (F34) get it from the series' settings.
- In yolo mode (no owner, every client its own user) only `other-users` counts; the form hides the checkboxes.

### Whose engines auto-join adds

"The owner's engines" are the engines on clients of the tournament's owner (F05 `Account.userOf`). "Already in" are
the owner's active entries, fillers and engine slots and the engines drawn earlier in the same start draw.

| Checked | Auto-join adds an engine of the owner | Auto-join adds other users' engines |
|---|---|---|
| `other-users` only (default) | never | yes, as F21/F30 |
| `same-client` | only from a client that already has one of the owner's engines in, or as the owner's first engine | only with `other-users` |
| `other-clients` | only from a client with none of the owner's engines in yet (so one per further client) | only with `other-users` |
| `same-client` and `other-clients` | from any client | only with `other-users` |

- An engine that the setting does not allow is not a candidate: it is left out of `autoJoinCandidates` while
  registering and out of the draw at the start. Within the draw, the `fits` check that already counts engines drawn
  earlier also checks the setting, so the draw never takes a second engine of an owner client when only
  `other-clients` is checked, or an engine of a further owner client when only `same-client` is.
- Fillers (F30) are entries by hand that wait for the start: they always enter, and they count as "already in".
- Open slots and user slots stay possible without `other-users`: other users still enter them by hand; auto-join just
  does not fill them with other users' engines.
- An invited-user slot for the owner themselves is filled by auto-join only as the setting allows.

### Web UI

- **Form, Entries section** (F40), under the switch "Fill free slots with auto-join engines": "Auto-join adds
  engines of" with three checkboxes **Same client**, **My other clients**, **Other users**, with the hint "Only for
  auto-join at the start. Same client: more of your engines from a client that already has one in. My other clients:
  your engines from further clients. Other users: their engines. Engines you add yourself always play." The
  checkboxes are disabled (dimmed) while auto-join is off or there is no open or invited slot. Unchecking all three
  shows the problem "Choose whose engines auto-join adds" in the summary and blocks saving while the checkboxes can be used; otherwise the default is sent. Slots, open slots and
  invitations are never disabled or warned about for it. Only named palette tokens.
- **Summary line** of the section, when auto-join is on: adds "auto-join also yours", "auto-join also yours from the
  same client", "auto-join only yours from other clients" and so on; nothing for the default.
- **Tournament page**, settings, when auto-join is on: "Auto-join adds: other users' only" (or the chosen
  combination).
- Templates (F40) leave it at the default.

## Acceptance criteria

1. A new tournament without `engineJoin` stores `["other-users"]`; settings stored before F41 read as all three; a
   `PUT` without it keeps the stored value; an empty set is refused; clone and series occurrences keep it.
2. Default: the owner's engine slot, the owner entering an open slot and the owner's filler are accepted; auto-join
   does not list or draw the owner's engines; other users' engines join as before (F21/F30 tests green).
3. `same-client`: auto-join adds more engines of an owner client already in, none of a further owner client.
4. `other-clients`: auto-join adds one engine per further owner client, no second engine of a client already in; a
   second engine of a client by hand is accepted.
5. The owner's fillers on any clients all enter, whatever the setting.
6. Without `other-users`: open and user slots are accepted, another user enters by hand, auto-join adds only the
   owner's engines.
7. A change of `engineJoin` is never refused for the current entries.
8. A series with the default opens occurrences whose auto-join leaves the owner's engines out; a series with an
   engine slot of the owner is accepted.
9. The form shows the three checkboxes under the auto-join switch, disabled while auto-join cannot fill anything,
   sends them, blocks only an empty choice, never disables or warns about slots, shows the summary words; the
   tournament page shows the setting with auto-join; `palette.test.ts` stays green.

## Decisions

- **Per tournament, on the server.** The tournament's owner decides whose engines fill it; no protocol change, no
  client release.
- **Relative to the owner.** The checkboxes say where auto-join may take the owner's own engines from; other users
  keep the rules of F05 and F30.
- **Only auto-join** (Peter, 2026-12-15 09:35). What the owner or anyone else enters by hand is their own choice and
  is never refused for the setting.
- **Default other users only** (Peter, 2026-12-15): one's own engines are out unless the owner asks for them.

## Answers

1. ~~Default?~~ Own engines **out** by default (Peter, 2026-12-15).
2. ~~Also a criterion in the client?~~ **No** (Peter, 2026-12-15).
3. ~~How?~~ Three checkboxes Same client, My other clients, Other users; default Other users (Peter, 2026-12-15
   08:02).
4. ~~Only the owner's engines or every user's?~~ **Only the owner's** (Peter, 2026-12-15 08:03); other users keep
   F05 and F30.
5. ~~Also for engines added by hand?~~ **No, only auto-join** (Peter, 2026-12-15 09:35).

## Open questions

None.
