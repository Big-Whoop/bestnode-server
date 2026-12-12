# F06: Verification

- **Pull requests:** server (protocol 0.6, server, web UI, ADR 0021, docs) and client (reconnecting, web UI
  state), both from branch `claude/project-thread-76ttjt`
- **Built by:** Claude (F06 thread)
- **Reviewed by:** a second Claude agent: no blockers; fixed with tests: a replacement game that did not count
  (or was lost in a crash before its first write) started again from the original position instead of the
  interrupted one; the shutdown timeout ran behind the input being carried out instead of beside it; a client
  reconnecting at once to the stopping server was accepted; the client's reconnect loop nested one level per
  attempt (now `expand`); the returned seat was listened to after its `assign` went out; the game page said
  "continues" for a forfeited pairing. Kept as specified: the window also runs while a returned client starts
  its engine (the spec counts "back and moving" within the window).

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | `running_game` row with FEN, clocks and moves after each move; gone at the end | `InterruptedGamesStorageTests#aGameWrittenMoveByMoveIsContinuedAfterACrashAndItsPartIsStored` (embedded PostgreSQL); `Effects.ForgetRunningGame` on every end in `InterruptedGamesTests` | pass |
| 2 | Shutdown interrupts running games, stores the part, pairing `interrupted` at the position before the half-move, clients closed with 1012, no thread blocked | `InterruptedGamesTests#theServerStopsTheRunningGamesAndStartsNoOther`, `ArbiterTests#theServerInterruptsAGameWhereItIs`, `GameRunnerTests#anInterruptionStopsTheGameWhereItIs`, `RestartTests#aGameInterruptedByAStopIsContinuedByAReplacementGameAfterTheStart` (1012 on both clients); ArchUnit rules and `DroppedSignalsExtension` on every test | pass |
| 3 | After a new start the replacement game comes first, starts from the stored FEN and clocks, counts, PGN with `SetUp`/`FEN` naming the part; a crash's `running_game` the same | `RestartTests` (two application contexts on one database), `InterruptedGamesTests#aGameTheServerInterruptedIsContinuedFirstByAReplacementGame`, `#aGameLeftBehindByACrashIsContinuedFromItsLastWrittenMove`, `InterruptedGamesStorageTests` (PGN, `continues`, `continuedBy`) | pass |
| 4 | Client lost: back in time plays on with the clock that ran; away during the opponent's turn gets the move; window passed interrupts before the half-move and waits | `ArbiterTests#aSideBackInTimeMovesWithTheClockThatRanSinceItsGo`, `#aSideAwayDuringTheOpponentsTurnGetsTheMoveWhenItIsBack`, `#aSideThatIsNotBackInTimeInterruptsTheGameBeforeItsHalfMove`; `GameRunnerTests#aClientBackInTimeGetsItsSeatOnTheNewConnection`, `#aLostConnectionThatIsNotBackInTimeInterruptsTheGame` (virtual time); `InterruptedGamesTests#aGameAClientInterruptedWaitsForAResume` | pass |
| 5 | Resume plays the replacement first; 409/404; withdrawn entrant forfeits; unresumed forfeited after `overtime` (at once with 0), tournament finishes | `InterruptedGamesTests#aGameAClientInterruptedWaitsForAResume`, `#withoutOvertimeTheLastGameThatWaitsForAResumeIsForfeitedForTheSideThatInterruptedIt`, `#theOvertimeForfeitsWhatWasNotResumedWhenItRunsOut`, `#aWithdrawnEntrantForfeitsItsInterruptedGame` | pass |
| 6 | A new sign-in of a connected name replaces the old connection (4005) | `LinkTests#aNewConnectionOfTheSameClientReplacesTheFormerOne`, `OpenLinkTests` | pass |
| 7 | Protocol 0.6 `assign` with clocks; a 0.5 client plays replacement games | `MessageJsonTests` (assign with `whiteMs`/`blackMs`); the client of this run is on protocol 0.5.0 and played every replacement game below | pass |
| 8 | Client reconnects with the backoff after a lost signed-in connection; not after a UI disconnect, refusal or incompatible protocol; offline at start; engines quit | client `BackoffTests`, `ConnectionsApplicationTests#reconnectsAfterARestartOfTheServerWithoutKeepingTheEngine`, `#aRefusalOrAReplacementAfterTheSignInEndsReconnecting`, `#keepsTryingAServerThatIsGoneUntilTheUserDisconnects`, `#aRefusalIsShownAndTheClientStaysOffline`, `ServerLinkHangUpApplicationTests#endsTheSearchingEngineWithItsChildrenAndReconnectsWithoutIt` | pass |
| 9 | UI: `interrupted`, Resume, links between parts, reconnect countdown; client `reconnecting` | `gameState.test.ts` (away, back, end text, countdown), `tournamentState.test.ts` (waiting for resume), `tournamentForm.test.ts` (overtime); client `connection.test.ts`; screenshots below | pass |
| 10 | `./gradlew build` green in CI in both repositories, rules unchanged, no test disabled | CI on both pull requests; no ArchUnit rule touched. Two client tests that asserted F10's "a lost connection stays lost" now assert the reconnect the spec replaces it with | CI |
| 11 | By hand with Stockfish: (a) SIGTERM restart, (b) short cut, (c) long cut and Resume; (a) again on the dev server | Below | pass locally; dev server after the merge |

## The run by hand (11)

A local PostgreSQL 16, the server jar with `bestnode.link.open=true`, and two client jars `alpha` and `beta`
with Stockfish 16 (`Threads 1`, `Hash 16`), each connected through a small TCP proxy of its own so that its
network can be cut by stopping the proxy. Tournament "F06 by hand": double round robin, 180+2, overtime 1 h.

- **(b) Short cut.** In game 1.1.1 after 1. e4 e5, `beta`'s proxy was stopped during white's turn. The server
  logged `black's client lost its connection; waiting 8552 ms for it` (5 % of 171 s); white played 2. Nf3
  meanwhile. The proxy came back after 3 s, the client reconnected on its third attempt (at once, 1.0 s,
  1.7 s), the server logged `black's client is back`, and black got 2. Nf3 with its `go` and answered
  2... Nc6 with a fresh engine, its clock having run the whole time.
- **(a) Server restart.** After 4. O-O the server got SIGTERM: `The server stops: 1 running games are
  interrupted`, `game 1.1.1 was interrupted after 7 moves (the server restarted), continued by a replacement
  game`, both clients closed with 1012. Both clients reconnected by themselves; the new server logged
  `game 1.1.1 alpha/sf - beta/sf starts (…, a replacement game)` from
  `r1bqkb1r/pppp1ppp/2n2n2/1B2p3/4P3/5N2/PPPP1PPP/RNBQ1RK1 b kq - 5 4` with 170 766 / 137 847 ms, exactly the
  clocks after 4. O-O. The stored part ends `4. O-O {Interrupted: the server restarted} *`. A second restart
  later did the same for game 1.1.2 (after 1 move) while 1.1.1 was waiting for a resume.
- **(c) Long cut.** In the replacement game, `alpha`'s proxy was stopped for 25 s: `white's client lost its
  connection; waiting 7041 ms`, then `interrupted after 17 moves: white's client did not come back in time`,
  `waiting for a resume`; the pairing kept `r1bqnrk1/pp1pbppp/2p5/8/8/4N3/PPPP1PPP/R1BQRBK1 w - - 2 13` with
  141 100 / 119 642 ms and `by: alpha/sf`. Game 1.1.2 started as soon as both clients were back. Resume was
  pressed in the games list; the pairing became ready and its replacement played after 1.1.2.
  Game 1.1.2 (its own replacement after the second restart) ended 1/2-1/2 at 19:14:42; the resumed 1.1.1
  started at once as `game 1.1.1 alpha/sf - beta/sf starts (…, a replacement game)` and ended 1/2-1/2 by
  threefold repetition, and the tournament finished with both results counted.

Screenshots: [games list with "Interrupted games" and Resume](screenshots/games-list.png),
[interrupted game page](screenshots/interrupted-game.png) (stored before the `reason` column was added during
this run, so without its reason), [replacement game linking to its part](screenshots/replacement-game.png).

## Deviations from the spec

- A client closed with 4005 (another client signed in under its name) does not reconnect, besides the
  refusals 4000 to 4004 of the spec: reconnecting would replace the other client, which would replace it in
  turn (ADR 0021).
- The interrupted game shows "Interrupted at move N" with the reason when it is known; games stored before
  F06 have none.
- (a) on the dev server is done after the merge, on `main`, so that the dev database migrates the final `V5`.
