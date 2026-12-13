# 0024: One named colour palette for the web UI

- **Status:** accepted
- **Date:** 2026-12-13
- **Decided by:** Peter (palette review in the project thread, dark theme; the light theme is still to be
  reviewed)
- **Amends:** [0017](0017-game-page-graph-and-arrows.md) (the arrows take the palette's green, blue and red) and
  the F11 spec (`docs/features/11-round-modes/spec.md`: the clock under 10 s no longer turns red)

## Context

The web UI mixed Tailwind's zinc greys with slate-blue board colours, several unrelated blues, saturated
`*-600` state colours and pure black and white. Peter found both themes discordant: light colours too garish,
the board too flat, blues that did not belong together, uneven contrast, and backgrounds of pure black or white.

## Decision

- **One palette, by name.** Every colour is a custom property in one block at the top of `index.css`, named by
  family and OKLCH lightness (`--slate-27`, `--blue-48`, `--indigo-50`, ...). The theme tokens (Tailwind's
  `bg-card`, `text-success`, the board, graph, arrows and players' bars) take only these names.
- **Its colours.** Indigo `#4b4bd7` is the accent (buttons, switches, focus). Neutrals are slate, tinted towards
  the board's plain blue, because a pale indigo turns violet. Running is blue: the graph's blue fills the running
  clock, the running badge, live and the progress bar. Completed is green, errors (interrupted games included) are
  red, warnings amber, at matching lightness and chroma. The clock no longer turns red under 10 s. Black's bar is
  grey-black, the colour of its pieces. In the dark theme the dark squares are the cards' blue and black's turn
  glows in the graph's blue.
- **A new colour needs a reason.** A colour outside the palette needs a reason in its pull request and an entry in
  the palette. `palette.test.ts` fails on a colour literal anywhere else in the frontend, on Tailwind's own colour
  scales and on an unused name.

## Consequences

- Restyling is a change of values in one block; a new shade is a visible, reviewed addition.
- The graph's series lines keep ADR 0017's white and `#1a1818`, as named palette entries.

## As built

Dark theme, 1700×1080, Stockfish 16 with MultiPV 3.

| Black to move | White to move |
|---|---|
| ![](0024/dark-black-to-move.png) | ![](0024/dark-white-to-move.png) |
