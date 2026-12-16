# F46: Verification

- **Pull requests:** server (this pull request, protocol 0.18), client (follows once protocol 0.18.0 is published)
- **Built by:** Claude (project thread "Rank setups by fixed features, no 180-day window")
- **Reviewed by:** a second Claude agent; its findings were fixed before merging (the web UI's route for a setup by id, old links before the first computation, snapshot history per variant, a temporary view in V28, indexes on the games' setups, a tie-break in the games' order)

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | A rated game records each side's features; its setup is user, client, key, `id name`, processor, Threads, Hash | `GameStoreTests#storesWhatEachSideRanWithForItsSetup`, `RankingStoreTests#assignsTheSetupsOfNewGamesFromWhatTheirSidesRanWith` | pass |
| 2 | Other Threads, Hash, processor or `id name` is another setup; the first features again add to the first setup | `RankingStoreTests#givesEachSetOfFeaturesItsOwnSetupAndCompletesSetupsWithUnknownValues`, `RankingsTests#ratesEachEngineVersionAsASetupOfItsOwnAndShowsItsPage` | pass |
| 3 | Renaming does not change the setup | the display name is no feature (`RankingStore.setupOf` does not read it); `RankingsTests#showsASetupByTheNameOfItsLastGame…` (two names, one setup) | pass |
| 4 | Rated games older than 180 days count | `RankingStoreTests#readsAllCountedGamesOfRatedTournamentsOfTheVariantWithTheirSetups` (a game 200 days later is read) | pass |
| 5 | Migration gives every rated game setups; unknown hardware is completed by the first matching game; snapshot history kept | `SetupMigrationTests`, `RankingStoreTests#givesEachSetOfFeatures…` (legacy setup completed) | pass |
| 6 | A 0.17 client's setup has an unknown processor and is completed after the update | `RankingStoreTests#givesEachSetOfFeatures…` (`oldClient` / `oldClientUpdated`) | pass |
| 7 | Setup endpoint by id with features, history, games, the engine's other setups; old path answers the last played setup | `RankingController#setup`/`#lastSetup`; JSON shape in `RankingStoreTests#writesRankingsAndSetupPagesAsTheWebUiReadsThem`; web UI `router.test.ts` | pass |
| 8 | Pages show version, threads, hash, processor; setup page lists other setups; no 180-day text | `rankings.test.ts` (`featuresText`, `shortProcessor`); screenshots in `verification/`; `grep -ri "180 days"` finds none in the web UI | pass |
| 9 | Swiss seeds by the setup of the current features, else the last played setup | `RankingsLifecycleTests#seedsAnEngineByTheSetupOfItsFeaturesElseByItsSetupThatPlayedLast`, `SwissTournamentsTests#seedsByTheRanking…` | pass |
| 10 | Client sends `processor` (0.18); server accepts 0.17 | `MessageJsonTests` (round trip), `ConnectionTests#takesTheProcessorAClientNamesOrTreatsItAsUnknown`; client `ServerLinkApplicationTests` | pass |

Only existing named palette colours are used (`palette.test.ts` unchanged and green).

## Deviations from the spec

- Setups are assigned when the rankings are computed (at most a minute after a game), not in the game's own
  transaction: one writer, oldest game first, so completing a setup cannot race. The game records its features at
  the start as specified.
- `rating_snapshot` is kept unchanged for the release before (migrations only expand, ADR 0047); the snapshots are
  copied into the new `setup_rating` table, keyed by setup id. A later release may drop `rating_snapshot` with a
  contract note.
- A side whose engine was away (its features unknown, e.g. a game resumed after a restart) goes to the engine's
  setup with that `id name` that played last.
- A processor name that is blank, longer than 100 characters or has control characters counts as unknown rather
  than refusing the client.

## Notes for later features

- The fit runs over all rated games every time; at today's counts this takes well under the minute tick. If it ever
  grows too slow, cache the per-variant game list instead of adding a window back.
