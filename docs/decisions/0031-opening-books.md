# 0031: Opening books as suites, positions per round or encounter, book moves in the game

- **Status:** accepted when the F19 spec is merged
- **Date:** 2026-12-13
- **Decided by:** Peter (merging the F19 spec)

## Context

Engine testing plays from opening suites rather than the start position: cutechess-cli and fastchess take an EPD
or PGN file (`-openings file=... format=epd|pgn order=sequential|random plies=N`) and repeat each opening with
colours reversed; Fishtest plays its UHO and 8moves suites; TCEC gives every pairing of a league the same openings.
BestNode already gives each round one start position (F04, `startFens`) and plays a double round robin pairing's two
games back to back with colours swapped; F14 draws Chess960 positions at the start, stores them in the pairings and
keeps each secret until its round starts.

## Decision

- A book is a **suite**: a numbered list of openings (start FEN, moves, name), uploaded as EPD or PGN. Tree books
  (Polyglot and similar) are not supported.
- Openings are taken in order or drawn at random, one per **position number**. A new tournament setting
  `positionsPer` decides for every source of start positions (`startFens`, Chess960 positions, books) whether that is
  one per **round** (all boards the same, as before, the default) or one per **encounter** (each pairing its own, as
  cutechess-cli, fastchess and Fishtest do). Both games of an encounter share the position with colours swapped.
- The chosen openings are **copied into the pairings** when the tournament starts and stay secret until their round
  starts, as F14's drawn positions.
- **Book moves are moves of the game**: the server plays them at the start without clocks, marks them as book moves
  and sends them to the engines in `go.moves`. The protocol and the client do not change.
- A book's lines are readable only by its owner and the admin, also when the admin shares it for use.

## Consequences

- Per round, a tournament of n engines uses n − 1 positions per cycle; per encounter n(n − 1)/2. Secrecy of drawn
  positions and book openings follows the same unit: revealed when the first game of the round or encounter starts.
- Engines see the real game history, and the PGN holds the whole game with `{book}` marks.
- A book can be deleted once no unstarted tournament uses it, without touching any game.
- Uploads of compressed books use a temporary file and blocking `java.util.zip`, confined to `BlockingEdge`.
