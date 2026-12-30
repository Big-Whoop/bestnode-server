# 0003: The reactive working rules from PIUS

- **Status:** accepted
- **Date:** 2026-12-11
- **Decided by:** Peter
- **Amended by:** client ADR 1011 (the client reads its engines' output on platform threads)

## Context

PIUS has a proven set of rules that keep a Reactor application non-blocking and cancellable. Peter chose
which of them BestNode takes over.

## Decision

Adopted, as ArchUnit rules unless noted:

1. Nothing waits: no `block`, `join`, `get`, `waitFor`, `sleep` in main code.
2. Blocking I/O only at the edge, on virtual threads.
3. Reactor is the only asynchronous model: no own threads, executors, futures, `@Async`, `@Scheduled`,
   parallel streams.
4. Hand-offs (`subscribeOn`, `publishOn`, `Schedulers`) only in classes annotated `@SchedulerWrapper`.
5. `subscribe` only in `Lifecycle.start`.
6. State lives in the subscription: a guideline, not a rule.
7. Every test fails when Reactor dropped a signal (`DroppedSignalsExtension`).
8. Client: only the process package starts processes. Server: starts none.
9. Only `link` talks to the other side.
10. Constructor injection, `*Properties` records, no `@Value`.
11. No deprecated API, no `@Disabled`, no generic exceptions, no `System.out`.
12. Loggers are `private static final Logger LOG`; test classes end in `Tests`.
13. Light ADRs.

Not adopted: Spring events for reporting upwards, a memory budget, the no-database and no-port rules,
plugin class loaders.

## Consequences

- A rule is never weakened to get a build green; changing one needs Peter and an ADR.
