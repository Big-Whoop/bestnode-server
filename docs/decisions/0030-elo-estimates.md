# 0030: Elo estimates: Ordo's model, a small prior, game pairs as units, rankings over a window

- **Status:** accepted when the F18 spec is merged
- **Date:** 2026-12-13
- **Decided by:** Peter (merging the F18 spec)

## Context

Points and tie-breaks say who won a tournament, not by how much or how surely. Engine testers read Elo
differences with 95 % intervals and LOS: cutechess-cli and fastchess print them per match (trinomial, and
pentanomial for paired openings), Ordo and BayesElo fit ratings for many players, Fishtest showed that games of
one opening pair are correlated and must be counted as a pair. BestNode's standings are computed on the server
from the tournament's games after every result and streamed to spectators.

## Decision

- Ratings per entry are the **maximum likelihood fit of the logistic Elo model** over the tournament's counted
  games, draws as half points (Ordo), with **one virtual draw per entry** against a fixed opponent at 0 so that
  every rating is finite (BayesElo's prior, weaker), shifted to a **field mean of 0**.
- Their 95 % intervals come from the **sandwich covariance** with a **game pair as one unit** (cluster-robust),
  which for two entries is the pentanomial interval and without pairs the trinomial one.
- LOS between neighbours in the standings comes from the same covariance.
- Ratings are computed on the server, as part of the standings, and stored nowhere. The **head-to-head** of two
  entries is computed in the browser **exactly as fastchess** does, from the games the tournament view holds.
- Elo is not a tie-break.
- Across tournaments (F18 part 2), the same fit runs over the rated games of the last 180 days per variant and
  ranks **setups** (user, client, engine name) and users by their best setup; only the part connected by games is
  rated; a daily snapshot per setup keeps the history.

## Consequences

- The numbers can be checked against Ordo, fastchess and cutechess output; small differences to Ordo come from
  the prior and the symmetric interval.
- Forfeits and aborted games are not in any statistic, so an entry's rating may rest on fewer games than its
  points.
- An SPRT needs a match of open length and is left to a later decision.
