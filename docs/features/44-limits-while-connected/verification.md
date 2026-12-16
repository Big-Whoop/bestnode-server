# F44: Verification

- **Pull requests:** server [#161](https://github.com/Big-Whoop/bestnode-server/pull/161) (protocol 0.17), client [bestnode-client#50](https://github.com/Big-Whoop/bestnode-client/pull/50), this pull request
- **Built by:** Claude (project thread "Change client resources while connected")
- **Reviewed by:** a second Claude agent, on both pull requests; its blockers were fixed before merging (see below)

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Limits card editable while connected; engines matrix, pick, *Measure all again*, Engines tab locked (UI and API 409); banner | client `LimitsWhileConnectedApplicationTests#engineSettingsStayLockedWhileTheLimitsChange` (pick 409, measure 409), `ConnectionsApplicationTests` (engines 409); screenshot `01-limits-connected-*` | pass |
| 2 | A raise is in force at once; a waiting game starts in the next pass | server `LimitsWhileConnectedTests` (raise from one game to two, the second pending game starts); client `#aRaiseIsInForceAtOnceAndRemembered`; the guard admits up to the asked limits until the answer arrives (`SettingsFileTests#theGuardAdmitsWhatARaiseAsksFor…`) | pass |
| 3 | A lowering everything committed fits applies at once, no dialog | server `LimitsWhileConnectedTests` (fitting lowering); the Play tab saves without a dialog when the check answers `lowering: false` | pass |
| 4 | Dialog with committed numbers and per choice exactly what the server ends and withdraws | server `LimitsWhileConnectedTests` (impact contents equal what *now* and *after the games* then do); client `lowering.test.ts` (texts); screenshots `02`–`05` | pass |
| 5 | *Now*: every running game listed, OK only when the ticked games free enough (boundary exact), exactly those end, stale selection refused, one seat abandoned with the reason, both seats aborted and replayed, entries withdrawn by F22's rule, share only auto | server `LimitsWhileConnectedTests` (chosen games, both-seats abort, refusal with fresh impact, share); client `lowering.test.ts#lowering now` (boundary, share); screenshots `04` (not enough, OK disabled) and `05` (enough) | pass |
| 6 | *After the running games*: nothing new beyond, nothing ended, entries withdrawn after their game, done when in use fits, guard never refuses | server `LimitsWhileConnectedTests` (after-games, withdrawal after the game); client guard keeps the limits before the lowering while it is pending (`SettingsFileTests`) | pass |
| 7 | *After the running tournaments*: nothing ended, new entries refused with the message, done at the end or earlier when everything fits | server `LimitsWhileConnectedTests` (after-tournaments, refusal text, early settle) | pass |
| 8 | Pending lowering survives client restart, server restart, reconnect; shown on Status and Play with *Lower now…* and *Keep the current limits* | client `#aLoweringThatDoesNotFitIsCheckedAndNeedsAChoice` (remembered in the settings file, announced again on reconnect, keep), `SettingsFileTests` (written and read back); server `LimitsWhileConnectedTests` (announced lowering on connect); screenshots `06`, `07` | pass |
| 9 | Limits lowered offline: nothing withdrawn on connect, pending after the tournaments | client `#limitsLoweredOfflineAreAnnouncedAsALoweringAfterTheRunningTournaments`, `SettingsFileTests` (a pending after-games lowering becomes after-tournaments when the limits are set again offline); server `LimitsWhileConnectedTests` (F22 reconnect withdrawal skipped while pending) | pass |
| 10 | Changed commitment between check and confirmation answers a fresh impact | server `LimitsWhileConnectedTests` (changed meanwhile, other limits than checked) | pass |
| 11 | 0.17 messages round-trip; a 0.16 client keeps F22's lock | `MessageJsonTests`; server `LinkTests` (0.16 refused with MALFORMED); client `#aServerBeforeProtocol017KeepsTheLimitsLocked` | pass |
| 12 | Only existing named palette colours | `palette.test.ts` unchanged and green (warning, danger, success, primary, info-strong) | pass |
| 13 | Screenshots | `verification/` (mocked API, built client UI): `01` Limits card while connected, `02`–`05` the dialog with each choice, light and dark, `06` Status tab and `07` Play tab with the pending lowering | pass |

F43's online overview now shows the limits in force and a pending lowering at the client (`OnlineTests#adminsSeeTheLimitsInForceAndAPendingLowering`, `online.test.ts`).

## Deviations from the spec

- A game's row in the dialog shows no move count (`LimitsImpact.Game` has none); the time *after the running games* takes is not estimated from the clocks.
- *After the running games* lists all running games of the client, not only those that keep the limits from dropping.
- The pending line shows only while connected; offline the lowering waits in the settings file per server (`bestnode.server-limits`) and shows again after connecting.
- The lowering is announced in `engines.lowering`, beside `limits`, not inside `Limits`.
- Away engines' games (F12) are not counted in the impact; a both-seats game with one engine away counts as one seat; a both-seats game with one withdrawn entry is lost by that seat, not replayed.
- Limits requests are handled in the order of the connection's inbound messages.
- *Keep the current limits* writes the limits before the lowering back to the settings file, automatic where the automatic value is the same, memory to 0.1 GB.
- Review fixes: the client's guard admits up to the asked limits until the server answers a raise (an `assign` can overtake the answer), and keeps the limits before a lowering after the running games while it is pending (running games may be assigned again after a reconnect).
