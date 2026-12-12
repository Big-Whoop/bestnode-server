# F10: Verification

- **Pull requests:** client [bestnode-client#8](https://github.com/Big-Whoop/bestnode-client/pull/8) (web UI, settings file,
  connecting by hand, ADR 1003); server: this document and the spec status
- **Built by:** Claude (F10 thread)
- **Reviewed by:** a second Claude agent (changes needed: `node_modules` and `dist` were committed; an assign
  could slip in between the drain check and recording it, and an assign without game or colour held the drain
  forever; a failed settings write left the change live; an engine change could overwrite options saved at the
  same time; two clients on one machine shared the cookie; the wrong-key map was never pruned; after-games while
  draining became "now", and a loss while draining showed as a clean disconnect; `007` was saved as `7`. All
  fixed, with tests where they can be shown; the second-start detection is listed under deviations.)

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Starts offline, connects only when asked | `ConnectionsApplicationTests` (every test connects by hand; nothing connects before), by hand (below) | pass |
| 2 | Loopback by default, browser opened with the key or only logged; `0.0.0.0` with WARN, one address per interface, machine address served, foreign `Host` 403, allowed name served, 11th wrong key 429 | `UiApplicationTests#writesItsAddressWithTheKeyNextToTheSettings`, `#answersOnlyToItsOwnHostNames`; `UiStartApplicationTests#beyondLoopbackItAnswersToTheMachinesAddressesAndTheAllowedNames`; by hand with `--bestnode.ui.address=0.0.0.0` (below) | pass |
| 3 | 401 without cookie, 403 wrong `Host`, 403 foreign or missing `Origin`, 401 wrong key, cookie + redirect with the key; second start hands over and exits 0; port in use names `bestnode.ui.port` | `UiApplicationTests#letsInOnlyTheBrowserWithTheCookie`, `#answersOnlyToItsOwnHostNames`, `#takesChangesOnlyFromItselfAndAsJson`; `UiStartApplicationTests#aSecondStartWithTheSameSettingsHandsOverToTheFirst`, `#aPortInUseStopsTheClient`; hand-over also by hand | pass |
| 4 | Settings file round trip, defaults not written, invalid refused with 400 and file unchanged, atomic and owner-only, F02 `bestnode.server.url` taken over once | `SettingsFileTests` (all), `UiApplicationTests#keepsServersAndNeverShowsATokenAgain`, `ConnectionsApplicationTests#takesOverTheServerOfF02WithoutConnecting`, `optionsForm.test.ts` (`saves only values that differ from the defaults`) | pass |
| 5 | Engines API; reading options with type, default, bounds, vars; a failing engine reports its error; reading counts against `loaded` | `UiApplicationTests#addsReadsAndConfiguresAnEngine`, `#reportsAnEngineThatDoesNotStart`; `GamesTests#describesTheEngineWithItsTypedOptions`; `MachineTests#readingAnEngineTakesALoadedSlot`, `#theLimitsAreReadWhenTheyAreNeeded` | pass, see deviations |
| 6 | Connect, second connect 409, disconnect now ends the engine, after games refuses new assigns and closes after the last, 4001 refused, lost, on the SSE stream | `ConnectionsApplicationTests#connectsToOneServerAtATimeWithoutTheDisabledEngine`, `#disconnectingNowEndsTheEngineOfARunningGame`, `#disconnectingAfterTheGamesRefusesNewOnesAndLeavesWhenTheLastEnds`, `#aRefusalIsShownAndTheClientStaysOffline`; `ServerLinkHangUpApplicationTests` (lost); `UiApplicationTests#streamsTheSettingsTheConnectionAndTheLog` | pass |
| 7 | Disabled engine not announced; a game whose engine is changed or removed plays to its end | `ConnectionsApplicationTests#connectsToOneServerAtATimeWithoutTheDisabledEngine`, `#aGameWhoseEngineIsRemovedPlaysToItsEnd` | pass |
| 8 | Files API lists, marks executables, 400 for a non-folder, reads no contents | `UiApplicationTests#addsReadsAndConfiguresAnEngine` (files part); `LocalMachine.list` reads only names and attributes | pass |
| 9 | UI logic (Vitest) | `optionsForm.test.ts` (types, defaults, reset, only changes saved, tournament options read-only, unknown options dropped), `connection.test.ts` (disconnect choice, time controls), `limits.test.ts`, `reconnect.test.ts`, `router.test.ts`: 17 tests | pass |
| 10 | `./gradlew build` green in CI, rules unchanged or added to, no test disabled | CI on the client pull request; one ArchUnit rule added (`ONLY_THE_UI_SERVES_HTTP`), none changed | CI |
| 11 | By hand with Stockfish and a local server | Below | pass |

## The run by hand (11)

A local PostgreSQL 16, the server jar of `main` (F09 merged) with `bestnode.link.open=true`, and the client jar
with Stockfish 16 (`/usr/games/stockfish`) and an empty home folder. The browser was Chromium driven by
Playwright, desktop 1280×860 and an iPhone 13 profile, light and dark.

- **Start.** The client started offline, created `~/.bestnode/ui-key` (owner-only) and logged
  `The web UI is at http://localhost:8357/?key=…`; with no desktop in the container it logged "No browser can
  be opened on this machine; open the address above" instead of opening one
  ([status, offline](screenshots/status-offline.png)).
- **Engines.** `stockfish` and `stockfish-weak` were added (command by file selector in an earlier run, typed
  here), their options read and changed: Hash 64 and Threads 2, Skill Level 3
  ([options form](screenshots/engine-options.png)); `stockfish-weak` was later disabled
  ([engines](screenshots/engines.png), [phone, dark](screenshots/engines-phone-dark.png)).
- **Limits and servers.** Busy set to 2 ([general](screenshots/general.png)); servers `local` and `homelab`
  ([servers](screenshots/servers.png)). The file afterwards:

  ```yaml
  bestnode:
    engines:
    - name: stockfish
      enabled: true
      command: /usr/games/stockfish
      arguments: []
      options:
        Threads: 2
        Hash: 64
    - name: stockfish-weak
      enabled: false
      command: /usr/games/stockfish
      arguments: []
      options:
        '[Skill Level]': 3
    limits:
      loaded: 2
      busy: 2
    servers:
    - id: local
      url: ws://localhost:8080/ws/client
      name: box
      connect-timeout: 10s
    - id: homelab
      url: wss://bestnode.example.org/ws/client
      name: box
      connect-timeout: 10s
  ```

- **Playing.** Connected to `local`, the client described both engines (`2 loaded and 2 busy at most`), and a
  double round robin "F10 check" (20 s + 0.2 s, MultiPV 2) between `box/stockfish` and `box/stockfish-weak`
  was played on it: the status page showed both seats with clocks, the load and the log
  ([light](screenshots/status-playing-light.png), [dark](screenshots/status-playing-dark.png),
  [phone](screenshots/status-playing-phone.png)); "Watch" linked to `http://localhost:8080/games/<id>`, the
  server's game page.
- **Disconnect after the games.** During a game "Disconnect" asked
  ([dialog](screenshots/disconnect-dialog-phone.png)), "After the running games" showed "Disconnecting after
  the running games" with "Leave now" ([disconnecting](screenshots/disconnecting.png)); the game ended by mate,
  the client logged "The running games have ended; disconnecting" and the server "Client box disconnected";
  the next game waited for it.
- **Restart.** A second start with the same settings file while the first ran logged "A BestNode client with
  the settings … already runs; opening its web UI" and exited. After stopping the first, the client came up
  offline with the same engines, limits and servers ([restart](screenshots/restart-offline.png)); connecting
  again played the waiting game 1.1.2 (0-1 by mate) and the tournament finished. A further game was left with
  "Now": both engine processes were ended at once and the client was offline.
- **0.0.0.0.** A second client with its own settings and `--bestnode.ui.address=0.0.0.0 --bestnode.ui.port=8358`
  logged the WARN about plain HTTP and one address per interface (`http://192.0.2.2:8358/?key=…`,
  `http://vm:8358/?key=…`). With curl: the key at the machine's address 303, the same with `Host: evil.example`
  403, the API without cookie 401, the 11th wrong key 429.

**Found and fixed by this run:** the colour column read every seat as black (the protocol writes colours in
lower case); a 20 s time control was shown as `0.3333333333333333+0.2`, now `20s+0.2`; on a phone the status
page was wider than the screen (the games table now scrolls inside its card); a disconnect after the games
closed the connection before the engines had quit, so they were ended instead (the seats are now completed and
the close waits for every engine to quit); while waiting for the games the Disconnect button was disabled, it
is now "Leave now".

## Deviations

- **A second start** finds the running client by an OS file lock on `ui.lock` next to the settings file, not by
  `GET /api/ping` with the key from `ui-key` as the spec says: a lock cannot be fooled by a stale key file or by
  another program on the port. It then opens the browser on the address in `ui-key` and exits with 0, as
  specified.
- **The UI cookie** is named `bestnode-ui-<port>`, not `bestnode-ui`, so that two clients on one machine keep
  their own.

- **Reading options while the limits are full** waits for a free loaded slot by checking every 250 ms
  (`Mono.delay`), not on a signal; it is a rare and short wait.
- **The engine's `id name`** shown on the engines page is the one of the last read or connect in this run of
  the client; after a restart an engine shows it again once it has been read or the client has connected.
- **A quit engine can be logged as "Ending … and its children"** when its seat ends right after the quit (F09
  behaviour: the process runner logs the end also for a process that is already over). Not changed in F10.
- **Windows and macOS** are untested; the browser is opened through `java.awt.Desktop`.
