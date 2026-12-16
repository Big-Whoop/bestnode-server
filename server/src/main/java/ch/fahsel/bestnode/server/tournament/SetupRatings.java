package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Features;

/** Where a Swiss's seeding by ranking takes an entry's rating from (F36, F46). */
@FunctionalInterface
interface SetupRatings {

	/** No ratings: every entry is unrated. */
	SetupRatings NONE = (variant, entrant, version, features) -> null;

	/**
	 * The rating of the setup an engine will play as: the one with its {@code id name} and features; where that one
	 * has no rating, the engine's setup that played last; {@code null} when the engine has none.
	 *
	 * @param variant the variant
	 * @param entrant the engine, {@code <user>/<client>/<engine key>}
	 * @param version its {@code id name}, or {@code null}
	 * @param features its processor, threads and hash, or {@code null} where unknown
	 * @return the rating, or {@code null}
	 */
	Double rating(Variant variant, String entrant, String version, Features features);
}
