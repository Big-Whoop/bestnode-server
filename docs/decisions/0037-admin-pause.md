# 0037: Admins pause tournaments after running games or after current moves; held seats keep their engines

- **Status:** proposed (F24 spec)
- **Date:** 2026-12-14
- **Decided by:** Peter (F24 spec)

## Context

A tournament runs for hours. Updating the server, a client or the machine under it meant waiting until no
tournament ran, because a server restart turns running games into replacement games with fresh engines (F06) and a
client that is away loses on time (F12). Peter asked for a way, as admin, to pause one or all tournaments, either once
the running games have ended or once the engines to move have made their move, with the clients keeping their engines
across a disconnect, and the games going on when the pair is back (2026-12-14).

## Decision

- A pause has a scope (one tournament, or the site, covering every tournament) and a mode: `drain` (no new games) or
  `freeze` (no new games and no new moves). A tournament's effective pause is the stronger of the site's and its own.
  Only admins set and lift it; it is stored and outlasts a restart.
- `freeze` holds a game once its side to move has delivered the move it was asked for. The move is played and charged
  as always; then neither clock runs until the game continues.
- Protocol 0.14 adds the seat message `hold`. A held seat keeps its engine and its hash without the 30 s reassign
  timeout of F12, across lost connections and server restarts, until `go`, `end` or a new `assign`. A held seat ended
  by the client is no failure: the side gets a fresh engine when the game continues.
- A held game is the same game after a server restart, not a replacement game.
- A held game continues only when both of its clients are back and ready; until then its clocks stand, unlike F12.

## Consequences

- The server, a client or a machine can be restarted mid-tournament without losing games or hash.
- A held seat keeps memory on its client for as long as the pause lasts; the owner can release it.
- A held game whose client never comes back waits until the entry is withdrawn or the tournament cancelled.
- Clients older than 0.14 are not refused; they lose only the hash of held seats after a reconnect.
