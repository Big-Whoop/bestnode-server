package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Features;
import ch.fahsel.bestnode.server.tournament.RankingsLifecycle.SiteRank;

/** Where an engine's setup stands in the site's ranking of a variant (F49), as {@link RankingsLifecycle} keeps it. */
public interface SiteRanking {

	/**
	 * The place of the setup the engine plays as, or {@code null} when it has none.
	 *
	 * @param variant the ranking's variant
	 * @param entrant the engine, {@code <user>/<client>/<engine key>}
	 * @param version its {@code id name}
	 * @param features its processor, threads and hash, or {@code null} where unknown
	 */
	SiteRank rank(Variant variant, String entrant, String version, Features features);
}
