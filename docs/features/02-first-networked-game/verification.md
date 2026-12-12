# F02: Verification

- **Pull requests:** server (this one; protocol and server), client (follows once F01 is merged)
- **Built by:** Claude (F02 thread)
- **Reviewed by:** a second Claude agent, see the pull request

This file covers the server and the protocol. The client's criteria (12 to 15) and the run by hand (19)
are added with the client pull request.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Every message round-trips through JSON; unknown fields ignored, unknown `type` rejected | `MessageJsonTests` (all) | pass |
| 2 | 4001 unknown token, 4002 other major, 4000 no `hello`/malformed/first message not `hello`, 4003 second connection | `LinkTests#refusesAnUnknownToken`, `#refusesAnotherMajorVersion`, `#refusesAClientWithoutHello`, `#ignoresMessagesForSeatsTheClientDoesNotHoldButClosesOnMalformedOnes`, `#refusesASecondConnectionOfTheSameClient`; frames over `max-frame` close with 1009: `#closesOnAFrameOverTheLimit` | pass |
| 3 | `hello` answered with `hello` and `ping`; RTT median follows the `pong` times | `LinkTests#signsInAnswersHelloAndPings`; median: `RoundTripsTests` with explicit times | pass, see deviations |
| 4 | Two-game match between two test clients: colours swap, both stored, `/api/games` lists them, PGN read back by chesslib with moves, result and `[%clk]` | `MatchTests` (real WebSockets, embedded PostgreSQL, random legal moves: stored, listed, PGN parses with the stored result and moves); the same moves and exact `[%clk]` values read back: `PgnTests` | pass |
| 4a | A game of an engine without `id name` is stored | `GameStoreTests`, `PgnTests#leavesOutAnEngineIdTheEngineDidNotReportAndControlCharacters` | pass |
| 5 | The match waits for a missing client or engine | `MatchTests` (no `assign` while only one client is connected, nor while the other reports the wrong engine) | pass |
| 6 | Charged time = elapsed − min(rtt, elapsed − engineTimeMs, cap), never a negative credit; increment added; `go` carries the clocks | `ArbiterTests#chargesTheMeasuredTimeLessTheLagCredit` (honest, zero, inflated, capped, no RTT yet), `#setsTheDeadlineToTheRemainingTimePlusTheCappedRoundTrip`; in virtual time: `GameRunnerTests#chargesTheMeasuredTimeLessTheRoundTripAndFlagsALateSide` | pass |
| 7 | Time forfeit by a late `bestmove` and by charged time; draw against lone king, K+N, K+B | `ArbiterTests#aSideWhoseDeadlinePassesLosesOnTime`, `#aMoveThatTookLongerThanTheRemainingTimeLosesOnTime`, `#aFallingFlagAgainstAnOpponentWhoCannotMateIsADraw`; `GameRunnerTests` (deadline in virtual time) | pass |
| 8 | Non-UCI and illegal moves lose by rules infraction | `ArbiterTests#aMoveThatIsNotUciNotationLosesByRulesInfraction`, `#anIllegalMoveLosesByRulesInfraction` | pass |
| 9 | Closed connection, client `end`, missed `ready-timeout` lose by abandonment; the opponent gets `end` | `ArbiterTests#anEngineThatFailsOrALostConnectionLosesByAbandonment`, `#aSideThatIsNotReadyInTimeLosesAndNeitherMeansTheGameDoesNotCount`; `GameRunnerTests#aLostConnectionEndsTheGame`, `#aSideThatIsNotReadyInTimeLoses` | pass |
| 10 | Checkmate, stalemate, threefold, fifty moves, insufficient material | `ArbiterTests#checkmateWinsForTheSideThatMated`, `#drawnPositionsEndTheGame`, `#threefoldRepetitionIsADraw` | pass |
| 11 | Another client's seat, `bestmove` out of turn, unexpected `ready`: ignored, logged, no change | `LinkTests#ignoresMessagesForSeatsTheClientDoesNotHoldButClosesOnMalformedOnes`; `ArbiterTests#ignoresABestMoveOutOfTurn`, `#ignoresAReadyThatIsNotAwaited`, `#ignoresEverythingAfterTheEnd` | pass |
| 12–15 | Client | client pull request | open |
| 16 | Server configuration errors stop the server, naming the property | `StartupChecksTests#namesTheWrongProperty`, `ClientsPropertiesTests` | pass |
| 17 | `game` does not depend on `link`; JDBC only for Flyway; WebSocket API only in `link` | `ArchitectureTests` `GAME_DOES_NOT_DEPEND_ON_LINK`, `NO_JDBC` (new), `ONLY_LINK_TALKS_TO_CLIENTS` | pass |
| 18 | `./gradlew build` green in CI, rules unchanged or added to, no test disabled; embedded PostgreSQL | CI on this pull request; `EmbeddedDatabase` (zonky, PostgreSQL 18) | pass (server) |
| 19 | Match by hand with real clients | client pull request | open |

`./gradlew build` locally: all tests green.

## Deviations from the spec

- **Open server (Peter, 2026-12-12).** Tokens are optional: with `bestnode.link.open: true` a client signs in
  with `hello.name` alone; names in `bestnode.clients` still need their token, and the match may then name
  clients that are not configured. Default is `false`. Tested in `OpenLinkTests` and
  `LinkTests#refusesANameWithoutTokenWhenNotOpen`. `hello` has a `name` field for this.
- **Seats.** Every message about a game carries `color` next to `gameId` (`assign`, `ready`, `go`, `info`,
  `bestmove`, `stop`, `end`), and the server sends `end` once per seat. The spec's fields named the game
  only, which is ambiguous when one client plays both sides. Recorded in ADR 0015.
- **`info.ply`.** `info` has a `ply` field (the number of moves in the position searched), which F03 asked
  for, so that F03 needs no protocol change.
- **Game events.** `game` publishes `GameStarted`, `MoveMade` (clocks after the move, lag credit),
  `InfoReceived` and `GameEnded` on `GameEvents`, a hot stream nobody reads until F03.
- **RTT median in virtual time.** The median is tested with explicit times on `RoundTrips` rather than with
  Reactor's virtual time; the times it gets in the server come from Reactor's `timestamp`, which the game
  tests run in virtual time.
- **Close reasons** are cut to the 123 bytes WebSocket allows.
- The table `game` also stores `round`.
- **ADR 0015 instead of editing ADR 0005.** The spec said the build updates ADR 0005; decisions are changed
  by new records (`docs/decisions/README.md`), so ADR 0015 extends it.
- **Hardening from the review.** A negative `engineTimeMs` counts as 0; a game whose client left before the
  assignment is not stored and the match waits again; engine names and ids must be printable (4000
  otherwise); client reasons are cleaned before logs and PGN; seat messages are buffered per seat.

## Notes for later features

- Peter decided on 2026-12-12 (F05 thread) that a client runs exactly one engine for now. The protocol
  keeps the `engines` list and seats; the client pull request decides how its configuration names the one
  engine.
- Ready-timeout for both sides makes the game not count and stops the match with an ERROR; F05 decides
  what a tournament does then.
- Reactor Netty closes a WebSocket without a code when its inbound frames are cancelled. `link` therefore
  sends the close frame first and fails afterwards (`ClientSocketHandler#refuse`).
- Local builds in a container running as root cannot start embedded PostgreSQL; run the tests as a normal
  user. CI runners are unprivileged.
