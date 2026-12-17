# BestNode server

Shared context for everyone working in this repository, humans and AI agents alike. This repository also
holds what spans both repositories: the decisions (`docs/decisions/`), the feature process and backlog
(`docs/features/`) and the protocol (`protocol/`). The client has its own `CLAUDE.md` for what is specific
to it.

Read [`ARCHITECTURE.md`](ARCHITECTURE.md) before changing structure, and
[`docs/features/README.md`](docs/features/README.md) before working on a feature.

## What the server is

A Spring Boot WebFlux application. Users register, add engines and create or join tournaments. Clients
connect over one WebSocket each and play the games the server assigns. The server is the only authority
on clocks, legality and results. Spectators follow games and tournaments over Server-Sent Events.

## Working rules

**Nothing waits.** Main code never blocks a thread: no `block`, `join`, `get`, `waitFor`, `sleep`. What
follows from something is composed with Reactor operators. Blocking I/O, where it cannot be avoided, runs
on a virtual-thread scheduler at the edge.

**Reactor is the only asynchronous model.** No threads of our own, executors, futures, `@Async`,
`@Scheduled` or parallel streams. Timers are `Mono.delay` and `Flux.interval`.

**Hand-offs only in wrappers.** `subscribeOn`, `publishOn`, `Schedulers`, executors and futures appear only
in classes annotated `@SchedulerWrapper`. Annotating another class is a decision with an ADR.

**Subscribe only in a Lifecycle.** `subscribe` is called only in the `start` of a Spring `Lifecycle`;
everything else is a branch of the stream it belongs to, or is returned to WebFlux.

**State lives in the subscription.** What a pipeline accumulates lives in its operators or inside
`Flux.defer`, never in a field captured when the pipeline is built. This one is a guideline, not a rule.

**The server starts no processes**, and **only `link` talks to clients** (the WebSocket API).

**Conventions.** Constructor injection only; configuration through `@ConfigurationProperties` records named
`*Properties`, never `@Value`; host names and URLs only in configuration; no deprecated API; no generic
exceptions; no `System.out`; loggers are `private static final Logger LOG`; test classes end in `Tests`;
no `@Disabled`; in the web UI only the named colours of the palette in `index.css` (ADR 0024). The palette is
Peter's (ADR 0036): a colour is changed, added or removed only with his consent, asked as a single explicit
question about that one change, never inferred from a mockup, a list of questions or a spec; without it, pick
an existing name (checked by `palette.test.ts`, which holds the approved palette).

All of the above are ArchUnit rules except "state lives in the subscription", "host names and URLs only in
configuration" and, in the client, "starts only programs from its own configuration", which reviews check, and
the palette, which `palette.test.ts` checks. The rules are in `server/src/test/java/.../architecture/`, and every test fails when Reactor dropped a signal during it
(`DroppedSignalsExtension`).

**Every text in every language** (ADR 0064, F48). No text a user sees is written in the code: the web UI takes
it with `t()` and the Java side with `Text.of(key, ...)`, from the language files in `server/src/main/resources/i18n/`, one per
language. A new or changed text goes into `en.json` and every other language file in the same pull request;
German there uses Swiss "ss" (never "ß") and "du" (glossary in the server's `docs/i18n.md`). Log lines stay
English. `i18n.test.ts` checks that the files have the same keys and placeholders.

**Architecture rules are decisions.** A rule, or an exception in it, is never changed or skipped to make a
build green, and no test is disabled for it. Change the code. If a rule itself is wrong, stop and ask
Peter; the change gets an ADR.

## Features and merging

Work follows [`docs/features/README.md`](docs/features/README.md). Peter approves a spec by merging its
spec pull request; that is the only human gate. After that an agent builds the feature, writes
`verification.md`, has a second agent review the pull request, and merges it itself once CI and the review
are green. When something needs Peter (a rule looks wrong, the spec does not fit reality, a secret or an
infrastructure change is needed), stop and ask instead of working around it.

## Decisions

Light ADRs in [`docs/decisions/`](docs/decisions/README.md), one file each. Write one when a choice is hard
to reverse, changes a rule, or someone would otherwise ask "why is it like this?" later.

## Build

```sh
./gradlew build
```

Java 25, Gradle with the Kotlin DSL. Shared build logic is the convention plugin in `buildSrc/`, versions
are in `gradle/libs.versions.toml`. CI runs the same command on the self-hosted runners on llmb
(`.github/workflows/ci.yml`).

## Language

English in code, comments, docs and commits.
