# F01: Engine locally

- **Status:** draft
- **Repositories:** client (the spec lives here, in server)

## Goal

A user configures one or two UCI engines in the client and starts it in self-play mode. The client starts
the engines as local processes, reads their identity and options, plays one game with a real clock between
them, writes the game as PGN and exits. This proves the engine side of BestNode (process, UCI conversation,
typed commands, clocks) before anything goes over the network.

## Scope

In:

- Engine configuration: a list of engines, each with name, command, arguments, working directory and
  wanted UCI option values.
- The UCI conversation: handshake (`uci`/`uciok`, `isready`/`readyok`), reading `id` and `option` lines
  into typed options, setting options, `ucinewgame`, `position`, `go` with clocks, `bestmove`, `quit`.
- Every UCI line built from typed values and checked: option names the engine reported, values that fit
  the option's type, FEN syntax, moves in UCI notation.
- Self-play: one game between a white and a black engine from the list (the same engine twice is the
  normal case; each side gets its own process). Clock with increment, measured by the client. Game end by
  the rules of chess, by time, by an illegal move or by a failing engine.
- The result as a PGN file and in the log.
- The process executor follow-ups deferred from F00 (see "Process executor").
- A fake UCI engine for the tests.

Not in:

- Anything over the network, the `protocol` module, the server deciding results: F02.
- `info` lines beyond logging them at DEBUG; throttling and MultiPV arrows: F02 and F03.
- Playing with MultiPV or Ponder. Their options are read and typed (the base for the capability check of
  ADR 0012), but self-play neither sets MultiPV nor ponders: F05.
- Openings books or several games in a row: not planned for the client.
- Windows tests. The code stays platform neutral; CI tests Linux only.

## Behaviour

### Configuration

```yaml
bestnode:
  engines:
    - name: stockfish            # unique, used in logs, PGN and selfplay.white/black
      command: /usr/bin/stockfish
      arguments: []
      working-directory:         # optional
      options:                   # optional; UCI option name -> value
        Hash: 64
        Threads: 1
  uci:
    handshake-timeout: 10s       # uciok and readyok
    bestmove-grace: 1s           # added to the side's remaining time while waiting for bestmove
    quit-timeout: 5s             # after quit, before the process tree is ended
  selfplay:
    enabled: false
    white: stockfish
    black: stockfish
    time: 60s
    increment: 1s
    start-fen:                   # optional, default is the start position
    pgn-directory: games
```

The configuration is validated at startup: engine names unique and not blank, `selfplay.white` and
`selfplay.black` name configured engines, times positive, `start-fen` a syntactically valid FEN. A wrong
configuration stops the client before any engine starts, with a message that names the property.

Only programs from this configuration are started, through the process executor.

### Engine session

For each side the client starts the engine and runs:

1. `uci`, then reads `id name`, `id author` and every `option` line until `uciok`, within
   `handshake-timeout`.
2. The options become typed values: `check` (default), `spin` (default, min, max), `combo` (default,
   vars), `button`, `string` (default). Option names may contain spaces. A line that cannot be parsed is
   logged at WARN and skipped.
3. For each configured option: `setoption name <name> value <value>`, only if the engine reported the
   option and the value fits its type (spin within min and max, combo one of the vars, check `true` or
   `false`, string without line breaks). Otherwise the engine does not start and the client says which
   option and why.
4. `isready`, then `readyok` within `handshake-timeout`.

Before the game: `ucinewgame`, `isready`, `readyok`.

### The game

The side to move gets `position startpos moves ...` (or `position fen <fen> moves ...`), then
`go wtime <ms> btime <ms> winc <ms> binc <ms>`. The client measures from writing `go` to reading
`bestmove`, subtracts that from the side's clock and adds the increment after the move.

The game ends, in this order of checks:

| Event | Result | PGN `Termination` |
|---|---|---|
| no `bestmove` within remaining time + `bestmove-grace`, or the measured time exceeds the remaining time | the side loses | `time forfeit` |
| `bestmove` not in UCI notation, or not legal in the position | the side loses | `rules infraction` |
| the engine process exits or fails during the game | the side loses | `abandoned` |
| checkmate | the side that mated wins | `normal` |
| stalemate, threefold repetition, 50-move rule, insufficient material | draw | `normal` |

A side whose flag falls while its opponent cannot mate by any series of legal moves would draw under FIDE
rules; F01 keeps the simpler rule that the side loses, and F02 decides it on the server.

Chess rules (legality, SAN, game end) come from chesslib (ADR 0007), in the client only for self-play.

After the game both engines get `quit`; a process still running after `quit-timeout` is ended with its
children. Then the client exits: code 0 when a game was played to a result, 1 when it could not be played
(configuration, an engine that does not start or fails its handshake). The engines' failures during the
game are results, not errors.

### Output

- A PGN file in `pgn-directory`, named `<yyyyMMdd-HHmmss>-<white>-vs-<black>.pgn`, with the seven tag
  roster (`Event "BestNode self-play"`, `Site` the host name, `Date`, `Round "-"`, `White` and `Black` the
  configured names, `Result`), plus `TimeControl` (`60+1`), `Termination`, `WhiteEngine` and `BlackEngine`
  (the `id name` the engines reported), and `SetUp`/`FEN` when the game did not start from the start
  position. Moves in SAN.
- INFO log: engines started with their `id name`, options set, each move with the time it took, the result.
- Engine output (also `info` lines) and the lines sent to engines at DEBUG, under
  `ch.fahsel.bestnode.client.process.output.<executable>`.

### Process executor

The follow-ups from the F00 review:

- **Timeout per answer.** A process's own timeout becomes optional; engines run without one. The UCI layer
  sets a timeout per expected answer (`uciok`, `readyok`, `bestmove`) with Reactor's `timeout`, and a
  timeout ends the engine through the cancel.
- **Output at DEBUG.** The output loggers log at DEBUG, not INFO.
- **Late children.** Ending a process tree also ends children that the process starts while it is being
  ended: descendants are ended again once the process has exited.
- **Scheduler disposal.** The virtual-thread scheduler of the process runner is disposed when the
  application context closes.

### Where the code lives (client)

| Package | Content |
|---|---|
| `engine` | engine configuration, typed UCI options, the UCI session (handshake, options, commands, answers) |
| `selfplay` | the self-play `Lifecycle`, game loop, clocks, PGN |
| `process` | the process executor, as in F00 with the changes above |
| `reactive` | `@SchedulerWrapper`; the hand-off for writing the PGN file (ADR 1002) |

The self-play `Lifecycle` is the one place that subscribes. A stop of the application cancels the game,
which ends every engine process.

## Acceptance criteria

1. Typed option parsing: `check`, `spin`, `combo` (several vars), `button`, `string` and names with spaces
   are parsed from real-world `option` lines (Stockfish's among them); a malformed line is skipped.
2. `setoption` is sent only for options the engine reported, with values that fit; an unknown option or a
   value out of range, not in the combo or with a line break stops the client with exit code 1 before the
   game, naming the option.
3. `position` and `go` lines are built from typed values only; a FEN with wrong syntax and a move that is
   not UCI notation are rejected before anything is written to an engine.
4. With the fake engine on both sides, self-play runs a game to a result, writes a PGN file that chesslib
   can read back with the same moves and result, and the client exits with code 0.
5. The same engine on both sides runs as two processes.
6. A fake engine that answers `bestmove` too late loses on time; one that sends an illegal move loses by
   rules infraction; one that exits during the game loses by abandonment. Each game still writes its PGN.
7. Checkmate, stalemate, threefold repetition, the 50-move rule and insufficient material end the game
   with the right result (from set-up positions).
8. Clocks: each side's time is reduced by the measured time and increased by the increment; `go` carries
   the current values in milliseconds.
9. An engine that does not answer `uciok` or `readyok` within `handshake-timeout` is ended with its
   children, and the client exits with code 1.
10. Stopping the application during a game ends both engine processes and their children.
11. After the game the engines get `quit`; an engine that ignores it is ended after `quit-timeout`.
12. Configuration errors (duplicate names, unknown `selfplay.white`, bad `start-fen`, negative time) stop
    the client before an engine starts, naming the property.
13. Process executor: a process without a timeout runs until it exits or is cancelled; output is logged at
    DEBUG; a child started while the tree is being ended is ended too; the scheduler is disposed when the
    context closes.
14. With self-play disabled, the client starts and starts no engine.
15. `./gradlew build` is green in CI, with all ArchUnit rules unchanged and no test disabled.
16. A game between two real engines (Stockfish, if available on the machine that verifies) is run by hand
    and described in `verification.md`.

## Decisions

- Self-play is a mode of the client (`bestnode.selfplay.enabled`), not a separate program, so it exercises
  the same configuration, process executor and UCI session that F02 uses.
- The client uses chesslib for self-play only. From F02 on the server alone decides legality and results
  (ADR 0004); the client then only checks the notation of what it sends and receives.
- Time is measured by the client in self-play, from writing `go` to reading `bestmove`. There is no lag to
  compensate locally.
- The typed UCI options live in the client's `engine` package in F01 and move to `protocol` in F02, when
  the `engines` message needs them.
- Writing the PGN file is blocking I/O. It runs on virtual threads through one new `@SchedulerWrapper`
  class in `reactive`, recorded as client ADR 1002 in the build pull request.
- chesslib comes from JitPack as decided in ADR 0007, restricted to its group.
- Tests use a fake UCI engine, a single-file Java program in the test resources that plays legal moves
  with chesslib and can be told to misbehave (answer late, play an illegal move, exit, ignore `quit`,
  stay silent in the handshake). No engine binary is downloaded in CI.

## Open questions

None. Answered by Peter on 2026-12-12: self-play as a mode that exits after one game; engines as a list
with options; chesslib in the client for self-play; a real clock with increment; PGN file and log, engine
output at DEBUG; MultiPV and Ponder read but not played; a fake engine in Java for the tests; the F00
process follow-ups in F01, Windows untested.
