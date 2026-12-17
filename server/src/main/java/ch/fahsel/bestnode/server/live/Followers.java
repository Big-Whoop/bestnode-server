package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.Player;
import ch.fahsel.bestnode.server.game.StartGate;
import ch.fahsel.bestnode.server.tournament.SiteRanking;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The spectators who follow a tournament from game to game (the game page's Follow), and the {@link StartGate} that
 * holds a tournament game until those following into it have opened it, at most the tournament's wait (ADR 0025).
 * <p>
 * A viewer is one browser tab, named by a random id it chooses. It tells what it follows ({@link Follow}); its
 * streams of the tournament and of games, opened with its id, say where it is. It counts while one of them is
 * open, or for {@code grace} after the last one closed.
 */
@Component
public class Followers implements StartGate {

	private static final Logger LOG = LoggerFactory.getLogger(Followers.class);

	/** The longest entrant a target may name. */
	static final int MAX_ENTRANT = 300;

	private final Map<UUID, Viewer> viewers = new ConcurrentHashMap<>();

	private final LiveGames games;

	private final FollowProperties properties;

	/** Whether a side of a game has a place on the site, for a follow of the site (F49). */
	private final SiteRanking rankings;

	public Followers(LiveGames games, SiteRanking rankings, FollowProperties properties) {
		this.games = games;
		this.rankings = rankings;
		this.properties = properties;
	}

	/**
	 * What a viewer follows.
	 *
	 * @param tournament the tournament whose games it follows
	 * @param target the next game that starts, any game being played, or one entrant's games
	 * @param from the game it is on and waits to end, or {@code null}
	 * @param to the game it has chosen to go to once {@code from} has ended, or {@code null} while it has none
	 * @param visible for a follow of the site (F49), the tournaments the viewer may see, whose games it may go to;
	 *        {@code null} for a follow of one tournament
	 */
	public record Follow(UUID tournament, Target target, UUID from, UUID to, Set<UUID> visible) {

		public Follow {
			visible = visible == null ? null : Set.copyOf(visible);
		}

		/** A follow of one tournament. */
		public Follow(UUID tournament, Target target, UUID from, UUID to) {
			this(tournament, target, from, to, null);
		}

		/** Whether a game of the tournament may be one it goes to. */
		boolean covers(GameSetup setup) {
			return target.site() ? visible != null && visible.contains(setup.tournamentId())
					: setup.tournamentId().equals(tournament);
		}
	}

	/**
	 * What a follow goes to: the next game that starts, any game being played, the games of one entrant, the strongest
	 * game of the tournament, or the strongest game of a variant on the site (F49).
	 *
	 * @param kind the kind
	 * @param entrant the entrant of {@link Kind#ENGINE}, else {@code null}
	 * @param variant the variant of {@link Kind#SITE}, else {@code null}
	 */
	public record Target(Kind kind, String entrant, Variant variant) {

		/** The kinds of target. */
		public enum Kind {
			NEXT, ANY, ENGINE, STRONGEST, SITE
		}

		Target(Kind kind, String entrant) {
			this(kind, entrant, null);
		}

		/**
		 * The target of the game page's value: {@code next}, {@code any}, {@code engine:<entrant>}, {@code strongest}
		 * or {@code site:<variant>} for a variant with a ranking; else null.
		 */
		public static Target parse(String key) {
			if (key == null) {
				return null;
			}
			return switch (key) {
				case "next" -> new Target(Kind.NEXT, null);
				case "any" -> new Target(Kind.ANY, null);
				case "strongest" -> new Target(Kind.STRONGEST, null);
				case "site:standard" -> new Target(Kind.SITE, null, Variant.STANDARD);
				case "site:chess960" -> new Target(Kind.SITE, null, Variant.CHESS960);
				default -> {
					String entrant = key.startsWith("engine:") ? key.substring("engine:".length()) : "";
					yield entrant.isEmpty() || entrant.length() > MAX_ENTRANT ? null : new Target(Kind.ENGINE, entrant);
				}
			};
		}

		/** Whether it follows the site rather than one tournament (F49). */
		public boolean site() {
			return kind == Kind.SITE;
		}

		/**
		 * Whether a viewer that has no game to go to yet may go to the game: for "next" a game that starts fresh,
		 * not the replacement of an interrupted one (F06), for "any" and the tournament's strongest every game, for an
		 * entrant a game of its own, for the site's strongest every game of the variant. Which of several the page
		 * takes for the strongest it names at once in {@code to}, as for "any" (ADR 0065).
		 */
		boolean matches(GameSetup setup) {
			return switch (kind) {
				case NEXT -> setup.continues() == null;
				case ANY, STRONGEST -> true;
				case ENGINE -> plays(setup.white()) || plays(setup.black());
				case SITE -> setup.variant() == variant;
			};
		}

		/** Whether the player is the entrant: {@code <client>/<engine>}, or the client alone for an older entry. */
		private boolean plays(Player player) {
			return entrant.equals(player.client() + "/" + player.engine().name()) || entrant.equals(player.client());
		}
	}

	/**
	 * One tab: what it follows, its open streams per game (the tournament's under no key), when its last stream
	 * closed, and when it last told what it follows.
	 */
	private record Viewer(Follow follow, Map<UUID, Integer> streams, Instant lastSeen, Instant told) {

		static final Viewer NEW = new Viewer(null, Map.of(), Instant.EPOCH, Instant.EPOCH);

		private static final UUID TOURNAMENT = new UUID(0, 0);

		Viewer with(Follow next, Instant now) {
			return new Viewer(next, streams, lastSeen, now);
		}

		Viewer opened(UUID game) {
			Map<UUID, Integer> next = new HashMap<>(streams);
			next.merge(game == null ? TOURNAMENT : game, 1, Integer::sum);
			return new Viewer(follow, Map.copyOf(next), lastSeen, told);
		}

		Viewer closed(UUID game, Instant now) {
			Map<UUID, Integer> next = new HashMap<>(streams);
			next.computeIfPresent(game == null ? TOURNAMENT : game, (key, count) -> count > 1 ? count - 1 : null);
			return new Viewer(follow, Map.copyOf(next), now, told);
		}

		boolean watching(UUID game) {
			return streams.containsKey(game);
		}

		boolean there(Instant now, Duration grace) {
			return !streams.isEmpty() || !lastSeen.plus(grace).isBefore(now);
		}

		/** Whether it is gone: not there, and it told nothing within the grace either, its streams may yet open. */
		boolean gone(Instant now, Duration grace) {
			return !there(now, grace) && told.plus(grace).isBefore(now);
		}

		boolean empty() {
			return follow == null && streams.isEmpty();
		}
	}

	/** Keeps what the viewer follows; false when there are too many viewers to keep a new one. */
	public boolean follow(UUID viewer, Follow follow) {
		Instant now = Instant.now();
		prune(now);
		// Telling alone does not make a viewer there: only its streams do.
		return update(viewer, current -> current.with(follow, now)) != null;
	}

	/** The viewer follows nothing any more. */
	public void unfollow(UUID viewer) {
		update(viewer, current -> current.with(null, Instant.now()));
	}

	/**
	 * The stream of a game, or of the tournament when {@code game} is null, as the viewer has it open: the viewer is
	 * there while it is subscribed. Without a viewer the stream as it is.
	 */
	public <T> Flux<T> watched(UUID viewer, UUID game, Flux<T> stream) {
		if (viewer == null) {
			return stream;
		}
		return Flux.defer(() -> {
			update(viewer, current -> current.opened(game));
			return stream.doFinally(signal -> update(viewer, current -> current.closed(game, Instant.now())));
		});
	}

	/**
	 * Waits until every viewer following into the game has opened it, polling every {@code poll}, at most
	 * {@code maxWait}, the tournament's setting. A viewer follows into the game when it has chosen it, or when it has none chosen yet, the
	 * game it was on has ended and its target fits the game.
	 */
	@Override
	public Mono<Void> open(GameSetup setup, Duration maxWait) {
		if (setup.tournamentId() == null || !maxWait.isPositive()) {
			return Mono.empty();
		}
		return Flux.interval(Duration.ZERO, properties.poll())
			.filter(tick -> expected(setup, Instant.now()).isEmpty())
			.next()
			.doOnNext(tick -> {
				if (tick > 0) {
					LOG.info("Game {} starts: its followers are there", setup.id());
				}
			})
			.timeout(maxWait, Mono.<Long>fromRunnable(() -> LOG
				.info("Game {} starts without {} of its followers", setup.id(), expected(setup, Instant.now()).size())))
			.then();
	}

	/** The viewers the game still waits for at {@code now}. */
	Set<UUID> expected(GameSetup setup, Instant now) {
		UUID game = setup.id();
		return viewers.entrySet().stream().filter(entry -> {
			Viewer viewer = entry.getValue();
			Follow follow = viewer.follow();
			if (follow == null || !follow.covers(setup) || viewer.watching(game)
					|| !viewer.there(now, properties.grace())) {
				return false;
			}
			if (follow.to() != null) {
				return follow.to().equals(game);
			}
			return !game.equals(follow.from()) && ended(follow.from()) && follow.target().matches(setup)
					&& (!follow.target().site() || ranked(setup));
		}).map(Map.Entry::getKey).collect(Collectors.toSet());
	}

	/**
	 * Whether a game is no longer played; one that is not live any more has ended long ago. Without a game the viewer
	 * is on the tournament's page, waiting for a game to start.
	 */
	private boolean ended(UUID game) {
		return game == null || games.game(game).map(live -> live.entry().status() != GameStatus.RUNNING).orElse(true);
	}

	/**
	 * Whether a side of the game has a place in the site's ranking of its variant: a follow of the site can go only
	 * into such a game (F49), so only such a game waits for it.
	 */
	private boolean ranked(GameSetup setup) {
		return ranked(setup, setup.white()) || ranked(setup, setup.black());
	}

	private boolean ranked(GameSetup setup, Player player) {
		return rankings.rank(setup.variant(), player.client() + "/" + player.engine().name(), player.engine().idName(),
				player.features()) != null;
	}

	/** Forgets the viewers that follow but are gone. */
	private void prune(Instant now) {
		viewers.entrySet().removeIf(entry -> entry.getValue().gone(now, properties.grace()));
	}

	/** Changes a viewer; one that follows nothing and has no stream open is forgotten. Returns the viewer, or null. */
	private Viewer update(UUID viewer, UnaryOperator<Viewer> change) {
		return viewers.compute(viewer, (id, current) -> {
			if (current == null && viewers.size() >= properties.maxViewers()) {
				return null;
			}
			Viewer next = change.apply(current == null ? Viewer.NEW : current);
			return next.empty() ? null : next;
		});
	}
}
