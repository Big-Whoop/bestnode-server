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
 * all counted games of one variant, centred on the listed setups. A setup is fixed by its features (F46, ADR 0062):
 * user, client, engine key, {@code id name}, processor, {@code Threads} and {@code Hash}. A pure function of its games
 * and their setups.
 */
final class Rankings {

	/** A setup with this many counted games is listed; with fewer it is provisional. */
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
	 * @param white the white entrant, {@code <user>/<client>/<engine>}
	 * @param black the black entrant
	 * @param whiteHalves white's score in half points
	 * @param endedAt when the game ended
	 * @param whiteIdName white's engine {@code id name}, or {@code null}
	 * @param blackIdName black's engine {@code id name}, or {@code null}
	 * @param whiteName the name white's engine was shown under in the game (F23)
	 * @param blackName the same for black
	 * @param whiteSetup white's setup (F46)
	 * @param blackSetup black's setup
	 */
	record RatedGame(UUID tournament, String tournamentName, Visibility visibility, int round, int board, int game,
			String white, String black, int whiteHalves, Instant endedAt, String whiteIdName, String blackIdName,
			String whiteName, String blackName, long whiteSetup, long blackSetup) {

		/** The name {@code setup} was shown under in this game, else its {@code id name}, else its key (F23). */
		String nameOf(long setup) {
			String name = setup == whiteSetup ? whiteName : blackName;
			String idName = setup == whiteSetup ? whiteIdName : blackIdName;
			return name != null ? name : idName != null ? idName : Parts.of(setup == whiteSetup ? white : black).engine();
		}

		private String encounter() {
			return tournament + "/" + round + "/" + board;
		}

		private String key() {
			return encounter() + "/" + game;
		}

		boolean involves(long setup) {
			return setup == whiteSetup || setup == blackSetup;
		}

		/** The setup's score in half points. */
		int halves(long setup) {
			return setup == whiteSetup ? whiteHalves : 2 - whiteHalves;
		}
	}

	/**
	 * A setup and the features that make it (F46, ADR 0062).
	 *
	 * @param id the setup
	 * @param entrant its engine, {@code <user>/<client>/<engine key>}
	 * @param version the engine's {@code id name}, or {@code null}
	 * @param processor the processor its client runs on, or {@code null} where unknown
	 * @param threads the engine's {@code Threads}, or {@code null} for none or unknown
	 * @param hashMb the engine's {@code Hash} in MB, or {@code null} for none or unknown
	 * @param optionsKnown whether {@code threads} and {@code hashMb} are known: not for games from before F46
	 */
	record Setup(long id, String entrant, String version, String processor, Long threads, Long hashMb,
			boolean optionsKnown) {
	}

	/**
	 * One list: the setups and the users, best first.
	 *
	 * @param computedAt when
	 * @param setups every setup with a counted game: listed, then provisional, then those not connected
	 * @param users every user with a rated setup, by their best setup
	 * @param games the counted games, for the setup pages
	 */
	record Ranking(Instant computedAt, List<SetupRow> setups, List<UserRow> users, List<RatedGame> games) {
	}

	/**
	 * A setup in a ranking.
	 *
	 * @param place its place among the rated setups, from 1; {@code null} when it is not connected
	 * @param id the setup (F46)
	 * @param setup its engine, {@code <user>/<client>/<engine>}
	 * @param user the user, or {@code null} for a client from before F05
	 * @param client the client, {@code <user>/<client>}
	 * @param engine the engine's key in the client's configuration
	 * @param machine the client's machine in its user's words, or {@code null}
	 * @param version the engine's {@code id name}, or {@code null}
	 * @param processor the processor its client runs on, or {@code null} where unknown
	 * @param threads the engine's {@code Threads}, or {@code null} for none or unknown
	 * @param hashMb its {@code Hash} in MB, or {@code null} for none or unknown
	 * @param elo the rating relative to the mean of the listed setups; {@code null} when not connected
	 * @param eloError half the width of its 95 % interval; {@code null} when not connected
	 * @param games counted games
	 * @param score its score in them, 0 to 1
	 * @param provisional fewer than {@link #LISTED_GAMES} games
	 * @param connected whether its games reach the largest group of setups that played each other
	 * @param lastPlayed when its last game ended
	 * @param displayName the name its engine was shown under in its last game (F23)
	 */
	record SetupRow(Integer place, long id, String setup, String user, String client, String engine, String machine,
			String version, String processor, Long threads, Long hashMb, Double elo, Double eloError, int games,
			double score, boolean provisional, boolean connected, Instant lastPlayed, String displayName) {
	}

	/**
	 * A user in a ranking, by their best setup.
	 *
	 * @param place from 1
	 * @param user the user
	 * @param setup the best setup's id
	 * @param elo its rating
	 * @param eloError half the width of its interval
	 * @param provisional whether that setup is provisional (the user has no listed one)
	 * @param displayName the best setup's shown name (F23)
	 */
	record UserRow(int place, String user, long setup, Double elo, Double eloError, boolean provisional,
			String displayName) {
	}

	/** The ranking of {@code games}, which are the counted games of one variant up to {@code to}. */
	static Ranking of(List<RatedGame> games, Map<Long, Setup> setups, Map<String, String> machines, Instant to) {
		return of(games, setups, machines, Set.of(), to);
	}

	/**
	 * The ranking of {@code games} without the setups of {@code closed} users (F42): their games still count for their
	 * opponents' ratings, but they are not listed.
	 */
	static Ranking of(List<RatedGame> games, Map<Long, Setup> setups, Map<String, String> machines, Set<String> closed,
			Instant to) {
		Map<Long, Integer> counts = new HashMap<>();
		Map<Long, Integer> halves = new HashMap<>();
		Map<Long, RatedGame> last = new HashMap<>();
		Map<String, Integer> perEncounter = new HashMap<>();
		for (RatedGame game : games) {
			for (long setup : List.of(game.whiteSetup(), game.blackSetup())) {
				counts.merge(setup, 1, Integer::sum);
				halves.merge(setup, game.halves(setup), Integer::sum);
				last.merge(setup, game, (a, b) -> b.endedAt().isAfter(a.endedAt()) ? b : a);
			}
			perEncounter.merge(game.encounter(), 1, Integer::sum);
		}
		Set<Long> connected = largestGroup(games);
		List<Ratings.Game> fitted = games.stream()
			.filter(game -> connected.contains(game.whiteSetup()))
			.map(game -> new Ratings.Game(key(game.whiteSetup()), key(game.blackSetup()), game.whiteHalves(),
					perEncounter.get(game.encounter()) == 2 ? game.encounter() : game.key()))
			.toList();
		Ratings ratings = Ratings.of(fitted, setup -> counts.get(Long.parseLong(setup)) >= LISTED_GAMES);

		List<SetupRow> rows = new ArrayList<>();
		for (long id : counts.keySet()) {
			RatedGame lastGame = last.get(id);
			String entrant = id == lastGame.whiteSetup() ? lastGame.white() : lastGame.black();
			Setup setup = setups.getOrDefault(id, new Setup(id, entrant,
					id == lastGame.whiteSetup() ? lastGame.whiteIdName() : lastGame.blackIdName(), null, null, null,
					false));
			Parts parts = Parts.of(setup.entrant());
			if (parts.user() != null && closed.contains(parts.user())) {
				continue;
			}
			boolean isConnected = connected.contains(id);
			int played = counts.get(id);
			rows.add(new SetupRow(null, id, setup.entrant(), parts.user(), parts.client(), parts.engine(),
					machines.get(parts.client()), setup.version(), setup.processor(), setup.threads(), setup.hashMb(),
					isConnected ? ratings.elo(key(id)) : null, isConnected ? ratings.error(key(id)) : null, played,
					halves.get(id) / 2.0 / played, played < LISTED_GAMES, isConnected, lastGame.endedAt(),
					lastGame.nameOf(id)));
		}
		Comparator<SetupRow> order = Comparator.comparing((SetupRow row) -> !row.connected())
			.thenComparing(SetupRow::provisional)
			.thenComparing(row -> row.elo() == null ? 0 : -row.elo())
			.thenComparing(row -> -row.games())
			.thenComparing(SetupRow::setup)
			.thenComparingLong(SetupRow::id);
		rows.sort(order);
		List<SetupRow> placed = new ArrayList<>();
		int place = 0;
		for (SetupRow row : rows) {
			placed.add(row.connected() ? withPlace(row, ++place) : row);
		}
		return new Ranking(to, placed, users(placed), List.copyOf(games));
	}

	/** A setup's name in the fit. */
	private static String key(long setup) {
		return Long.toString(setup);
	}

	private static SetupRow withPlace(SetupRow row, int place) {
		return new SetupRow(place, row.id(), row.setup(), row.user(), row.client(), row.engine(), row.machine(),
				row.version(), row.processor(), row.threads(), row.hashMb(), row.elo(), row.eloError(), row.games(),
				row.score(), row.provisional(), row.connected(), row.lastPlayed(), row.displayName());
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
			users.add(new UserRow(users.size() + 1, row.user(), row.id(), row.elo(), row.eloError(),
					row.provisional(), row.displayName()));
		}
		return users;
	}

	/** The setups of the largest group connected by games; ties go to the group with more games. */
	private static Set<Long> largestGroup(List<RatedGame> games) {
		Map<Long, Long> parent = new HashMap<>();
		for (RatedGame game : games) {
			union(parent, game.whiteSetup(), game.blackSetup());
		}
		Map<Long, Set<Long>> groups = new HashMap<>();
		Map<Long, Integer> groupGames = new HashMap<>();
		for (long setup : parent.keySet()) {
			groups.computeIfAbsent(find(parent, setup), key -> new HashSet<>()).add(setup);
		}
		for (RatedGame game : games) {
			groupGames.merge(find(parent, game.whiteSetup()), 1, Integer::sum);
		}
		return groups.entrySet()
			.stream()
			.max(Comparator.comparingInt((Map.Entry<Long, Set<Long>> group) -> group.getValue().size())
				.thenComparingInt(group -> groupGames.getOrDefault(group.getKey(), 0))
				.thenComparing(Map.Entry::getKey, Comparator.reverseOrder()))
			.map(Map.Entry::getValue)
			.orElse(Set.of());
	}

	private static void union(Map<Long, Long> parent, long a, long b) {
		parent.putIfAbsent(a, a);
		parent.putIfAbsent(b, b);
		long rootA = find(parent, a);
		long rootB = find(parent, b);
		if (rootA != rootB) {
			parent.put(rootA, rootB);
		}
	}

	private static long find(Map<Long, Long> parent, long setup) {
		long root = setup;
		while (parent.get(root) != root) {
			root = parent.get(root);
		}
		long next = setup;
		while (next != root) {
			long up = parent.get(next);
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
