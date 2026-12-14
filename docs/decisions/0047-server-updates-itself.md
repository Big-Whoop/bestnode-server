# 0047: The server updates itself at a scheduled update, signed, in its own JVM; migrations only expand

- **Status:** proposed (F28)
- **Date:** 2026-12-14
- **Decided by:** Peter (F28 spec; "für Server brauchen wir auch noch ein Self-Update", 2026-12-14)

## Context

F27 needs the server to update at T. The server had no version and no releases. The client already updates itself
(ADR 0041, client ADR 1005) with a signed manifest and a launcher in the same JVM. The server starts no processes and
the repositories ship no hosting (ADR 0010).

## Decision

- The server has its own version and releases (`release.yml`), each with the jar, the launcher jar and an `update.json`
  signed with BestNode's update key, marked `product: "server"`.
- A plain-Java launcher, in its own source set outside the server's ArchUnit rules, starts the newest verified jar from
  `bestnode.update.folder` in the same JVM, else its own. Self-update is on only when that folder is configured.
- By default the server installs only at an update scheduled by an admin (F27), downloading and verifying the jar
  when it is scheduled. In **early access** mode (Peter's instance) it takes every release on its GitHub Releases
  page, pre-releases included, that has a verifying manifest, drains (F24) and installs once no game runs. A version that does not start within 3 minutes is marked broken and the previous one runs again.
- Migrations of a release only expand the schema; dropping or renaming waits a release, checked in the build.

## Consequences

- An operator who sets the folder gets updates without touching the platform; one who does not updates as before.
- An early-access server stops assigning games whenever a release appears; long games delay the update, nothing else.
- An undone update runs the previous release on the newer schema; this is why migrations only expand.
- The update key now signs both products; losing it affects both.
- The launcher must leave no thread of the old version behind; if it cannot, the JVM ends with exit code 75 and the
  platform's restart finishes the switch.
