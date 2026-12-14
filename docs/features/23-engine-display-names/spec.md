# F23: Engine display names

- **Status:** built (server, protocol 0.12 and client), see `verification.md`
- **Repositories:** server, client, protocol (the spec lives here, in server)
- **Builds on:** F09 (engines per client), F10 (client web UI), F05 (users and clients), F18 (rankings of setups),
  F21 (auto-join). Touches F22 (auto-join matrix, spec PR 70), whose rows show engines by name.
- **Decision record:** [ADR 0034](../../decisions/0034-engine-display-names.md)

## Goal

Today a participant shows up to four names: the engine's name in the client's configuration (a key that the client
fills from the executable's file name, such as `Halogen-16.0.0-linux-x86_64-avx512vnni`), the engine's UCI `id name`,
the user and the client. The key is long, says nothing the `id name` does not, and pushes the useful names out of
the player bars and tables. Peter, 2026-12-14: the client reads the UCI name, the user can change it, and the
generated name goes away.

Afterwards every engine has **one display name**: by default what the engine reports as `id name`, changeable by
its owner in the client. A participant is shown everywhere as **display name, user, client**, for example
*Halogen 16.0.0*, *peter*, *laptop*. The configuration key stays as an internal key that nobody has to read or type.

## Scope

In:

- Client: per engine an optional display name; the effective name (the display name, else the `id name`); the key
  is generated and hidden; the web UI shows and edits the display name.
- Protocol: the effective name per engine in `engines`.
- Server: entries, games, PGN, rankings, candidates, requests and every page show the display name with user and
  client; the stored data is migrated.

Not in:

- **Display names chosen on the website.** The engine's owner names it where the engine lives, in the client.
- **Renaming users or clients.** Unchanged (F05).
- **A changed identity of a setup.** A setup (F18) stays user, client and engine key: renaming an engine does not
  start a new rating history.

## Behaviour

### Names and the key

| | What it is | Who sees it |
|---|---|---|
| **key** | The engine's name in the client's configuration (`bestnode.engines[].name` / `engines[].name` in `client.yaml`), unique per client, never changed after the engine was added. New engines get 8 random characters `[a-z0-9]`; existing engines keep their name as key. | Nobody in the UI; it is in URLs, the API, logs and the protocol. |
| **display name** | Optional, set by the owner (`displayName` in `client.yaml`). | Wherever the engine is shown. |
| **UCI name** | What the engine reported as `id name` at its last read. | The client's engine page; the tooltip of a name on the server; the game record. |
| **shown name** | The display name, else the UCI name cut to 40 characters, else the executable's file name without `.exe`. | Everywhere: the client UI, the protocol, the server. |

Rules for a display name, checked by the client on save: trimmed, 1 to 40 characters, no control characters, and
**unique on the client** among the shown names, ignoring case. Two engines whose default shown names collide (two
builds that both report `Stockfish 17.1`) are told apart by the client: the later one in the configuration shows as
`Stockfish 17.1 (2)`, and the engine page marks the collision in the warning colour with *Give one of them a
name*. An empty display name means "follow the engine": a new build with a new `id name` is shown under its new
name without a change in the client.

### Client

- **Configuration.** `engines[].displayName` (optional). No other field changes: `name` stays the key, so existing
  `client.yaml` files keep working and keep their keys.
- **Engines page.** Each engine is listed by its shown name; below it, muted, `UCI: <id name>` only when a display
  name is set, or `not read yet` before the first read. The key is not shown.
- **Engine dialog.** Title `Engine <shown name>`, or `Add engine`. The field *Name* is the display name: empty by
  default, its placeholder the UCI name (`Halogen 16.0.0 (from the engine)`), or `read from the engine after saving`
  before the first read. Hint: *Shown on the server with your user and client name. Empty: the engine's own UCI
  name.* Errors: too long, a name another engine of this client shows. Picking the executable no longer fills the
  name.
- **Add engine.** *Save engine* generates the key, saves the executable and then reads the engine at once (as *Read
  options* does today, waiting for a free engine slot), so that its UCI name and options are there without a second
  click.
- **Every other place** that names an engine (status page, budget notes, auto-join form, F22's matrix, removal
  dialog, logs as `<shown name> [<key>]`) uses the shown name.
- **Local API.** Routes keep addressing an engine by its key (`/api/engines/{key}/…`). `EngineView` gets `key`,
  `displayName` (or `null`) and `shownName`; `name` is removed. `POST /api/engines` takes `displayName` and no name
  and answers with the generated key; `PUT /api/engines/{key}` takes `displayName`.

### Protocol (next minor version, 0.12 at the time of writing)

- `EngineDescription` gets `displayName`: the engine's shown name. `name` stays the key and is documented as such.
- `Assign.opponent` becomes `<shown name> (<user>/<client>)`.
- A client older than 0.12 sends no `displayName`; the server then uses `idName`, else `name`, the same order as
  the client's own.

### Server

- **Shown name of a connected engine:** `displayName`, else `idName`, else `name` (the key).
- **Entries** store the shown name (`tournament_entry.display_name`). It is set when the engine enters and updated
  whenever its client announces the engine with another name, until the tournament is finished. A finished
  tournament keeps the names its entries had at the end.
- **Games** store the shown name of each side at the game's start (`game.white_display_name`, `black_display_name`,
  and in `running_game`); it does not change afterwards. The UCI name stays recorded as today.
- **PGN.** `[White "<shown name> (<user>/<client>)"]`, likewise Black: unique, since names are unique per client,
  so rating tools such as Ordo keep players apart. Replaces `<client>/<engine> (<id name>)` (ADR 0019).
- **Rankings (F18).** A setup is still `<user>/<client>/<key>`, and its URL too. Lists show the setup by the shown
  name of its latest counted game, with user and client. A setup's page lists the names it played under (shown
  name and UCI name, first and last day, games), where it lists `id name`s today, and marks a change of the shown
  name in the history graph.
- **Views.** Wherever a participant is shown, the first line or the name is the shown name, and user and client
  follow:
  - **Player bars** (game page), as Peter set them on 2026-12-14: no colour dot before the name (the bar's colour
    already says the side); row 1 the shown name, row 2 `user · client` (`peter · ryzen`), row 3 the entry's place and
    Elo estimate (F18) in the game's tournament as the standings are now, `#2 · Elo +35 ±45`: `#2=` for a shared
    place, without the Elo part while there is no estimate, empty for a game outside a tournament. The tooltip of
    row 1 is the UCI name and the key (`UCI: Halogen 16.0.0 · key k7m2q9xd`), of row 3 *Place and Elo estimate in
    this tournament, standings now*. The long-name rules of the bars stay (ellipsis, at least 10 px to the stats);
    on a narrow board row 3 is cut like the others.
  - **Tournament page, entries and standings:** the shown name; below it `peter · laptop` with the existing parallel,
    away and withdrawn notes. The UCI name is in the tooltip of the name.
  - **Compact places** (pairings, rounds, the games list, head-to-head, follow dialogs, the match box): the shown
    name alone, or `<shown name> (<user>)` when two participants in view have the same shown name, or
    `<shown name> (<user>/<client>)` when they are also of the same user. This replaces `shortNames`.
  - **Auto-join candidates (F21), slot requests, account page (a client's engines):** the shown name; the account
    page adds the UCI name muted when a display name is set.
- **API and stream.** `Competitor`, `EntryView`, `EngineView`, `Candidate`, the ranking rows and the request views get
  `displayName`. The fields `engine` (the key) and `id`/entrant strings stay, for links and pairings.

### Migration

- **Client:** none in the file. Existing engines keep their name as key and have no display name, so they are
  shown by their UCI name from the next start on. Where that makes two names collide, the engine page says so.
- **Server (Flyway `V15__display_names.sql`):** the new columns are filled with the UCI name recorded, else the key
  (`coalesce(engine_id_name, engine)`, likewise per side for games). Entries of open and running tournaments are
  corrected by the next announcement of their engines. Nothing else changes: entrants, pairings, setups and URLs
  keep their keys.

## Mockups

Prototypes in the real web UIs with mock data, in the project files under `bestnode/f23/` (light and dark):
`01-client-engines` (engine page with a renamed engine, two engines with the same UCI name and one not read yet),
`02`–`05` (engine dialog: UCI name as placeholder, a duplicate name, a display name set, a new engine),
`06`/`08-server-before` and `07`/`09-server-after` (player bars, entries, a compact pairing of two engines with the
same name), `10`/`11-server-bars-rank-elo` (the bars as Peter set them: no dot, `user · client`, place and Elo). The prototype patches `prototype-client.patch` and `prototype-server.patch` are a starting point for the
build, not the implementation.

## Acceptance criteria

1. A new engine in the client gets a key of 8 characters `[a-z0-9]`; picking its executable fills no name; after
   *Save engine* the client reads it and the dialog shows its UCI name as placeholder.
2. An engine without a display name is shown everywhere in the client UI, and announced, under its UCI name; with
   one, under the display name, and the engine page shows `UCI: <id name>` below it.
3. The client refuses a display name over 40 characters, with control characters, or equal (ignoring case) to the
   shown name of another of its engines, with a message in the dialog.
4. Two engines reporting the same `id name` without display names are announced as `X` and `X (2)` in configuration
   order, and the engine page marks both.
5. An existing `client.yaml` from before F23 loads unchanged; its engines keep their keys, and the server links their
   new games to the same entries and setups as before.
6. `engines` carries `displayName`; the server shows a 0.11 client's engine by `idName`, else its key.
7. The game page's bars show no colour dot and three rows: shown name, `user · client`, and in a tournament game
   `#<place> · Elo <elo> <±error>` from the current standings, updated as they change; the tooltip of the name shows
   UCI name and key.
8. The tournament page, standings, pairings, games list, follow dialogs, head-to-head, candidates, requests,
   account page and rankings show the shown name, never the key; where two in view share a name the user (and
   client) are added as specified.
9. A renamed engine's entry in a running tournament shows the new name after its client reconnects; its games played
   before keep the old name, on the page and in the PGN.
10. PGN tags read `<shown name> (<user>/<client>)`.
11. A setup's rating history continues across a rename; its page lists both names.
12. After `V15` every existing entry and game has a display name (`coalesce(id name, key)`), checked by a migration
    test.
13. The architecture rules hold, the palette test passes, no new colour.

## Decisions

- **The key stays and is hidden** rather than replaced by the display name: a rename must not break entries,
  pairings, setups, rating histories and URLs. Making a changeable name the key would need all of those to follow
  renames. (ADR 0034.)
- **Display names are unique per client**, so user + client + shown name identifies a participant in PGN and on
  every page.
- **Empty means "follow the engine"**: an updated engine binary shows its new version without the owner touching
  the client.
- **Games keep the name of their start**, entries follow the engine while the tournament is not finished.

## Open questions

Each with a recommendation; Peter's merge accepts the recommendations unless he says otherwise.

1. **Existing engines.** (a) They switch to their UCI name (recommended: that is the point; Peter's
   `Halogen-16.0.0-linux-x86_64-avx512vnni` becomes `Halogen 16.0.0`). (b) The client keeps today's name as display
   name, and the user clears it by hand.
2. **Length.** 40 characters (recommended; long enough for `Stockfish dev-20261201-1a2b3c4d`, and the bars cut
   with an ellipsis anyway), or 32, or 64.
3. **Two engines with the same UCI name.** (a) The client numbers them `X (2)` and warns (recommended: connecting
   keeps working). (b) The client refuses to connect until one is renamed.
4. **Rename during a tournament.** (a) The entry follows the new name, games keep theirs (recommended). (b) The
   entry keeps the name it entered with.
5. **Player bars.** Decided by Peter on 2026-12-14: no colour dot; shown name / `user · client` / place and Elo in
   the tournament; UCI name in the tooltip.
6. **Key of a new engine.** (a) 8 random characters (recommended: short in URLs, never collides, says nothing that
   could go stale). (b) A slug of the UCI name at creation (`halogen-16-0-0`), readable in URLs but stale after an
   update.
7. **PGN.** (a) `Halogen 16.0.0 (peter/laptop)` (recommended: unique for rating tools). (b) The shown name alone,
   with user and client in extra tags `WhiteUser`/`WhiteClient`.
