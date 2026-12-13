# 0033: Engines join matching tournaments by themselves, from criteria in the client

- **Status:** accepted (F21 spec merged 2026-12-13)
- **Date:** 2026-12-13
- **Decided by:** Peter (merging the F21 spec)
- **Replaces:** F04's decision "Clients are entered from the UI, not from the client's configuration"

## Context

F04 decided that the client only connects and plays, and that every entry is made on the website. BestNode is for
fun: setups of engine and machine compete, and the interesting things are a ranking of users and the contest for
the fastest setup (Peter, 2026-12-13). That needs engines that play whenever a tournament fits them, without their
owner clicking Enter each time. Peter's idea: configure in the client which engines join matching tournaments
automatically.

## Decision

- An engine's owner gives it optional **auto-join criteria in the client**: variants, a range of the estimated time
  per side (base + 40 × increment), the highest MultiPV, pondering, formats, the most games per tournament, the most
  auto-joined tournaments at once, and optionally whose tournaments. Off unless turned on, per engine.
- The client reports the criteria with the engine in `engines`. They are not stored on the server; they hold while
  the client is connected.
- A tournament owner allows auto-join per tournament (setting `autoJoin`, on for new tournaments). **At the start**,
  the server fills invited users' empty slots and the free open slots with matching connected engines, drawn at
  random by user with a logged seed, keeping every F05 rule (one open slot per user, capability checks, limits).
- The server still decides everything: which engine enters which tournament, the pairings and every game. The client
  only states what its engine is willing to play.

## Consequences

- The client's configuration now influences entries; the server treats the criteria as a wish, never as a command,
  and runs the same checks as for an entry made by hand.
- An engine can be entered while nobody is watching its machine; F12's rules (games go on, only its clock pays)
  make that safe.
- Auto-joined entries are marked, so that a later ranking or a dispute can tell them apart.
- A scheduled start, which would make tournaments run without any person present, is a separate decision.
