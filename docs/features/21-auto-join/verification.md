# F21: Verification

- **Pull requests:** server (with protocol 0.11) and client, both from branch `claude/project-thread-s6pyua` (links
  in the PR descriptions). The client PR needs protocol 0.11.0, which the server PR publishes when it merges.
- **Built by:** Claude (the F21 spec thread), after F17 (gauntlet) and F20 (parallel games, protocol 0.10) were
  merged; `EngineDescription` carries F20's `parallel`, `threads`, `hashMb` and then `autoJoin`, the migration is
  `V14__auto_join.sql` (F18 took V13).
- **Reviewed by:** a second Claude agent: no blockers. Fixed after the review: the candidates line and the form's
  "fillable" check no longer count a gauntlet's invited challenger slots, which auto-join never fills; an edit of the
  settings that leaves out `autoJoin` keeps it as stored instead of switching it on; the client sends its engines
  under one lock, so that a change of criteria made while the first `engines` is being built is not lost.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | No `autoJoin` or `enabled: false`: never an entry it did not get by hand | `AutoJoinTournamentsTests#withAutoJoinOffOrWithoutCriteriaTheStartIsAsBefore`; client `AutoJoinPropertiesTests#anEngineThatDoesNotJoinSendsNone`, `ServerLinkApplicationTests` (no criteria in the first `engines`) | pass |
| 2 | Criteria out of range stop the client naming the property, 400 in the client web UI, 4004 on the server | client `AutoJoinPropertiesTests#valuesOutOfRangeAreNamedByTheirProperty` (`max-tournaments: …`, checked by `EngineProperties` at startup as `bestnode.engines[i].auto-join.…`), `UiApplicationTests#addsReadsAndConfiguresAnEngine` (400 for `maxTournaments` 17, 404 for an unknown engine); server `LinkTests` (4004 for criteria out of range, min above max, an unknown variant, a format that is no format name) | pass, see deviations |
| 3 | Matching, each rule on its own | `AutoJoinsTests` (variant, time per side at both boundaries and one millisecond beyond, MultiPV, ponder any/on/off, format, games with every slot counted, owners), `AutoJoinTournamentsTests#anEngineJoinsAtMostItsNumberOfRunningTournamentsByItself`, `#anEntryMadeByHandDoesNotCountAgainstTheTournamentsAtOnce`, `#aCandidateMustBeAbleToEnter` (capability check, F09's pair rule); disconnected clients are not in the lobby; unconfirmed users' clients cannot connect (F05), so they are never candidates | pass |
| 4 | Start with auto-join on: open slots by distinct users, invited slots by their own engines, reproducible draw with a logged seed, empty slots dropped | `AutoJoinTournamentsTests#freeOpenSlotsAreFilledAtTheStartOneEngineEachByDistinctUsers`, `#entriesMadeByHandComeFirstAndKeepTheirSlots`, `#anInvitedUsersEmptySlotIsFilledWithTheirOwnEngine`; `AutoJoinsTests` (same seed, same draw); by hand: `auto-join draw with seed -4037231806595862275 took [yolo/client-b/stockfish (open), yolo/client-a/stockfish (open)] and left out []` | pass |
| 5 | Auto-join off or no candidates: start as before | `AutoJoinTournamentsTests#withAutoJoinOffOrWithoutCriteriaTheStartIsAsBefore`; all tournament tests from before F21 unchanged and green | pass |
| 6 | A failed start leaves no auto entry | `AutoJoinTournamentsTests#aStartThatFailsLeavesNoEngineBehind` | pass |
| 7 | Stored `auto`, badge, withdrawable, plays like any entry; end-to-end | `TournamentRepositoryTests` (`auto` read back), `AutoJoinApiTests` (two clients with criteria, a tournament with two open slots, started, both entries `auto`, the game played to the end); badge in the screenshots below | pass |
| 8 | Changed criteria reach the server at once; candidates on the stream; an entered engine stays | client `ServerLinkApplicationTests` (a new `engines` without reconnecting), `AutoJoinTournamentsTests#candidatesFollowTheConnectedEnginesOnTheStream`; entries are never removed by a change of criteria | pass |
| 9 | Old settings read `autoJoin` false; an older client never auto-joins | `AutoJoinTournamentsTests#entriesMadeBeforeAutoJoinReadAsMadeByHand` (old settings and entries), `EngineDescription` without `autoJoin` is `null` (`MessageJsonTests`) | pass |
| 10 | A gauntlet with one challenger gets its field from auto-join; auto entries never challengers | `AutoJoinTournamentsTests#aGauntletGetsItsFieldFromAutoJoinAndNeverAChallenger` (an invited challenger slot is not filled by auto-join), `AutoJoinsTests#gamesPerEntryCountEverySlot` (field: challenger slots × games per encounter × cycles) | pass |
| 11 | Screenshots | below | pass |

Also run: server `./gradlew build` (all tests, ArchUnit, frontend `tsc` and vitest), client `./gradlew build`
(all tests, ArchUnit, frontend vitest including `autoJoin.test.ts` and `palette.test.ts`).

## Run by hand

Server in yolo mode with an empty database, three clients with Stockfish 16, each with its own settings file:
`client-a` with auto-join on (standard, 0:30 to 10:04 per side, only without pondering), `client-b` on (up to
5:00), `client-c` off. A double round robin "Blitz night", 60+0, three open slots, auto-join on by default;
`client-c` entered by hand. The page showed both other engines as candidates and Start was allowed with one entry.
After the start the tournament ran with three entries, two of them marked auto.

## Deviations from the spec

- **The client resends `engines` when criteria change.** The spec assumed F10 already announces changed engines;
  it does not (it asks for a reconnect). The client now sends a new `engines` message when an engine's auto-join
  criteria change while connected, and only then. The server already accepted a repeated `engines`.
- **Chess960 without `UCI_Chess960`** is refused in the client web UI only once the engine's options have been read;
  at startup the options are not known yet. The server's capability check keeps such an engine out of Chess960
  tournaments in any case.
- **Unknown but well-formed format names** (`[a-z][a-z-]{0,39}`) are accepted and never match, so that a client
  can name a format a newer server has; malformed ones are refused with 4004.
- **Formats after F17** are `round-robin` and `gauntlet`; a double round robin is a round robin with two games per
  encounter.
- **YAML `on`/`off`:** an unquoted `ponder: off` is read by YAML as a boolean; the client takes `true` and `false` as
  `on` and `off`.

## Notes for later

- An unknown variant in `autoJoin.variants` closes the connection with 4004, as the spec says, while an unknown
  format is accepted and never matches. When a new variant comes, older servers would refuse newer clients that
  name it; treating unknown variants like unknown formats would avoid that.
- The candidates list shows the matching engines of all users to everyone who can see the tournament, as the spec
  asks; elsewhere a user sees only their own clients.
- Candidates are recomputed for every registering tournament on each lobby change and game end; cheap at today's
  scale.

## Screenshots

Client, engine dialog, auto-join section (light, dark):

![Auto-join section, light](screenshots/client-auto-join-light.png)
![Auto-join section, dark](screenshots/client-auto-join-dark.png)

Client, engines list with the criteria in one line:

![Engines, light](screenshots/client-engines-light.png)
![Engines, dark](screenshots/client-engines-dark.png)

Server, tournament page while registering: the candidates line and list:

![Candidates, light](screenshots/server-before-light.png)
![Candidates, dark](screenshots/server-before-dark.png)

Server, after the start: the entries with the "auto" badge:

![Started, light](screenshots/server-after-light.png)
![Started, dark](screenshots/server-after-dark.png)
