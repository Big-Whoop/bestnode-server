# 0017: The game page's graph and arrows as in enginetournament

- **Status:** accepted
- **Date:** 2026-12-12
- **Decided by:** Peter (game page polish after F04)

## Context

ADR 0009 chose uPlot for charts and chessground's `autoShapes` for the MultiPV arrows. Peter wants the
evaluation graph and the arrows exactly as his old project enginetournament had them: its Chart.js
`GameScore` configuration and its arrow weights and drawing (`PvInfoHandler.calculateWeights`, `PvDrawer`),
which hold a lot of fine-tuning. chessground sizes an arrow's head with its line width, which PvDrawer does
not, and uPlot has neither Chart.js's curve tension nor its fill to the origin.

## Decision

- **Graph: Chart.js** instead of uPlot, with GameScore's configuration: a line per side in the side's colour
  (white, `#1a1818`), width 2, filled to zero, tension 0.4, no points, one point per full move, -500 to 500
  centipawns, a zero line, 250 ms animation. Only the background and text colours follow the theme.
- **Arrows: an SVG layer over the board** instead of `autoShapes`. Weights as calculateWeights with its
  default threshold of 50 cp: the first line 1, a line less than 50 cp worse than the best
  `(50 - gap) / 50`, every other line 0. Drawing as PvDrawer: best green, weight above 0 blue, else red;
  stroke board/60 × (weight + 0.5), head board/40, opacity 0.6 × weight + 0.2, worst line first. Only the
  colours follow the theme. The analysis panel marks each line in its arrow's colour.

## Amendment 2026-12-13: direction and scale

Peter changed two things of the graph; everything else stays as above.

- **Upright, White's advantage goes left**, to the side of White's bar.
- **The axis grows with the game** instead of a fixed -500 to 500: it starts at ±100 centipawns, and
  whenever a point comes closer than 20 to the limit it adds 100, up to ±1000 (a mate still counts as
  ±10000 and so ends at ±1000). Lying, a tick every 100, every 200 beyond ±500, counted from zero so
  that the zero line stays; upright five ticks (the limits, their halves and zero). The screenshots below
  predate this amendment.

## Consequences

- Supersedes the chart and arrow parts of ADR 0009; chessground still draws the board.
- Chart.js (MIT) is a larger bundle than uPlot.

## As built

Stockfish 16 in a double round robin of three clients with MultiPV 3, desktop 1600×900 and iPhone 13, light
and dark. Following live, the tournament is wide and the moves a strip; stepped back, the other way round.

| Live, light | Live, dark |
|---|---|
| ![](0017/desktop-light.png) | ![](0017/desktop-dark.png) |

| Stepped back, light | Stepped back, dark |
|---|---|
| ![](0017/stepped-back-light.png) | ![](0017/stepped-back-dark.png) |

| Phone, light | Phone, dark |
|---|---|
| ![](0017/phone-light.png) | ![](0017/phone-dark.png) |
