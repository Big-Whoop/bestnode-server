package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Competitor;
import ch.fahsel.bestnode.server.game.GameHeader;
import ch.fahsel.bestnode.server.tournament.RankingsLifecycle;
import ch.fahsel.bestnode.server.tournament.RankingsLifecycle.SiteRank;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The running tournament games of a variant, strongest first by the site's ranking (F49, ADR 0065), for the follow of
 * the strongest engine on the site. A game is as strong as its stronger side, then its weaker side, then the earlier
 * start; a side is found in the ranking by its engine, {@code id name} and the features its client reported at the
 * start (F46). Games whose sides both have no place are left out.
 */
@Component
public class Strongest {

	private final LiveGames games;

	private final RankingsLifecycle rankings;

	public Strongest(LiveGames games, RankingsLifecycle rankings) {
		this.games = games;
		this.rankings = rankings;
	}

	/**
	 * One side of a game.
	 *
	 * @param entrant {@code <client>/<engine>}, as the tournament names it
	 * @param name the name it is shown under (F23)
	 * @param client its client, {@code <user>/<client>}
	 * @param place its setup's place in the site's ranking, or {@code null} when it has none
	 * @param provisional whether that setup has fewer than 20 games
	 */
	public record Side(String entrant, String name, String client, Integer place, boolean provisional) {
	}

	/**
	 * A running game with the places of its sides.
	 *
	 * @param gameId the game
	 * @param tournament its tournament
	 * @param tournamentName the tournament's name
	 * @param round its round, board and game, such as {@code 3.2.1}
	 * @param startedAt when it started
	 * @param resume whether it continues an interrupted game (F06)
	 * @param white white
	 * @param black black
	 */
	public record Game(UUID gameId, UUID tournament, String tournamentName, String round, Instant startedAt,
			boolean resume, Side white, Side black) {

		/** The better place of the two sides; {@link Integer#MAX_VALUE} for none. */
		int best() {
			return Math.min(rank(white), rank(black));
		}

		/** The worse place of the two sides; {@link Integer#MAX_VALUE} for none. */
		int worst() {
			return Math.max(rank(white), rank(black));
		}

		private static int rank(Side side) {
			return side.place() == null ? Integer.MAX_VALUE : side.place();
		}
	}

	/** Stronger first: the better place, then the worse place, then the earlier start. */
	static final Comparator<Game> ORDER = Comparator.comparingInt(Game::best)
		.thenComparingInt(Game::worst)
		.thenComparing(Game::startedAt, Comparator.nullsLast(Comparator.naturalOrder()))
		.thenComparing(Game::gameId);

	/** The running tournament games of the variant in which a side has a place, strongest first. */
	public List<Game> games(Variant variant) {
		return games.running()
			.stream()
			.filter(game -> game.header().tournamentId() != null && game.header().variant() == variant)
			.map(game -> of(game.header(), side(variant, game, Color.WHITE), side(variant, game, Color.BLACK)))
			.filter(game -> game.best() != Integer.MAX_VALUE)
			.sorted(ORDER)
			.toList();
	}

	private static Game of(GameHeader header, Side white, Side black) {
		return new Game(header.id(), header.tournamentId(), header.event(), header.round(), header.startedAt(),
				header.continues() != null, white, black);
	}

	private Side side(Variant variant, LiveGame game, Color color) {
		Competitor competitor = color == Color.WHITE ? game.header().white() : game.header().black();
		String entrant = competitor.client() + "/" + competitor.engine();
		SiteRank rank = rankings.rank(variant, entrant, competitor.idName(), game.features(color));
		return new Side(entrant, competitor.displayName(), competitor.client(), rank == null ? null : rank.place(),
				rank != null && rank.provisional());
	}
}
