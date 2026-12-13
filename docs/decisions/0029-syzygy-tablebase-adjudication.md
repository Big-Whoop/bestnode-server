# 0029: Syzygy tablebase adjudication with a Java port of Fathom

- **Status:** proposed (F16)
- **Date:** 2026-12-13
- **Decided by:** Peter (merging the F16 spec)

## Context

F15 (ADR 0027) adjudicates from the engines' scores and left tablebases for later. Tournament software
(cutechess-cli `-tb`, fastchess `-tb`, `-tbpieces`, `-tbignore50`, `-tbadjudicate`) and TCEC end games by the
Syzygy tables once a position is in them. The tables are files (WDL: 378 MiB up to 5 pieces, 67.8 GiB for 6,
8.5 TiB for 7); probing them is done in C by Fathom (MIT), in Rust by shakmaty-syzygy, in Python by python-chess.
Java has only a JNI bridge. The server starts no processes, blocks no thread, and its repositories ship only an
image and a Compose proposal (ADR 0010).

## Decision

- The server probes **Syzygy WDL tables from local directories** that its configuration names, through a **Java
  port of Fathom's WDL probing** in the server, up to 7 pieces. Fathom's MIT notice is kept in the ported files.
- Tables are **memory-mapped** with the foreign memory API (`MemorySegment`); reading them is blocking I/O and
  runs on the virtual-thread scheduler of `BlockingEdge`.
- Only the **largest complete set** is used, possibly capped by configuration.
- A tournament switches the rule on with a piece limit, which verdicts decide (all, decisive, draws) and whether
  the 50-move rule is ignored. With the rule observed, wins and losses are decided only at a halfmove clock of 0.
- Positions with **castling rights** are never probed, in standard chess and Chess960.
- The probe runs after the rules of chess and before the score rules of F15, and ends a game with the F15
  termination `adjudication`.

## Consequences

- About two thousand lines of ported probing code to keep correct; cross-checked against an independent prober
  over the full 5-piece set, and a few small tables live in the test resources.
- No native code, no extra process and no network: the image stays as it is, and a site without tables loses
  nothing.
- A site's operator provides the tables (a read-only volume); the server reports what it found.
- A tablebase verdict can differ from what the engines would have played out (an engine that cannot win KBNvK
  still gets the win). That is the purpose, and the PGN comment says that the tables decided.
