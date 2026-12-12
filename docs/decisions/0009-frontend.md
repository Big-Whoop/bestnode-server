# 0009: React web UI with chessground

- **Status:** accepted; charts and arrows superseded by 0017
- **Date:** 2026-12-11
- **Decided by:** Peter

## Context

Peter wants a modern UI. Arrows for several PVs must be drawn fast.

## Decision

- React, TypeScript, Vite, Tailwind and shadcn/ui.
- chessground (GPL-3.0) for the board, arrows through `autoShapes`; chessops for rules; uPlot for charts.
- The UI is built by Gradle (a Node plugin) and bundled into the server jar as static resources.

## Consequences

- One artefact to host. Arrow colour follows PV index and score; width and opacity follow weight, as in
  the old project's PvDrawer.
