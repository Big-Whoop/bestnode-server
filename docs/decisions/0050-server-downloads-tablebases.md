# 0050: The server downloads Syzygy tables itself, checked against checksums it ships

- **Status:** proposed (F32)
- **Date:** 2026-12-14
- **Decided by:** Peter (F32 spec; "Warum besorgt der Server sich das nicht selbst oder man konfiguriert es auf der
  Admin-Oberfläche?", 2026-12-14)

## Context

F16 (ADR 0028) reads Syzygy WDL tables from directories the operator fills and names in `BESTNODE_SYZYGY_PATHS`;
downloading them was left out. Getting 510 files (68.2 GiB for 3 to 6 pieces) onto a server by hand is the hardest step
of turning tablebase adjudication on. The tables are free, mirrored (tablebase.lichess.ovh and others) and have not
changed for years.

## Decision

- An admin chooses on *Site settings* to have 3 to 5 or 3 to 6 pieces; the server downloads the WDL files from the
  configured mirrors (HTTPS, only their hosts), one file at a time, resumable, into a download folder of its own,
  separate from F28's app folder.
- Every file is checked against a size and SHA-256 list shipped in the server jar, never against a list from the
  mirror. A file that does not match is never used.
- A level is used as soon as it is complete, without a restart; partial levels never are (F16's complete sets).
- The operator's own directories stay and add up with the downloaded tables. 7 pieces are not offered.

## Consequences

- A server can turn tablebase adjudication on from the web UI, given disk space and outbound HTTPS to a mirror.
- The server writes to one more folder; services that restrict writable paths (Peter's NixOS instance) must allow it,
  and container images put it on their volume.
- A correction of the list comes with a release; the server checks its files against the new list at the start.
- Removing tables from the card deletes only what the server downloaded.
