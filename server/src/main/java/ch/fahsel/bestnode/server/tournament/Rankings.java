package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The rankings of setups and users across rated tournaments (F18 part 2, ADR 0030): the fit of {@link Ratings} over
 * the counted games of one variant in a window of time, centred on the listed setups. A pure function of its games.
 */
final class Rankings {

	/** A setup with this many counted games in the window is listed; with fewer it is provisional. */
	static final int LISTED_GAMES = 20;

	private Rankings() {
	}

	/**
	 * A counted game of a rated tournament.
	 *
	 * @param tournament the tournament
	 * @param tournamentName its name
	 * @param visibility who may see it
	 * @param round the round
	 * @param board the board
	 * @param game the game of the encounter
	 * @param white the white setup: the entrant, {@code <user>/<client>/<engine>}
	 * @param black the black setup
	 * @param whiteHalves white's score in half points
	 * @param endedAt when the game ended
	 * @param whiteIdName white's engine {@code id name}, or {@code null}
	 * @param blackIdName black's engine {@code id name}, or {@code null}
	 * @param whiteName the name white's engine was shown under in the game (F23)
	 * @param blackName the same for black
	 */
	record RatedGame(UUID tournament, String tournamentName, Visibility visibility, int round, int board, int game,
			String white, String black, int whiteHalves, Instant endedAt, String whiteIdName, String blackIdName,
			String whiteName, String blackName) {

		/** A game from before F23, shown by the {@code id name}s. */
		RatedGame(UUID tournament, String tournamentName, Visibility visibility, int round, int board, int game,
				String white, String black, int whiteHalves, Instant endedAt, String whiteIdName, String blackIdName) {
			this(tournament, tournamentName, visibility, round, board, game, white, black, whiteHalves, endedAt,
					whiteIdName, blackIdName, whiteIdName, blackIdName);
		}

		/** The name {@code setup} was shown under in this game, else its {@code id name}, else its key (F23). */
		String nameOf(String setup) {
			String name = setup.equals(white) ? whiteName : blackName;
			String idName = setup.equals(white) ? whiteIdName : blackIdName;
			return name != null ? name : idName != null ? idName : Parts.of(setup).engine();
		}

		private String encounter() {
			return tournament + "/" + round + "/" + board;
		}

		private String key() {
			return encounter() + "/" + game;
		}

		boolean involves(String setup) {
			return setup.equals(white) || setup.equals(black);
		}

		/** The setup's score in half points. */
		int halves(String setup) {
			return setup.equals(white) ? whiteHalves : 2 - whiteHalves;
		}
	}

	/**
	 * One list: the setups and the users, best first.
	 *
	 * @param computedAt when
	 * @param from the start of the window
	 * @param to its end
	 * @param setups every setup with a counted game in the window: listed, then provisional, then those not connected
	 * @param users every user with a rated setup, by their best setup
	 * @param games the games of the window, for the setup pages
	 */
	record Ranking(Instant computedAt, Instant from, Instant to, List<SetupRow> setups, List<UserRow> users,
			List<RatedGame> games) {
	}

	/**
	 * A setup in a ranking.
	 *
	 * @param place its place among the rated setups, from 1; {@code null} when it is not connected
	 * @param setup {@code <user>/<client>/<engine>}
	 * @param user the user, or {@code null} for a client from before F05
	 * @param client the client, {@code <user>/<client>}
	 * @param engine the engine's name in the client's configuration
	 * @param machine the client's machine in words, or {@code null}
	 * @param lastIdName the engine's {@code id name} in its last game
	 * @param elo the rating relative to the mean of the listed setups; {@code null} when not connected
	 * @param eloError half the width of its 95 % interval; {@code null} when not connected
	 * @param games counted games in the window
	 * @param score its score in them, 0 to 1
	 * @param provisional fewer than {@link #LISTED_GAMES} games
	 * @param connected whether its games reach the largest group of setups that played each other
	 * @param lastPlayed when its last game ended
	 * @param displayName the name its engine was shown under in its last game (F23)
	 */
	record SetupRow(Integer place, String setup, String user, String client, String engine, String machine,
			String lastIdName, Double elo, Double eloError, int games, double score, boolean provisional,
			boolean connected, Instant lastPlayed, String displayName) {
	}

	/**
	 * A user in a ranking, by their best setup.
	 *
	 * @param place from 1
	 * @param user the user
	 * @param setup the best setup
	 * @param elo its rating
	 * @param eloError half the width of its interval
	 * @param provisional whether that setup is provisional (the user has no listed one)
	 * @param displayName the best setup's shown name (F23)
	 */
	record UserRow(int place, String user, String setup, Double elo, Double eloError, boolean provisional,
			String displayName) {
	}

	/** The ranking of {@code games}, which are the counted games of one variant from {@code from} to {@code to}. */
	static Ranking of(List<RatedGame> games, Map<String, String> machines, Instant from, Instant to) {
		return of(games, machines, Set.of(), from, to);
	}

	/**
	 * The ranking of {@code games} without the setups of {@code closed} users (F42): their games still count for their
	 * opponents' ratings, but they are not listed.
	 */
	static Ranking of(List<RatedGame> games, Map<String, String> machines, Set<String> closed, Instant from, Instant to) {
		Map<String, Integer> counts = new HashMap<>();
		Map<String, Integer> halves = new HashMap<>();
		Map<String, RatedGame> last = new HashMap<>();
		Map<String, Integer> perEncounter = new HashMap<>();
		for (RatedGame game : games) {
			for (String setup : List.of(game.white(), game.black())) {
				counts.merge(setup, 1, Integer::sum);
				halves.merge(setup, game.halves(setup), Integer::sum);
				last.merge(setup, game, (a, b) -> b.endedAt().isAfter(a.endedAt()) ? b : a);
			}
			perEncounter.merge(game.encounter(), 1, Integer::sum);
		}
		Set<String> connected = largestGroup(games);
		List<Ratings.Game> fitted = games.stream()
			.filter(game -> connected.contains(game.white()))
			.map(game -> new Ratings.Game(game.white(), game.black(), game.whiteHalves(),
					perEncounter.get(game.encounter()) == 2 ? game.encounter() : game.key()))
			.toList();
		Ratings ratings = Ratings.of(fitted, setup -> counts.get(setup) >= LISTED_GAMES);

		List<SetupRow> rows = new ArrayList<>();
		for (String setup : counts.keySet()) {
			Parts parts = Parts.of(setup);
			if (parts.user() != null && closed.contains(parts.user())) {
				continue;
			}
			RatedGame lastGame = last.get(setup);
			String lastIdName = setup.equals(lastGame.white()) ? lastGame.whiteIdName() : lastGame.blackIdName();
			boolean isConnected = connected.contains(setup);
			int played = counts.get(setup);
			rows.add(new SetupRow(null, setup, parts.user(), parts.client(), parts.engine(),
					machines.get(parts.client()), lastIdName, isConnected ? ratings.elo(setup) : null,
					isConnected ? ratings.error(setup) : null, played, halves.get(setup) / 2.0 / played,
					played < LISTED_GAMES, isConnected, lastGame.endedAt(), lastGame.nameOf(setup)));
		}
		Comparator<SetupRow> order = Comparator.comparing((SetupRow row) -> !row.connected())
			.thenComparing(SetupRow::provisional)
			.thenComparing(row -> row.elo() == null ? 0 : -row.elo())
			.thenComparing(row -> -row.games())
			.thenComparing(SetupRow::setup);
		rows.sort(order);
		List<SetupRow> placed = new ArrayList<>();
		int place = 0;
		for (SetupRow row : rows) {
			placed.add(row.connected() ? withPlace(row, ++place) : row);
		}
		return new Ranking(to, from, to, placed, users(placed), List.copyOf(games));
	}

	private static SetupRow withPlace(SetupRow row, int place) {
		return new SetupRow(place, row.setup(), row.user(), row.client(), row.engine(), row.machine(),
				row.lastIdName(), row.elo(), row.eloError(), row.games(), row.score(), row.provisional(),
				row.connected(), row.lastPlayed(), row.displayName());
	}

	/** Each user once, with their best connected setup: a listed one before a provisional one. */
	private static List<UserRow> users(List<SetupRow> setups) {
		Map<String, SetupRow> best = new LinkedHashMap<>();
		for (SetupRow row : setups) {
			if (row.user() != null && row.connected()) {
				best.putIfAbsent(row.user(), row);
			}
		}
		List<UserRow> users = new ArrayList<>();
		for (SetupRow row : best.values()) {
			users.add(new UserRow(users.size() + 1, row.user(), row.setup(), row.elo(), row.eloError(),
					row.provisional(), row.displayName()));
		}
		return users;
	}

	/** The setups of the largest group connected by games; ties go to the group with more games. */
	private static Set<String> largestGroup(List<RatedGame> games) {
		Map<String, String> parent = new HashMap<>();
		for (RatedGame game : games) {
			union(parent, game.white(), game.black());
		}
		Map<String, Set<String>> groups = new HashMap<>();
		Map<String, Integer> groupGames = new HashMap<>();
		for (String setup : parent.keySet()) {
			groups.computeIfAbsent(find(parent, setup), key -> new HashSet<>()).add(setup);
		}
		for (RatedGame game : games) {
			groupGames.merge(find(parent, game.white()), 1, Integer::sum);
		}
		return groups.entrySet()
			.stream()
			.max(Comparator.comparingInt((Map.Entry<String, Set<String>> group) -> group.getValue().size())
				.thenComparingInt(group -> groupGames.getOrDefault(group.getKey(), 0))
				.thenComparing(Map.Entry::getKey, Comparator.reverseOrder()))
			.map(Map.Entry::getValue)
			.orElse(Set.of());
	}

	private static void union(Map<String, String> parent, String a, String b) {
		parent.putIfAbsent(a, a);
		parent.putIfAbsent(b, b);
		String rootA = find(parent, a);
		String rootB = find(parent, b);
		if (!rootA.equals(rootB)) {
			parent.put(rootA, rootB);
		}
	}

	private static String find(Map<String, String> parent, String setup) {
		String root = setup;
		while (!parent.get(root).equals(root)) {
			root = parent.get(root);
		}
		String next = setup;
		while (!next.equals(root)) {
			String up = parent.get(next);
			parent.put(next, root);
			next = up;
		}
		return root;
	}

	/** A setup's name in parts: {@code <user>/<client>/<engine>}, or {@code <client>/<engine>} from before F05. */
	record Parts(String user, String client, String engine) {

		static Parts of(String setup) {
			int engine = setup.lastIndexOf('/');
			String client = engine < 0 ? setup : setup.substring(0, engine);
			int user = client.indexOf('/');
			return new Parts(user < 0 ? null : client.substring(0, user), client,
					engine < 0 ? "" : setup.substring(engine + 1));
		}
	}
}
