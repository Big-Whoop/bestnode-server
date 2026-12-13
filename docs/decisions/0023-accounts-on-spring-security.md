# 0023: Accounts on Spring Security, with sessions in PostgreSQL and device authorization for clients

- **Status:** accepted
- **Date:** 2026-12-13
- **Decided by:** Peter (spec F05, `docs/features/05-accounts/spec.md`, which named this ADR 0022 before F12 took
  that number)
- **Amends:** [0008](0008-postgres-r2dbc-flyway-accounts.md) (how the own registration is built)

## Context

F05 gives the site users: registration with e-mail confirmation, sign-in, password reset, an owner per
tournament, slots instead of open and closed tournaments, visibility, and clients that belong to users. Security
code is easy to get subtly wrong, and some parts of it would be hard to change once users exist: the password hash
format, the session model, how clients get their tokens.

## Decision

- **Spring Security WebFlux for the hard parts**: hashing (`DelegatingPasswordEncoder` with Argon2id under the id
  `argon2@v1`, OWASP's minimum parameters, BouncyCastle), the authentication manager with the password upgrade,
  CSRF (`CookieServerCsrfTokenRepository`, header `X-XSRF-TOKEN`; only the two device endpoints, which have no
  browser, are exempt), security headers with a CSP, method security for admin endpoints, Have I Been Pwned
  (`HaveIBeenPwnedRestApiReactivePasswordChecker`, which sends only five characters of a SHA-1). No `formLogin`:
  the React UI posts JSON and reads status codes.
- **Our own, small and tested**: registration and confirmation, password reset, sessions, throttling, client
  tokens. Spring Session's reactive stores are Redis and MongoDB only and reactive Spring Security has no
  remember-me, so a session is a row in `user_session`: the cookie `BESTNODE_SESSION` (`__Host-` and `Secure`
  under https) holds 32 random bytes, the database their SHA-256; 30 days after the last use with "stay signed in",
  12 hours and a browser-session cookie without. Mail links carry their token in the fragment; tokens are 256 random
  bits stored as SHA-256 and usable once.
- **Blocking work at the edge**: hashing runs on a bounded scheduler with as many threads as cores and a queue
  (`reactive.BlockingEdge`, a `@SchedulerWrapper`), mail on virtual threads. No rule changes.
- **Clients belong to users** (`client`), named `username/client`; a token is `bn_` plus 32 random bytes, stored
  as SHA-256 with its last four characters, and is looked up by its hash. `bestnode.clients` and
  `bestnode.link.open` are gone: a configuration that sets them stops the server with a message.
- **Device authorization (RFC 8628)** gives a client its token: the client posts its name, shows the user code
  and polls; the user approves on `/connect` in the browser, signed in. It works when the client's UI runs on
  another machine than the browser, where a redirect back to the client would not. Codes live 15 minutes; at most
  1000 wait at a time; polling faster than the interval answers `slow_down`. In the client the HTTP calls live in
  `link`.
- **Yolo mode** (`bestnode.account.yolo`) replaces `link.open` for local runs and tests: everyone is the one
  built-in admin, clients connect by name as `yolo/name`. A database with users refuses it at start-up.
- **Visibility answers 404**, not 403, everywhere a tournament or its games appear, so that a private
  tournament's existence stays private.
- The protocol's `hello` from the server carries the client's account name (protocol 0.7).

## Consequences

- The hash format can change without a migration: a new id, and old hashes are upgraded at the next sign-in.
- Throttling and pending authorizations are in memory: one server instance, as hosting plans (ADR 0010).
- Passkeys wait: Spring Security's WebAuthn support is servlet-only.
- Tests run in yolo mode on the shared test database; tests with users use their own database, and a recorded
  exit replaces `System.exit`.
