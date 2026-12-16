# 0036: Palette changes only with Peter's explicit consent

- **Status:** accepted
- **Date:** 2026-12-14
- **Decided by:** Peter (project thread, 2026-12-14)
- **Amends:** [0024](0024-named-colour-palette.md) ("a new colour needs a reason")

## Context

The named palette of ADR 0024 was settled with Peter in the design session of 2026-12-13. Twice since, colours
changed without his consent:

- In the commit of the palette pull request that named the colours (#32, commit `e714bbd`, 2026-12-13 03:29,
  seven minutes after Peter had approved the look in the project thread), near-identical tones were merged into
  one name without asking him. Most shifts are invisible, but in the dark theme the
  blue MultiPV arrows went from the approved `#7fb0ff` to `blue-74` `#88abea`: less saturated and too close to
  the grey arrow of the expected reply. The last move's highlight (`#68a1ff`) and the bad arrows (`#f75e54`)
  were merged the same way.
- #67 added `graphite-88` for the track of pending games, with a reason in the pull request and screenshots, but
  without asking Peter about the new colour itself.

A reason in a pull request was not enough of a gate: an agent writes the reason and merges the pull request
itself.

## Decision

- **The palette is Peter's.** The named colours in the palette block of `index.css` are changed, added or
  removed only with Peter's consent to that one change.
- **Consent is a single explicit question.** It is asked as one question about one change (for example a
  decision card "May I add `#7fb0ff` as a palette colour for the blue arrows?") and answered by Peter. It is never
  inferred from a mockup, a list of questions, a spec, a review of screenshots or an approved pull request.
- **Agents choose from what is there.** Without that consent, theme tokens may only take existing names.
- **Enforced by a test.** `palette.test.ts` holds the approved palette, every name and value, and fails on any
  difference. With Peter's consent the list changes in the same pull request, and the pull request names the
  question and his answer.
- The client's copy of the palette (client ADR 1004) follows the same rule and has the same test.

## Consequences

- A colour change can no longer slip in with a merge an agent makes itself; it fails CI until the list in the
  test changes too, and that change points to Peter's answer.
- Agents that need a colour that does not exist stop and ask one question instead of adding it.

## Changes with consent

- 2026-12-14: `bright-blue-75` `#7fb0ff` added for the blue arrows in the dark theme, the value Peter had
  approved. Question: "Darf ich #7fb0ff als neue Palettenfarbe für die blauen Pfeile (dunkel) aufnehmen?",
  answer: "Ja, #7fb0ff aufnehmen".
- 2026-12-16: the light theme's page, cards and muted surfaces become `ice-86` `#c1d2ef`, `ice-93` `#dee8fb` and
  `ice-90` `#d0ddf5` (added), and `slate-92` and `slate-96` are removed (in the client also `slate-88`, unused
  there). Questions: "Welche Light-Farben soll ich genau so in die Palette übernehmen?", answer: "B Hellblau";
  "Darf ich die Farben, die B Hellblau ersetzt und die dann nirgends mehr gebraucht werden, aus der Palette
  entfernen?", answer: "Ja, entfernen".
- 2026-12-16: `sky-78` `#6ac1fc` (OKLCH hue 240) added for the blue arrows in the dark theme: `bright-blue-75`
  has the board's hue (262) and only differs in lightness, so the arrows blended into the light squares.
  Question: "Darf ich #6ac1fc als neue Palettenfarbe sky-78 für die blauen Pfeile aufnehmen?", answer: "Ja,
  aufnehmen". `bright-blue-75` stays for the logo.
