# 0035: Hard limits in threads and memory, measured footprints, configuration locked while connected

- **Status:** accepted (F22 spec merged 2026-12-14); the lock of the limits while connected amended by
  [0060](0060-limits-change-while-connected.md) (F44)
- **Date:** 2026-12-14
- **Decided by:** Peter (merging the F22 spec)
- **Replaces:** the limits `loaded`/`busy` of ADR 0019; the engine's `parallel` and the tournament's `maxParallel`
  with `auto` of ADR 0032; auto-join's `maxTournaments` of ADR 0033

## Context

After F09, F20 and F21, how many games run at once was set in five places: the engine's `parallel`, the tournament
form's `maxParallel` (default `auto`), the same setting on a running tournament, auto-join's `maxTournaments`, and the
client's `loaded`/`busy`. Nobody could tell which one applied (Peter, 2026-12-14). `busy` counted engines, not their
cost: an engine with 8 threads counted like one with 1.

## Decision

- A client has three hard limits, set by its owner: threads, memory, and the share of both that games of
  auto-joined tournaments may use.
- The client measures each engine's footprint (threads from CPU time, memory from the peak resident memory, during a
  short search), one engine after another, when its configuration is saved; an engine without a current footprint is
  not announced.
- A game starts only if its cost (its seats' footprints on that client; threads summed when it ponders, the larger
  otherwise) fits the remaining limits, and an auto-joined seat also the remaining share. The server schedules by
  this rule; the client checks it again.
- The client's configuration is locked while it is connected; the server works with what was announced.
- A tournament has an optional limit of games per engine at once, set before the start. It can lower, never raise.
- Protocol 0.13 carries limits and footprints; older clients are refused.

## Consequences

- One rule explains every case, and the client's Play tab shows what fits ("16 · 4 at once").
- Expensive engines take their real share of the machine; cheap ones can run many games at once.
- Changing limits or engines needs a disconnect; a running tournament's conditions no longer change.
- GPU engines are counted by CPU threads and main memory only until a GPU limit exists.
