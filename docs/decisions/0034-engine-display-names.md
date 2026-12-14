# 0034: Engines are shown by a display name; their configuration name is a hidden key

- **Status:** accepted (F23 spec merged 2026-12-14)
- **Date:** 2026-12-14
- **Decided by:** Peter (F23 spec)
- **Amends:** [0019](0019-engines-per-client-limits.md) (the PGN name `<client>/<engine> (<id name>)`)

## Context

Since F09 an engine is named by its client's configuration, and the client filled that name from the executable's
file name. Pages showed it next to the engine's UCI `id name`, the user and the client: four names for one
participant, the first often as long as `Halogen-16.0.0-linux-x86_64-avx512vnni`. Peter, 2026-12-14: read the UCI
name, let the user change it, drop the generated name.

The configuration name is also the key that entries, pairings, games, setups (F18), rating histories and URLs use.

## Decision

- An engine has a **shown name**: the display name its owner sets in the client, else its UCI `id name`, else the
  executable's file name. It is unique per client (ignoring case) and at most 40 characters.
- The **configuration name stays the key** and is no longer shown or typed: new engines get 8 random characters,
  existing engines keep theirs. Nothing that refers to an engine changes its key.
- The protocol carries the shown name (`EngineDescription.displayName`, 0.12). Entries follow it until their
  tournament is finished; games record it at their start.
- A participant is shown as shown name, user and client; in PGN as `<shown name> (<user>/<client>)`.

## Consequences

- Renaming is free: no history, entry or link breaks. A setup keeps its rating across renames and engine updates.
- Two pages can show different names for the same engine (an old game, a new entry); that is intended.
- URLs and logs still carry keys; the long keys of existing engines stay there until the engine is removed and
  added again.
