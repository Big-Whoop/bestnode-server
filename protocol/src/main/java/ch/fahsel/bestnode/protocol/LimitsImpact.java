package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What changing a client's limits would cost, from the server only (since 0.17, F44, ADR 0060): the answer to a
 * {@link LimitsCheck}, or to a {@link LimitsChange} that it refused.
 *
 * @param requestId the question or change it answers
 * @param limits the limits it was asked about
 * @param lowering whether it is a lowering that what is committed does not fit, so the owner has to choose
 * @param committed what the client is committed to now
 * @param now what lowering at once costs: every running game to choose from, the entries withdrawn, what must be
 *        freed
 * @param afterGames what lowering after the running games costs: the games it waits for, the entries withdrawn
 * @param afterTournaments what lowering after the running tournaments waits for; it costs nothing
 * @param refused for an answer to a {@link LimitsChange}: why it was not applied
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LimitsImpact(UUID requestId, Limits limits, boolean lowering, Committed committed, Choice now,
		Choice afterGames, Choice afterTournaments, String refused) implements Message {

	/**
	 * What a client is committed to: the cost of its running games and the reservations of its entries without one
	 * (F22), in all and of entries that joined by themselves.
	 *
	 * @param inUse the running games
	 * @param reserved the reservations of entries without a running game
	 * @param autoInUse the running games' seats of auto-joined entries
	 * @param autoReserved the reservations of auto-joined entries without a running game
	 * @param games the running games
	 * @param reservations the entries without a running game that reserve one
	 */
	public record Committed(Footprint inUse, Footprint reserved, Footprint autoInUse, Footprint autoReserved,
			int games, int reservations) {
	}

	/**
	 * What one choice costs or waits for.
	 *
	 * @param games for {@code now}: every running game of the client, those that end anyway marked {@code forced};
	 *        for {@code afterGames}: the running games it waits for
	 * @param entries the entries it withdraws
	 * @param tournaments for {@code afterTournaments}: the tournaments it waits for
	 * @param free for {@code now}: how much of the running games must end at least
	 * @param autoFree for {@code now}: how much of the auto-joined running games must end at least
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Choice(List<Game> games, List<Entry> entries, List<Lowering.Tournament> tournaments, Footprint free,
			Footprint autoFree) {

		public Choice {
			games = games == null ? List.of() : List.copyOf(games);
			entries = entries == null ? List.of() : List.copyOf(entries);
			tournaments = tournaments == null ? List.of() : List.copyOf(tournaments);
		}
	}

	/**
	 * A running game of the client.
	 *
	 * @param gameId the game
	 * @param tournamentId its tournament
	 * @param tournament its tournament's name
	 * @param round its round and game, as the tournament page shows it, such as {@code 4.2}
	 * @param white white's display name
	 * @param black black's display name
	 * @param started when it started, or {@code null} when unknown
	 * @param cost what it costs this client
	 * @param autoCost what its auto-joined seats cost this client
	 * @param bothSeats whether both its engines are on this client: ending it aborts it and it is played again
	 * @param forced whether it ends anyway, because its entry is withdrawn
	 */
	public record Game(UUID gameId, UUID tournamentId, String tournament, String round, String white, String black,
			Instant started, Footprint cost, Footprint autoCost, boolean bothSeats, boolean forced) {
	}

	/**
	 * A tournament entry of the client.
	 *
	 * @param tournamentId its tournament
	 * @param tournament its tournament's name
	 * @param engine its engine's display name
	 * @param gamesLeft the games it has left, which a withdrawal loses
	 */
	public record Entry(UUID tournamentId, String tournament, String engine, int gamesLeft) {
	}
}
