# BestNode protocol

The messages between a BestNode client and server, as plain Java records (`ch.fahsel.bestnode.protocol`), licensed
under the [Apache License 2.0](LICENSE) so that clients and other tools can use them. This file is an overview; each
record's Javadoc is the reference, and the decisions behind it are server ADRs 0005, 0015, 0016, 0019, 0035 and 0037.

## Connection

A client opens one WebSocket to `wss://<server>/ws/client` (`ws://` only on a local network) and keeps it. Every frame
is one JSON object whose `type` names the message; unknown fields are ignored, so a minor version can add fields, and
an unknown `type` is refused. Frames are at most 64 KB.

1. The client sends `hello` with its protocol version, its software and its token (a client signs in to a user's
   account by device authorization in the server's web UI; a server in yolo mode takes a name instead).
2. The server answers `hello` with the name the client plays under, `username/client`.
3. The client sends `engines`: each engine with what it reported in its UCI handshake (name, author, options) and its
   measured footprint, and the client's hard limits (threads, memory, auto-join share). Since 0.18 it also names the
   processor it runs on (`processor`), which the rankings count as part of a setup (F46, ADR 0062).
4. From then on the server sends `ping` every 5 s; the client answers `pong` with the same nonce at once. The round
   trips are the server's lag compensation.
5. Since 0.15 the server may send `maintenance` at any time: an update is scheduled (`phase: "scheduled"`), the
   client gets no more game before it (`"free"`), the update starts now (`"update"`) or was cancelled
   (`"cancelled"`), with `at`, the needed `client` version and `reconnectAt`, before which the client does not
   connect again (F27, ADR 0046). The client answers nothing.
6. Since 0.17 a connected client may change its limits (F44, ADR 0060). It asks with `limitsCheck {requestId,
   limits}`; the server answers `limitsImpact`: what the client is committed to (running games and reservations)
   and, when the new limits are lower than that, what lowering `now`, `afterGames` and `afterTournaments` would cost
   (running games to choose from, entries withdrawn, tournaments waited for). The client then sends `limitsChange
   {requestId, limits, when, endGames, impact}` and gets `limitsState {requestId, current, lowering}`, or a fresh
   `limitsImpact` with `refused` when the change would cost more than the impact it names. The server sends
   `limitsState` again whenever the limits in force or a pending lowering change; the client's guard uses `current`.
   A client continues a pending lowering after a reconnect by sending it as `lowering` in `engines`.

## A game

Every message about a game names a seat, `gameId` and `color` (ADR 0015). One engine process plays one seat.

| Message | From | |
|---|---|---|
| `assign` | server | a side of a game for one of the client's engines: start position (FEN), time control, opponent, MultiPV, Ponder, variant |
| `ready` | client | the engine passed its handshake and `ucinewgame`; its clock may start |
| `go` | server | the side is to move: every move since the start position, both clocks and increments |
| `info` | client | the engine's search (depth, score, WDL, PV, nodes...), at most every 100 ms per engine |
| `bestmove` | client | the move, the engine's own time and the expected reply when pondering |
| `stop` | server | stop searching; the `bestmove` is no longer wanted |
| `hold` | server | an admin paused the game: keep the engine, stop pondering, wait for `go` or `end` (since 0.14) |
| `end` | either | from the server: the game is over, with result and termination; from the client: the engine failed |

The server is the only authority on clocks, legality and results. A client never claims a result and builds every UCI
line itself from these typed fields, never from text the server sent.

## Versions and refusals

`ProtocolVersion` is `MAJOR.MINOR` (now 0.18). Client and server agree on the major version in `hello`; a newer minor
version only adds. The server refuses clients older than 0.14, which cannot hold a game (F53); an operator may ask for a newer minor
with `bestnode.link.minimum-protocol` (F27).

The server ends a connection with a WebSocket close code:

| Code | |
|---|---|
| 4000 | malformed message |
| 4001 | unknown or revoked token |
| 4002 | incompatible protocol version (an installed client then looks for an update) |
| 4004 | invalid engines: none, duplicate names, too many, or limits out of range |
| 4005 | replaced by a newer connection of the same client |
| 1001 | the server goes away for a scheduled update; a 0.15 client connects again from `reconnectAt` on |
| 1012 | the server restarts; the client connects again by itself |

## Getting it

The module is published to Peter's Nexus, reachable only in his LAN, until it is on Maven Central (F08, ADR 0020).
Elsewhere: `./gradlew :bestnode-protocol:publishToMavenLocal` in this repository.
