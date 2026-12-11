# 0008: PostgreSQL with R2DBC and Flyway; own registration

- **Status:** accepted
- **Date:** 2026-12-11
- **Decided by:** Peter

## Context

BestNode must be easy to host and needs a reactive database. Accounts must work without an external
identity provider.

## Decision

- PostgreSQL 18, accessed through Spring Data R2DBC.
- Flyway migrates the schema at start-up over JDBC; JDBC is used for nothing else.
- Own user registration with e-mail confirmation over SMTP, from F04. No Keycloak.
- Tests use embedded PostgreSQL (zonky), because the CI runners have no Docker.

## Consequences

- The JDBC driver is on the classpath for Flyway only; an ArchUnit rule keeps it out of main code.
