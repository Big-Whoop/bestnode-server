# 0062: A setup is fixed by its features, and the rankings fit all rated games

- **Status:** proposed (F46)
- **Date:** 2026-12-16
- **Decided by:** Peter (2026-12-16, "ok, mach es so"; approved by merging the F46 spec)
- **Amends:** [0030](0030-elo-estimates.md) ("the rated games of the last 180 days", "setups (user, client, engine
  name)"), [0034](0034-engine-display-names.md) (consequence: "a setup keeps its rating across engine updates")

## Context

ADR 0030 rated setups over the last 180 days, so that a setup whose machine changed under the same name would drift
to its new strength. Peter, 2026-12-16: the 180 days look arbitrary. Engine rating lists (CCRL, CEGT) fit all games
together because an engine version on fixed hardware does not change its strength; what changes is the setup.

## Decision

- A setup is user, client, engine key, the engine's `id name` (its version), the client's processor (protocol 0.18)
  and the engine's `Threads` and `Hash`. Any other value is another setup; the same values again are the same setup.
  The display name is not a feature.
- Each rated game records the setup of each side at its start. Values the server could not know (games before F46,
  clients before 0.18) are filled in by the first game that knows them, not split off.
- The rankings fit all counted games of rated tournaments per variant, without a window. Everything else of ADR 0030
  stays.
- Measured speed is not a feature.

## Consequences

- An engine update, a new processor or other threads or hash start a new rating; switching back continues the old
  one. A user may have several setups of one engine; the user ranking counts the best.
- Overclocking or background load are not seen; they are rare and move ratings little.
- The fit grows with all games ever played; it stays well under the one-minute tick for the foreseeable game counts.
- Setups have ids, used in URLs; the old `<user>/<client>/<engine>` paths lead to the engine's last played setup.
