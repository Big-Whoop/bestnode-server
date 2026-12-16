# F46: Setups by fixed features, all rated games

- **Status:** draft (waiting for answers and the merge)
- **Repositories:** server, client, protocol (0.18)
- **Builds on:** F18 part 2 (rankings, `RankingStore`, `rating_snapshot`), F23 (engine key and shown name), F25 (the
  client knows its processor), F36 (Swiss seeding reads the rankings), F42 (closed accounts left out).
- **Decision record:** [ADR 0062](../../decisions/0062-setups-by-fixed-features.md) (proposed), which amends
  [ADR 0030](../../decisions/0030-elo-estimates.md) (the 180-day window and the setup as user, client, engine) and
  the consequence of [ADR 0034](../../decisions/0034-engine-display-names.md) that a setup keeps its rating across
  engine updates.

## Goal

Today a setup is `<user>/<client>/<engine key>`, and the rankings fit the rated games of the last 180 days. The window
was a judgement call for hardware that changes under the same name, and a new engine version or twice the threads
quietly mixed into the old rating. Afterwards (Peter, 2026-12-16) a setup is defined by **fixed features**: the
user, the client, the engine (its key), the engine's version (its UCI `id name`), the processor its client runs on,
and the engine's `Threads` and `Hash`. A change of any of them is a different setup with a rating of its own; going
back continues the old one. The rankings fit **all rated games**, as CCRL and CEGT do, with no window.

## Scope

In:

- The setup as a stored thing with an id and its features; each rated game records the setup of each side.
- The processor's name in the protocol (0.18), sent by the client.
- Rankings over all rated games; the API, the rankings page and the setup page show a setup's features and use the
  setup's id in URLs.
- Migration of existing games, snapshots and links.
- Swiss seeding (F36) by the setup an entry will play as.

Not in:

- Measured speed (nps) as a feature: it varies with load and temperature (Peter agreed, 2026-12-16).
- Other engine options (`SyzygyPath`, `MultiPV`, NNUE files, ...). Only `Threads` and `Hash`.
- Detecting overclocking or other load on the machine. Unseen by design.
- The display name: renaming changes only what is shown (ADR 0034 stays).

## Behaviour

### What a setup is

A setup is the combination of

| Feature | From | Notes |
|---|---|---|
| user | the client's account | as today |
| client | the client's name | as today |
| engine | the engine's key (F23) | not the shown name |
| version | the engine's `id name`, as it reported it | `Stockfish 17` and `Stockfish 17.1` differ |
| processor | `Engines.processor`, new in 0.18 | the system's name of the processor, e.g. `AMD Ryzen 9 7950X 16-Core Processor`; *unknown* where the system does not tell it or the client is older |
| threads | `EngineDescription.threads` | *none* when the engine has no `Threads` option |
| hash | `EngineDescription.hashMb` | *none* when the engine has no `Hash` option |

The server records the features of both sides when a game starts (as it records the `id name` today) and assigns
each side the setup with exactly these features, creating it the first time. Switching between 8 and 16 threads
gives two setups; each continues where it stopped when the engine switches back.

**Unknown values are filled in, not split.** A setup may lack values the server could not know: the processor of a
client before 0.18, and processor, threads and hash of every game before this feature. A game whose features agree
with such a setup on every value the setup knows completes that setup instead of starting a new one, as long as no
setup with these values already exists. So upgrading the client or the server does not start every setup from zero.
Once completed, a setup does not change again.

The user's free-text machine description (account page, F18) stays and is shown, but is not a feature.

### Rankings

- The fit (ADR 0030: Ordo's model, small prior, game pairs as units, largest connected group) runs over **all**
  counted games of rated tournaments of a variant, not those of the last 180 days. Setups are the setups recorded on
  the games.
- A setup is listed from 20 counted games, as today; with fewer it is provisional.
- Users are ranked by their best setup, as today.
- Daily snapshots are written per setup id. "Games" in a snapshot are all its counted games up to that day.
- The ranking view drops `from`; `to`/`computedAt` stays. The page says "All rated games · computed …" instead of a
  date range, and the explanation no longer names 180 days.
- Nothing else of the fit changes, so the numbers can still be checked against Ordo.

### API

- `SetupRow` gains `id` (number), `version` (`id name` of the setup, which replaces `lastIdName`), `processor`
  (string or null), `threads` (number or null) and `hashMb` (number or null). `setup` (`<user>/<client>/<engine>`)
  stays as the engine's key path.
- `UserRow.setup` becomes the best setup's id.
- `GET /api/rankings/{variant}/setups/{id}`: one setup's page. The history and the games are those of that setup.
  The page also lists the **other setups of the same engine** (same user, client and key) with their features and
  ratings, so that 8 and 16 threads can be compared.
- `GET /api/rankings/{variant}/setups/{user}/{client}/{engine}` (today's form) answers with the setup of that engine
  that played last, so old links keep working; the web UI's old path redirects the same way.

### Pages

- The rankings list shows, under a setup's name, its features compactly: `Stockfish 17 · 16 threads · 1 GB hash ·
  AMD Ryzen 9 7950X`, the processor shortened by dropping words like `Processor`, `CPU`, `16-Core`, `(R)`, `(TM)`
  and the frequency. Setups of the same engine appear as separate rows.
- The setup page shows all features in full, the history and games of that setup, and the other setups of the same
  engine.
- Only existing named palette colours.

### Protocol 0.18

- `Engines.processor`: the processor's name as the client's system tells it (`Processor.name()` of F25), or absent
  when unknown. Sent with every `engines` message.
- A 0.17 client is accepted; its processor is *unknown*.

### Swiss seeding (F36)

A Swiss seeds an entry by the rating of the setup it will play as: the engine's current features. Where that setup
has no rating yet, it takes the rating of the engine's (same user, client, key) setup that played last; else the
entry is unrated, as today.

### Migration

- A `setup` table: id, user/client/engine key path, version, processor, threads, hash, and whether processor,
  threads and hash are known.
- Every existing side of a rated game gets the setup of its key path and its recorded `id name`, with processor,
  threads and hash unknown. The first game after the update completes it (see above).
- `rating_snapshot` moves from the key path to the setup id. Where a key path played under several versions in the
  past, its snapshots go to the setup of the version it played last (the history was a mix of those versions).
- Games of unrated tournaments are not given setups; they are not ranked.

## Acceptance criteria

1. A rated game records for each side a setup whose features are its user, client, engine key, `id name`, its
   client's processor, and its `Threads` and `Hash` at the game's start.
2. Two games of the same engine with different `Threads` (or `Hash`, processor or `id name`) are ranked as two
   setups; a third game with the first features adds to the first setup.
3. Renaming the engine (display name) does not change its setup.
4. The rankings include rated games older than 180 days.
5. After the migration every existing rated game has setups; a setup with unknown hardware is completed by the first
   game whose features agree with what it knows, and keeps its games and its snapshot history.
6. A 0.17 client's games get setups with an unknown processor; after the client updates to 0.18, the next game
   completes that setup instead of starting another one.
7. `GET /api/rankings/{variant}/setups/{id}` returns the setup with its features, history, games and the other
   setups of the same engine; the old path form returns the last played setup of that engine.
8. The rankings page shows each setup's version, threads, hash and processor; the setup page shows them in full and
   lists the engine's other setups. No text names a 180-day window.
9. A Swiss seeds by the setup matching the engine's current features, else by the engine's last played setup.
10. The client sends `processor` in `engines` (0.18), and the server accepts clients of 0.17.

## Decisions

- **Features, not thresholds.** "The hardware changed noticeably" is decided by fixed values, so nobody has to
  define "noticeably" and the split is reproducible.
- **No nps.** Too noisy to be a feature.
- **Unknown fills in.** Old data and old clients complete a setup instead of splitting it, so the update does not
  reset the rankings.
- **No window.** An engine version on fixed hardware keeps its strength; a changed setup is a new setup. ADR 0062.
- **Setup ids in URLs.** Feature-laden paths would be long and leak processor names into logs; the old path form
  stays as a redirect.

## Open questions

1. **Old games:** should the games from before this feature complete the first new setup of the same engine and
   version, as proposed, so current ratings carry over? Or should they stay a separate setup "hardware not recorded",
   which is cleaner but starts every setup from zero? Recommendation: complete.
2. **Setups list:** show every setup of an engine as its own row (proposed; a user who switches between 8 and 16
   threads appears twice), or only the best setup per engine in the list, with the others on the setup page?
   Recommendation: every setup.
3. **Old snapshot history:** where an engine played under several versions before, give its snapshot history to the
   version it played last (proposed), or drop that history?
