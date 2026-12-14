# F23: Verification

- **Pull requests:** server (with protocol 0.12) and client, both from branch `claude/project-thread-dcqw83` (links
  in the PR descriptions). The client PR needs protocol 0.12.0, which the server PR publishes when it merges.
- **Built by:** Claude (the F23 spec thread), on main after F21; the migration is `V15__display_names.sql`.
- **Reviewed by:** a second Claude agent: no blockers. Fixed after the review: the engine dialog checks a display
  name by the same rule as the client (a numbered default name counts by the name it shares); `V15` treats a blank
  recorded UCI name as missing, like the code; candidates and requests no longer show the user twice; the client logs
  a resend of the engines as "criteria and names". Checked and left: an entry's UCI name cannot go stale after a
  rename, because a changed `id name` withdraws the entry (F09's rule); slots of a tournament being edited show the
  key while the slot's client is offline, since a slot stores no name; pairings in the tournament panel show the
  entry's current name (the game page and the PGN keep the name of the game's start); client logs other than the
  connect line still name engines by key.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | New engine: 8-character key, picking the executable fills no name, read at once after *Save engine* | client `UiApplicationTests#addsReadsAndConfiguresAnEngine` (key `[a-z0-9]{8}`, shown by file name until read, by UCI name after); `EngineDialog` reads a new engine right after saving; screenshot `33` | pass |
| 2 | Shown under the UCI name, or the display name with `UCI: …` below | client `ShownNamesTests#showsTheDisplayNameElseTheUciNameElseTheFileName`, `UiApplicationTests` (PUT with `displayName`), `EnginesPage`; run by hand: client-b's `Fishy` | pass |
| 3 | Refused: over 40 characters, control characters, another engine's shown name ignoring case | client `UiApplicationTests` (400 for 41 characters and for the first engine's name in upper case), `ShownNamesTests#refusesDisplayNamesThat…` (settings file), web UI `names.test.ts`; server `LinkTests#refusesDisplayNamesThatAreTooLongOrReportedTwice` (4004) | pass |
| 4 | Same `id name` announced as `X` and `X (2)` in configuration order, both marked | client `ShownNamesTests#numbersEnginesWhoseDefaultNamesCollide…`, `#cutsALongUciName…` (a numbered name still fits 40); run by hand: `Stockfish 16 [stockfish-a], Stockfish 16 (2) [k7m2q9xd]`, screenshot `32` | pass |
| 5 | Old `client.yaml` loads unchanged, keys kept | client `SettingsFileTests` (a file without display names; `displayName` and `display-name` both read), all older client tests unchanged; the server links entries by key as before | pass |
| 6 | `engines` carries `displayName`; a 0.11 client is shown by `idName`, else key | `MessageJsonTests#carriesTheDisplayNameAndFallsBackToIdNameThenKey`, server `LinkTests` | pass |
| 7 | Bars: no dot, `user · client`, `#place · Elo ±` from the standings, tooltip with UCI name and key | `PlayerBar.tsx` (`standingText`), `names.test.ts`; screenshot `31` (`#1=` before any game is finished, the Elo appears with the first result) | pass |
| 8 | Every server page shows the shown name, never the key; user and client added where names repeat | `names.test.ts` (`displayNames`), `follow.test.ts`; screenshot `30` (`Stockfish 16` and `Stockfish 16 (2)` of one client in the pairings) | pass |
| 9 | A renamed engine's entry follows, older games keep their name | `DisplayNamesTests` (rename writes the entry and an event, the entry stays active), `GameStoreTests#storesTheNameEachSideWasShownUnder` | pass |
| 10 | PGN `<shown name> (<user>/<client>)` | `PgnTests#namesEachSideByItsDisplayNameWithItsClient` | pass |
| 11 | Rating history continues across a rename, both names listed | `RankingsTests#showsASetupByTheNameOfItsLastGameAndListsEveryNameItPlayedUnder`, `RankingStoreTests` | pass |
| 12 | `V15` backfill | `DisplayNameMigrationTests` (migrates a V14 database with rows) | pass |
| 13 | Architecture rules, palette, no new colour | server and client `./gradlew build` (ArchUnit, `palette.test.ts`); the collision note uses `text-warning` | pass |

Also run: server `./gradlew build` (all tests, ArchUnit, frontend `tsc` and vitest), client `./gradlew build` with the
locally published protocol 0.12 (all tests, ArchUnit, frontend vitest).

## Run by hand

Server in yolo mode with an empty database, two clients with Stockfish 16: `client-a` with two engines without
display names (keys `stockfish-a` and `k7m2q9xd`), `client-b` with one engine named `Fishy`. A round robin of the
three. The client log announced `Stockfish 16 [stockfish-a], Stockfish 16 (2) [k7m2q9xd]`, the client's engine page
marked both, and the server showed `Stockfish 16 (2)` against `Fishy` with `yolo · client-a` and `#1=` in the bars.

## Deviations from the spec

- The client writes the display name as `display-name` in `client.yaml`, like its other keys (`working-directory`,
  `auto-join`); `displayName` written by hand is read too.
- A changed display name reaches the server at once, in a new `engines` message, like F21's auto-join criteria,
  not only after a reconnect.
- The UCI name is kept in memory: after a start the client shows an engine by its file name until it is read (it is
  read on connect, before it is announced, so the server always gets the UCI name).
- Row 3 of a bar shows only the place while an entry has no Elo estimate yet.
