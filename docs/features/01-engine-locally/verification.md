# F01: Verification

- **Pull requests:** client [#2](https://github.com/Big-Whoop/bestnode-client/pull/2), server: this one (verification only)
- **Built by:** Claude (thread "Spec and build F01 Engine lokal")
- **Reviewed by:** a second Claude agent that did not write the code: approve, no blocking findings; its
  should-fix findings are applied or listed under deviations

Test classes are in the client, under `src/test/java/ch/fahsel/bestnode/client/`. `./gradlew build`: 87 tests,
1 skipped (the Windows-only `ReactiveProcessTests#aCancelBetweenTheExitAndItsReportEndsTheExit` from F00), no
failures, locally and in CI on `bestnode-client-bld`.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Typed option parsing | `UciOptionParserTests` (Stockfish 17 lines, spaces, keywords in names, malformed lines) | pass |
| 2 | `setoption` only for reported options with fitting values, otherwise exit 1 before the game | `UciCommandsTests#setsReportedOptionsUnderTheirReportedNames`, `#rejectsWhatTheEngineDoesNotTake`, `EngineTests#anUnknownOptionOrAWrongValueStopsTheStartAndSendsNoOption`, `SelfPlayGameTests#anEngineThatCannotStartFailsTheGame`, `SelfPlayFailureApplicationTests#exitsWithOne` | pass |
| 3 | `position` and `go` from typed values; bad FEN and moves rejected | `UciCommandsTests#buildsPositionsFromTypedValues`, `#rejectsFensWithWrongSyntax`, `#rejectsMovesNotInUciNotation`, `#sendsTheClocksInMilliseconds` | pass |
| 4 | A game to a result, PGN that chesslib reads back, exit 0 | `SelfPlayGameTests#playsAGameToItsEndAndWritesItAsPgn`, `SelfPlayApplicationTests#playsTheGameWritesItAndExitsWithZero` | pass |
| 5 | Same engine on both sides runs as two processes | `SelfPlayGameTests#playsAGameToItsEndAndWritesItAsPgn` (two distinct pids) | pass |
| 6 | Late, illegal and exiting engines lose | `SelfPlayGameTests#anEngineThatTakesTooLongLosesOnTime`, `#anEngineThatPlaysAnIllegalMoveLoses`, `#anEngineThatExitsLosesByAbandonment`; their PGN takes the same path as in 4 | pass |
| 7 | Mate, stalemate, repetition, 50 moves, insufficient material | `PositionTests` (all five, from set-up positions), `SelfPlayGameTests#aGameFromASetUpPositionEndsByItsRules` (mate and stalemate in a game) | pass |
| 8 | Clocks reduced by the measured time, increment added, `go` in ms | `ClocksTests`, `SelfPlayGameTests#sendsTheClocksWithEveryGo` | pass |
| 9 | No `uciok`/`readyok` in time: engine and children ended, exit 1 | `EngineTests#anEngineThatDoesNotFinishItsHandshakeIsEnded`, `#anEngineThatDoesNotGetReadyIsEnded`; exit 1 through the same error path as 2 | pass |
| 10 | Stopping during a game ends both engines and their children | `SelfPlayGameTests#cancellingTheGameEndsTheEnginesAndTheirChildren`; by hand: SIGTERM to the boot jar during a game with Stockfish left no engine running (reviewer) | pass |
| 11 | `quit`, and an engine that ignores it is ended | `SelfPlayGameTests#anEngineThatIgnoresQuitIsEnded` | pass |
| 12 | Configuration errors stop the start, naming the property | `SelfPlayConfigurationTests` | pass |
| 13 | Process executor follow-ups | `ReactiveProcessTests#aProcessWithoutATimeoutRunsUntilItExitsOrIsCancelled`, `#logsTheConversationAtDebug`, `#endingAProcessAlsoEndsTheChildrenItStartsMeanwhile`, `#closingTheRunnerDisposesItsOwnScheduler` | pass |
| 14 | Self-play off: no engine starts | `BestNodeClientApplicationTests#startsWithItsProcessRunnerAndNoEngine` | pass |
| 15 | Build green, rules unchanged, nothing disabled | CI on the client pull request; `src/test/java/.../architecture/` untouched | pass |
| 16 | A game between real engines | By hand, boot jar with Stockfish 16 (Skill Level 20) against Stockfish 16 (Skill Level 3), 20s+0.2s: 1-0 by checkmate in 32 moves, PGN written, exit 0. The reviewer repeated it with `UCI_LimitStrength`/`UCI_Elo` set through bracket keys, 3s+0.05s: 1-0 by checkmate, exit 0 | pass |

## Deviations from the spec

- **Late children.** The spec says descendants are ended again once the process has exited. A process that
  has exited has no descendants the JDK can find any more, so the client ends descendants in rounds while
  the process still runs, then the process, then scans once more right after the kill. A child forked
  between the last scan and the kill can still escape. Closing that window needs process groups or job
  objects, which the JDK does not offer.
- **Insufficient material** is checked by the client as FIDE counts it, not with chesslib's
  `isInsufficientMaterial`, which also calls knight against knight and bishop against knight a draw.
- **`TimeControl`** carries fractions of a second when the configuration has them (`3+0.05`); the PGN
  standard only shows whole seconds.
- A default JUnit timeout of 5 minutes was added to the client tests, so that a hanging test fails instead of
  blocking CI.

## Notes for later features

- The typed options are `UciOption.Check`, `Spin`, `Combo`, `Button` and `Text` (sealed, in the client's
  `engine` package), read by `EngineInfo.parse`. F02 moves them to `protocol`.
- `Engine` is the UCI conversation: `run()` must be a branch of the stream that asks it questions (`start`,
  `newGame`, `go`, `quit`); cancelling it ends the engine and its children.
- If writing the PGN fails after a game was played, the client exits with 1. File names have one-second
  resolution and are created with `CREATE_NEW`, so two games started in the same second clash.
- An option name with an underscore or space must be written in brackets in YAML (`"[UCI_Elo]": 1500`);
  without them Spring drops the underscore and the engine reports no such option.
- `endTree` reads `/proc` on whichever thread cancels; fine for now, a candidate for `ReactiveProcess`'s
  scheduler later.
