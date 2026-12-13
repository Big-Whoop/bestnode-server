package ch.fahsel.bestnode.server.tournament;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * How many games each engine plays at the moment (F20): across all tournaments, and per tournament. An engine is its
 * entrant, {@code <client>/<engine>}, the same in every tournament. Built anew for every scheduling pass.
 */
final class GameCounts {

	private final Map<String, Integer> perEngine = new HashMap<>();

	private final Map<Key, Integer> perTournament = new HashMap<>();

	/** Counts a game of the entrant that runs or starts. */
	void add(UUID tournamentId, String entrant) {
		perEngine.merge(entrant, 1, Integer::sum);
		perTournament.merge(new Key(tournamentId, entrant), 1, Integer::sum);
	}

	/** The entrant's games across all tournaments. */
	int ofEngine(String entrant) {
		return perEngine.getOrDefault(entrant, 0);
	}

	/** The entrant's games in one tournament. */
	int inTournament(UUID tournamentId, String entrant) {
		return perTournament.getOrDefault(new Key(tournamentId, entrant), 0);
	}

	/**
	 * Whether the entrant may start one more game in the tournament: fewer than {@code tournamentCap} there and fewer
	 * than {@code engineCap} across all tournaments.
	 */
	boolean free(UUID tournamentId, String entrant, int tournamentCap, int engineCap) {
		return inTournament(tournamentId, entrant) < tournamentCap && ofEngine(entrant) < engineCap;
	}

	private record Key(UUID tournamentId, String entrant) {
	}
}
