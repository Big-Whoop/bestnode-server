# F18: Elo estimates with error bars

- **Status:** approved when this pull request is merged
- **Repositories:** server only. No protocol change; the client is untouched.
- **Builds on:** F04 (standings, crosstable, double round robin pairs, the tournament stream), F06 (replacement
  games count once), F14 (Chess960 pairs are pairs too), F15 (adjudicated results count as played).

## Goal

A tournament's standings say not only who scored most but **how much stronger** each engine is and **how sure
that is**: an Elo estimate per entry with a 95 % interval, the likelihood that an entry is really stronger than
the one below it, and for any two entries their head-to-head score as Elo difference ± interval with LOS, from
pentanomial statistics when they played game pairs. The numbers are the ones engine testers know from
cutechess-cli, fastchess, Ordo and BayesElo, so that a result can be compared with theirs.

## Scope

In:

- **Ratings**: an Elo estimate per entry from all counted games of the tournament (a maximum likelihood fit of the
  logistic Elo model, as Ordo does), relative to the field average, with a 95 % interval that takes game pairs
  into account; and **LOS next**: the likelihood of superiority over the entry one place below.
- **Head-to-head** of any two entries, as cutechess-cli and fastchess print it: wins, draws, losses, score,
  draw ratio, Elo difference ± 95 % interval and LOS; with the pentanomial counts when they played game pairs.
- **Tournament summary**: games counted, White wins, draws, Black wins, draw ratio.
- Web UI: an Elo and a LOS column in the standings, a head-to-head dialog from the crosstable and the standings,
  a match box for tournaments of two entries, the summary line.
- `Standings` (REST and the stream) carry the ratings and the summary; the head-to-head is computed in the browser
  from the games the tournament view already holds.

Not in:

- **SPRT** (stop a match once H0 or H1 is accepted): it needs a match of open length, which today's round robins
  are not; a later feature, together with the gauntlet's cycles (see the open questions).
- A **LOS matrix** of all entries, an **anchor** (one entry with a fixed rating, such as its CCRL rating) and
  ratings across several tournaments (a rating list): later, if wanted.
- Normalized Elo (Fishtest's nElo), White advantage or draw Elo as model parameters (BayesElo): not in the model.
- Elo in the tie-breaks: the order of the standings stays as F04 defines it (points, Sonneborn-Berger, direct
  encounter, wins).
- PGN: unchanged.

## Behaviour

### Words

- **Counted game**: a game played to a result on the board, adjudicated games (F15) included. Forfeits, byes and
  aborted games are not counted: they say nothing about strength. A game interrupted and continued as a
  replacement game (F06) is one counted game with the replacement's result, as in the standings.
- **Game pair**: the two games of one pairing that the schedule plays from the same start position with colours
  swapped: today the two games `r.b.1` and `r.b.2` of a double round robin pairing (F04), in Chess960 too (F14).
  A pair is **complete** when both of its games are counted. Features that schedule more pairs later (opening
  books, gauntlet cycles) name theirs the same way, as two games of one pairing.
- **Score** of an entry in a game: 1, ½ or 0; of a pair: the sum of both games divided by 2, so one of 0, ¼, ½, ¾,
  1. The **pentanomial** counts of a head-to-head are the number of complete pairs with each of these five scores,
  from the first entry's view, written `[0, ¼, ½, ¾, 1]` (LL, LD, DD or WL, WD, WW).
- **Elo of a score** s: `Elo(s) = −400 · log10(1/s − 1)`; undefined at s = 0 and s = 1.
- **Φ**: the standard normal distribution function; 1.96 its 97.5 % quantile.

### Ratings (server)

Computed in `Standings.of` with the rest of the standings, a pure function of the tournament's counted games:

1. **Model.** Each entry i has a rating rᵢ; the expected score of i against j is
   `E(i, j) = 1 / (1 + 10^((rⱼ − rᵢ)/400))`. A draw counts as ½ win, as in Ordo.
2. **Prior.** Each entry plays one virtual draw against a virtual opponent fixed at rating 0. This keeps every
   rating finite (an entry with 100 % or 0 %, or a group that beat everyone else so far) and moves an entry with
   many games by a fraction of an Elo point only. The virtual games are not shown anywhere.
3. **Fit.** The ratings solve, for every entry, `actual score = expected score` over its counted and virtual
   games (maximum likelihood), by Newton's method from all zeros until no rating moves by more than 0.001; then
   they are shifted so that the **mean of the entries with at least one counted game is 0**. Entries without a
   counted game get no rating.
4. **Interval.** The covariance of the ratings is the sandwich `J⁻¹ V J⁻¹`: J is the model's information matrix
   over all counted and virtual games, V the sum over **units** of the outer product of their residuals
   (actual − expected score per entry), where a unit is a complete game pair, or a single counted game that is not
   in one. Counting a pair as one unit is what makes the interval pentanomial: two games from the same opening
   are not treated as independent. The inverse is taken under the constraint "mean 0" (the pseudo-inverse on the
   rated entries). The entry's interval is `±1.96 · √Cov(i, i)`, symmetric.
5. **LOS next.** For the entry i on place k and the entry j on place k + 1 in the standings' order, both rated:
   `Φ((rᵢ − rⱼ) / √(Cov(i,i) + Cov(j,j) − 2·Cov(i,j)))`. It can be below 50 % when the entry below has the higher
   rating (an entry ahead on points by luck of the schedule).

For two entries and no virtual games this is exactly the head-to-head below with the delta method; the prior and
the symmetric interval make the ratings of a two-entry tournament differ from the head-to-head by a little,
which is why the match box shows the head-to-head (see Web UI).

`Standings` gains:

```json
"standings": [
  { "place": 1, "entrant": "ryzen/sf", "points": 7.5, "...": "as F04",
    "elo": 63.4, "eloError": 41.2, "losNext": 0.93 }
],
"summary": { "games": 30, "whiteWins": 9, "draws": 17, "blackWins": 4 }
```

| Field | Meaning |
|---|---|
| `elo` | rating relative to the field mean, in Elo; `null` without a counted game |
| `eloError` | half-width of the 95 % interval, in Elo; `null` without a counted game |
| `losNext` | likelihood that this entry is stronger than the next one in the standings, 0 to 1; `null` for the last place or when either has no rating |
| `summary` | counted games of the tournament and their results by colour |

The values travel wherever `Standings` travels: `GET /api/tournaments/{id}`, the stream's `snapshot` and its
`standings` event. Nothing is stored; the values are computed from the games each time.

### Head-to-head (browser)

`lib/elo.ts` computes, for two entries A and B, from the tournament view's games:

- **Counts**: A's wins, draws, losses in counted games between them; score `s = (W + D/2) / N`; draw ratio `D / N`.
- **Pentanomial**, when every counted game between them is in a complete pair, except the one game of a pair whose
  second game is not counted yet (that game is then left out and shown as *1 game waiting for its pair*): P
  complete pairs with counts p₀…p₄ and pair scores x₀…x₄ = 0, ¼, ½, ¾, 1; `s = Σ pₖxₖ / P`,
  `σ² = Σ pₖ(xₖ − s)² / P`, standard error `se = √(σ²/P)`, `LOS = Φ((s − ½) / se)`.
- **Trinomial**, otherwise (single round robin, or games outside pairs): `σ² = (W(1−s)² + D(½−s)² + L·s²) / N`,
  `se = √(σ²/N)`, `LOS = ½ · (1 + erf((W − L) / √(2(W + L))))`.
- **Elo difference**: `Elo(s)` ± `(Elo(s + 1.96·se) − Elo(s − 1.96·se)) / 2`, as fastchess prints it. Where a
  bound leaves (0, 1), it is shown as `∞`; at s = 0 or s = 1 the difference itself is `−∞` or `+∞`. LOS is `—`
  when W = L = 0 (trinomial) or se = 0 (pentanomial).

Examples (also test cases): W 30, D 50, L 20 → Elo +34.9 ± 48.5, LOS 92.1 %. Pentanomial [2, 10, 25, 9, 4] →
Elo +10.4 ± 44.8, LOS 67.7 %.

### Web UI

- **Standings**: two columns after *Pts*: **Elo**, as `+63 ±41` (rounded, sign always shown, `±` in the muted
  text token), and **LOS**, as `93 %` (LOS next; the tooltip says *likelihood of being stronger than the entry
  below*). Both appear from the container width at which SB appears (`@xl`), so the phone keeps today's columns.
  Empty for an entry without a counted game. The column header's tooltip explains *Elo relative to the field
  average, 95 % interval*.
- **Head-to-head dialog**: opens from a crosstable cell, or from the entry menu's *Compare with…*, for two
  entries:
  - *Ryzen-SF vs Llmb-Lc0: +34.9 ± 48.5 Elo, LOS 92.1 %*
  - *W 30 · D 50 · L 20 (100 games), score 55.0 %, draws 50.0 %*
  - with pairs: *Pairs [2, 10, 25, 9, 4] (50 pairs)*, a small table with the five columns LL, LD, DD+WL, WD, WW;
  - *trinomial* or *pentanomial* named under the numbers, with a one-line explanation in its tooltip;
  - live: the dialog updates with every result.
- **Match box**: a tournament of exactly two entries shows the head-to-head in a card above the standings
  (the same content as the dialog), because a match is what testers run and the line they read.
- **Summary line** under the standings' header: *30 games: White 9, draws 17, Black 4 (57 % draws)*.
- Colours: none new; Elo and LOS use the existing text tokens (no green/red for good/bad, the numbers speak).

## Acceptance criteria

1. Counted games: forfeits, byes and aborted games change no rating, summary or head-to-head; an adjudicated game
   counts; a game with a replacement counts once with the replacement's result (standings tests with prepared
   result sets).
2. Ratings for a prepared round robin of four entries match reference values (computed once with an independent
   implementation, written into the test with its inputs) within 0.1 Elo, and their mean over the rated entries is
   0 within 0.001.
3. An entry with all wins, one with all losses, and a group that beat all others get finite ratings in the right
   order.
4. Two entries, many games, prior aside: the rating difference and its interval agree with the head-to-head's delta
   method within 1 Elo (shows that the sandwich reduces to the trinomial and, with pairs, to the pentanomial).
5. Pairs: compared with the same games counted as unpaired games, pairs whose two games go the same way (WW and
   LL: the opening decided) give a wider interval, and pairs that split (WL) a narrower one, as pentanomial
   statistics must.
6. LOS next is `Φ` of the difference over its standard error from the covariance, `null` for the last place, and
   below 0.5 when the entry below has the higher rating.
7. `GET /api/tournaments/{id}`, the stream's `snapshot` and `standings` events carry `elo`, `eloError`, `losNext`
   and `summary`; a tournament with no counted game has `null` ratings and a zero summary.
8. `lib/elo.ts` reproduces the two examples above to one decimal and the special cases (score 0 or 1, W = L = 0,
   se = 0, a pair waiting for its second game) (frontend tests).
9. The standings show Elo and LOS from `@xl`, the dialog opens from a crosstable cell and from *Compare with…*,
   the match box appears for exactly two entries, the summary line shows the colour counts (frontend tests).
10. `Standings.of` for 64 entries and a complete double round robin (4032 games) takes under 50 ms on CI.
11. `palette.test.ts` passes without a new colour; screenshots of standings, dialog and match box in
    `screenshots/`, light and dark, and the phone standings.

## Decisions

- **Ordo's model, BayesElo's prior, Fishtest's pairs** (ADR 0030): maximum likelihood Elo with draws as half points
  is what Ordo and most rating lists compute; one virtual draw per entry keeps it finite early in a tournament, as
  BayesElo's prior does; counting a game pair as one unit gives pentanomial intervals, which Fishtest showed to be
  the honest ones for paired openings.
- **The field average is 0**: no entry is special, and a rating means "this much above the average of this
  tournament". An anchor can come later.
- **Ratings on the server, head-to-head in the browser**: the fit needs Newton's method and a matrix inverse, and
  everybody should see the same numbers; it is O(n) data on the stream. The head-to-head of any two entries would
  be O(n²) on every `standings` event, but is three counts and a formula from games the browser has anyway.
- **Head-to-head exactly as fastchess**: anyone can check a BestNode match against fastchess or cutechess output.
- **Not a tie-break**: the standings' order is F04's; Elo only informs.
- **No colour for good or bad**: an Elo of −30 is not an error.

## Open questions

Each with a recommendation; answered by Peter before the spec is approved.

1. **Rating model for more than two entries.** (a) Ordo-style maximum likelihood with a small prior, as above;
   (b) a simple performance rating per entry against the average of its opponents (no fit, but wrong when the
   schedule is unbalanced, e.g. a withdrawn entry); (c) the full BayesElo model with White advantage and draw Elo.
   **Recommendation: (a)**: the standard of rating lists, robust while a tournament is running, and it reduces to
   the familiar head-to-head for two entries.
2. **Where the numbers show.** (a) Elo and LOS columns in the standings from tablet width, the head-to-head in a
   dialog and as match box for two entries, as above; (b) a separate *Statistics* card under the crosstable.
   **Recommendation: (a)**: next to the points, where the question "is this lead real?" comes up.
3. **SPRT.** (a) A later feature with a *match of open length* (two entries, game pairs until SPRT decides or a
   maximum is reached), together with the gauntlet's cycles; (b) here, display only: an LLR with H0/H1 bounds
   that the owner sets, but no stopping. **Recommendation: (a)**: an SPRT that does not stop the match is little
   use, and stopping needs a schedule that today's round robins do not have.
4. **Prior strength.** One virtual draw per entry (as above), two (BayesElo's default), or none with `—` for
   ratings that do not exist yet. **Recommendation: one**: finite ratings from the first game, negligible after
   twenty.
