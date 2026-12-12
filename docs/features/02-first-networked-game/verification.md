# F02: Verification

- **Pull requests:** server bestnode-server#6 (protocol and server), client bestnode-client#3, this
  verification bestnode-server (follow-up)
- **Built by:** Claude (F02 thread)
- **Reviewed by:** a second Claude agent, see the pull request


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
| 12 | Client: unknown engine, bad FEN, non-UCI move write nothing to an engine and answer `end` | client `GamesTests#refusesWhatItCannotSendToAnEngine` (no process started, no `position` written) | pass |
| 13 | Client: an assigned game with the fake engine: one process per assignment, `ready`, `position`/`go`, `bestmove` with `engineTimeMs`, `info` at most once per interval, `quit` after `end` | client `GamesTests#playsAnAssignedSeatWithTypedCommandsAndQuitsAfterTheEnd`, `#runsOneProcessPerSeatAndStartsFromTheAssignedPosition`, `#sendsInfoAtMostOncePerInterval`; over a WebSocket: `ServerLinkApplicationTests` (`hello`, `engines`, `pong`, one seat, `quit`) | pass |
| 14 | Client: `stop` stops the engine, its `bestmove` is not sent; a lost connection ends every engine with its children, exit 1 | client `GamesTests#stopsTheSearchAndDropsItsBestMove`, `#theNextSearchIsAnsweredByItsOwnBestMove`, `#anEngineThatIgnoresStopEndsTheSeat`, `#anEndDuringTheSearchStopsItAndQuitsAtOnce`; `ServerLinkHangUpApplicationTests` (hang-up mid-search: engine and child gone, exit 1) | pass |
| 15 | Client: self-play and `server.url` together stop the start, naming both | client `ServerLinkConfigurationTests#selfPlayAndAServerExcludeEachOther` (also engine choice, URL scheme, token length and masking) | pass |
| 16 | Server configuration errors stop the server, naming the property | `StartupChecksTests#namesTheWrongProperty`, `ClientsPropertiesTests` | pass |
| 17 | `game` does not depend on `link`; JDBC only for Flyway; WebSocket API only in `link` | `ArchitectureTests` `GAME_DOES_NOT_DEPEND_ON_LINK`, `NO_JDBC` (new), `ONLY_LINK_TALKS_TO_CLIENTS` | pass |
| 18 | `./gradlew build` green in CI, rules unchanged or added to, no test disabled; embedded PostgreSQL | CI on both pull requests; `EmbeddedDatabase` (zonky, PostgreSQL 18); client rules unchanged | pass |
| 19 | Match by hand with real clients | see below; PGNs in [`match-by-hand.pgn`](match-by-hand.pgn) | pass |

`./gradlew build` locally: all tests green.

## Match by hand (19)

On 2026-12-12 in the build container: the server jar against a local PostgreSQL 16 (no 18 package there)
with `bestnode.link.open: true` and a two-game match (`20s` + `200ms`), and two client jars, `box-a` and
`box-b`, each with the fake engine of F01 (`--slow 300 --infos 6`; no Stockfish package was available).
Both clients signed in with their names, the match waited until both had reported `fake`, then played
two games with swapped colours: 1-0 and 0-1 by checkmate, so `box-a` won 2-0. Each move took about
301 ms, with a lag credit of 1 to 2 ms. Both games were listed by `GET /api/games` and served by
`GET /api/games/{id}/pgn`; the PGNs, with `[%clk]` per move, are in `match-by-hand.pgn`. No engine process
was left after the games. Stopping the server ended both clients with exit code 1.

Found along the way:

- The match's final log line printed half points (`4 - 0`); fixed in this pull request.
- On shutdown the server waits for its graceful-shutdown timeout (30 s) because client WebSockets stay
  open, and the clients then see a close without code (1005). Closing them with 1001 on shutdown belongs
  with reconnects in F06.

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

- **Client: one engine.** Following Peter's 1:1 rule, the client describes and plays one engine: the only
  one configured, or the one `bestnode.server.engine` names (several engines: several clients). The spec
  said it handshakes every configured engine.
- **Client without a mode.** With neither self-play nor `server.url` the client stays up and starts no
  engine, as F01 shipped it, rather than exiting with 0.
- **Client after `stop` and `end`.** An `end` during a search also stops the search, so that `quit`
  follows at once. After a `stop` the engine has `quit-timeout` to answer; otherwise the seat ends with
  `end`, so a late `bestmove` can never answer the next `go`. `info` lines about `currmove` are skipped.
  An `assign` without game or colour is ignored, one without time control answered with `end`.
- **Client token optional.** `hello` carries `bestnode.server.name` and, if set, the token (open servers).

## Notes for later features

- Peter decided on 2026-12-12 that a client runs exactly one engine for now. The protocol keeps the
  `engines` list and seats; the client names the one engine with `bestnode.server.engine`.
- A child process left behind by an engine that exits by itself after `quit` is not ended (only a
  cancelled engine is ended with its children; F01's process executor).
- The client's protocol dependency comes from GitHub Packages; the client repository needs read access to
  the `bestnode-protocol` package (Maven Central in F08).
- Ready-timeout for both sides makes the game not count and stops the match with an ERROR; F05 decides
  what a tournament does then.
- Reactor Netty closes a WebSocket without a code when its inbound frames are cancelled. `link` therefore
  sends the close frame first and fails afterwards (`ClientSocketHandler#refuse`).
- Local builds in a container running as root cannot start embedded PostgreSQL; run the tests as a normal
  user. CI runners are unprivileged.
