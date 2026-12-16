package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Footprint;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.game.Competitor;
import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameEvents;
import ch.fahsel.bestnode.server.game.GameHeader;
import ch.fahsel.bestnode.server.game.Lobby;
import ch.fahsel.bestnode.server.game.Player;
import ch.fahsel.bestnode.server.game.PlayerDirectory;
import ch.fahsel.bestnode.server.tournament.Presence;
import ch.fahsel.bestnode.server.tournament.TournamentDirector;
import ch.fahsel.bestnode.server.tournament.TournamentEvents;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * The online overview (F43, ADR 0058): the connected clients and their engines from the lobby, the running games and
 * whose turn it is from the game events, what the tournaments hold of the engines from the director, and who has the
 * site open from {@link WebPresence}; built in memory after each change, at most once per
 * {@link OnlineProperties#interval()}, and cut to what each viewer may see.
 */
@Component
public class Online implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(Online.class);

	/** The engine states, busiest first: the busiest of an engine's games decides its state. */
	static final List<String> STATES = List.of("on-move", "playing", "starting", "held", "away", "reserved", "idle");

	private final PlayerDirectory directory;

	private final GameEvents games;

	private final TournamentEvents tournamentEvents;

	private final TournamentDirector director;

	private final WebPresence web;

	private final OnlineProperties properties;

	private final Map<UUID, RunningGame> running = new ConcurrentHashMap<>();

	private final Sinks.Many<State> states = Sinks.many().replay().latest();

	private Disposable following;

	public Online(PlayerDirectory directory, GameEvents games, TournamentEvents tournamentEvents,
			TournamentDirector director, WebPresence web, OnlineProperties properties) {
		this.directory = directory;
		this.games = games;
		this.tournamentEvents = tournamentEvents;
		this.director = director;
		this.web = web;
		this.properties = properties;
	}

	@Override
	public synchronized void start() {
		if (following == null) {
			following = follow().subscribe(state -> LOG.trace("Online overview built at {}", state.at()),
					error -> LOG.error("Online overview stopped: {}", error.getMessage(), error));
		}
	}

	@Override
	public synchronized void stop() {
		if (following != null) {
			following.dispose();
			following = null;
		}
	}

	@Override
	public synchronized boolean isRunning() {
		return following != null && !following.isDisposed();
	}

	@Override
	public int getPhase() {
		// with the live games: before the games start, so that every game is seen from its start
		return DEFAULT_PHASE - 1;
	}

	/**
	 * Builds the overview after every change, at most once per interval, and publishes it. The lobby and the user
	 * numbers live in this subscription.
	 */
	Flux<State> follow() {
		return Flux.defer(() -> {
			// the running games are this subscription's: a restart starts from the games that start from then on
			running.clear();
			Flux<Lobby> lobbies = directory.lobby().cache(1);
			return follow(lobbies, Flux.merge(lobbies,
					games.events().onBackpressureBuffer().concatMap(this::applied),
					tournamentEvents.events(),
					web.changes(),
					Flux.interval(properties.refresh())), director::presence);
		});
	}

	/** Builds the overview once at once and then after the changes, at most once per interval. */
	Flux<State> follow(Flux<Lobby> lobbies, Flux<?> changes, Supplier<Mono<Presence>> presence) {
		return Flux.defer(() -> {
			Map<String, Integer> numbers = new LinkedHashMap<>();
			return Flux.<Object>merge(changes, Mono.just(Boolean.TRUE))
				.sample(properties.interval())
				.onBackpressureLatest()
				.concatMap(change -> Mono.zip(lobbies.next(), presence.get())
					.map(both -> build(both.getT1(), both.getT2(), now(), numbers))
					.onErrorResume(error -> {
						// one failed build must not end the overview: the next change builds it again
						LOG.warn("Online overview not built: {}", error.getMessage(), error);
						return Mono.empty();
					}), 1)
				.doOnNext(states::tryEmitNext);
		});
	}

	private WebPresence.Now now() {
		return web == null ? WebPresence.Now.NOBODY : web.now(Instant.now());
	}

	/** The overview as it is now, once it was built the first time. */
	Mono<State> latest() {
		return states.asFlux().next();
	}

	/** Every state of the overview from the latest on; a slow viewer gets the newest only. */
	Flux<State> updates() {
		return states.asFlux().onBackpressureLatest();
	}

	/** Takes a game event; whether it changed what the overview shows. */
	private Mono<GameEvent> applied(GameEvent event) {
		return Mono.fromCallable(() -> apply(event))
			.filter(Boolean::booleanValue)
			.map(changed -> event)
			.onErrorResume(error -> {
				LOG.warn("Online overview skipped an event of game {}: {}", event.gameId(), error.getMessage(), error);
				return Mono.empty();
			});
	}

	boolean apply(GameEvent event) {
		if (event instanceof GameEvent.GameStarted started) {
			running.put(started.gameId(), new RunningGame(started.header()));
			return true;
		}
		if (event instanceof GameEvent.GameEnded || event instanceof GameEvent.GameInterrupted) {
			return running.remove(event.gameId()) != null;
		}
		RunningGame game = running.get(event.gameId());
		return game != null && game.apply(event);
	}

	/** The state of the overview from the lobby, the tournaments and the web presence at this moment. */
	State build(Lobby lobby, Presence presence, WebPresence.Now now, Map<String, Integer> numbers) {
		Instant at = Instant.now();
		List<GameSnapshot> snapshots = running.values().stream().map(game -> game.snapshot(at)).toList();
		State state = new State(at, lobby, presence, snapshots, now, Map.of());
		return new State(at, lobby, presence, snapshots, now, number(state, numbers));
	}

	/**
	 * Gives each user with a connected or away client a number for guests (F43): new users in the order their first
	 * client connected, the smallest free number each; a user keeps theirs while a client of theirs is there.
	 */
	private static Map<String, Integer> number(State state, Map<String, Integer> numbers) {
		Map<String, Instant> users = new HashMap<>();
		for (String client : state.lobby().clients()) {
			Instant since = state.lobby().info(client).map(Lobby.ClientInfo::connectedAt).orElse(Instant.EPOCH);
			users.merge(userOf(client), since, (one, other) -> one.isBefore(other) ? one : other);
		}
		state.presence().absences().forEach(absence -> users.putIfAbsent(userOf(absence.client()), Instant.MAX));
		numbers.keySet().removeIf(user -> !users.containsKey(user));
		users.entrySet()
			.stream()
			.filter(user -> !numbers.containsKey(user.getKey()))
			.sorted(Map.Entry.<String, Instant>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
			.forEach(user -> {
				int free = 1;
				while (numbers.containsValue(free)) {
					free++;
				}
				numbers.put(user.getKey(), free);
			});
		return Map.copyOf(numbers);
	}

	/** The user part of {@code user/client}; the whole name for a client without one. */
	static String userOf(String client) {
		String user = Account.userOf(client);
		return user == null ? client : user;
	}

	/**
	 * The overview as a viewer may see it.
	 *
	 * @param viewer the viewer, {@code null} for a guest
	 * @param visible the tournaments the viewer may see
	 */
	static OnlineView view(State state, Account viewer, Set<UUID> visible) {
		boolean guest = viewer == null;
		boolean admin = viewer != null && viewer.admin();
		Predicate<UUID> sees = tournament -> tournament == null ? admin : visible.contains(tournament);
		Lobby lobby = state.lobby();
		Presence presence = state.presence();
		Names names = new Names(state, guest);
		// clients by user, connected and away
		Map<String, Map<String, ClientBuilder>> users = new TreeMap<>();
		for (String client : lobby.clients()) {
			Lobby.ClientInfo info = lobby.info(client).orElse(new Lobby.ClientInfo(null, null, null));
			ClientBuilder builder = new ClientBuilder(client, info.connectedAt(), null);
			if (admin) {
				builder.software = info.software();
				builder.protocol = info.protocol();
				builder.limits = presence.limits().containsKey(client) ? presence.limits().get(client)
						: lobby.limits(client).orElse(null);
				builder.lowering = presence.lowerings().get(client);
				builder.used = presence.used().getOrDefault(client, new Footprint(0, 0));
				builder.reserved = presence.reservations()
					.stream()
					.filter(reservation -> reservation.client().equals(client))
					.map(Presence.Reservation::footprint)
					.reduce(new Footprint(0, 0), Footprint::plus);
			}
			for (Player player : lobby.players(client)) {
				builder.engines.add(engine(state, player.engine().name(), player.shownName(),
						admin ? player.engine().footprint() : null, client, sees, names, admin));
			}
			users.computeIfAbsent(userOf(client), user -> new TreeMap<>()).put(client, builder);
		}
		for (Presence.Absence absence : presence.absences()) {
			Map<String, ClientBuilder> clients = users.computeIfAbsent(userOf(absence.client()), user -> new TreeMap<>());
			ClientBuilder builder = clients.computeIfAbsent(absence.client(),
					client -> new ClientBuilder(client, null, absence.since()));
			if (builder.connectedAt == null && absence.since() != null
					&& (builder.awaySince == null || absence.since().isBefore(builder.awaySince))) {
				builder.awaySince = absence.since();
			}
			OnlineView.Engine away = away(state, absence, sees, names);
			int existing = indexOf(builder.engines, absence.engine());
			if (existing < 0) {
				builder.engines.add(away);
			}
			else if (!"away".equals(builder.engines.get(existing).state())) {
				// an engine its connected client no longer reports
				builder.engines.set(existing, away);
			}
		}
		List<OnlineView.User> nodes = new ArrayList<>();
		Comparator<String> order = guest
				? Comparator.comparing((String user) -> state.numbers().getOrDefault(user, Integer.MAX_VALUE))
				: Comparator.naturalOrder();
		users.keySet().stream().sorted(order).forEach(user -> {
			List<ClientBuilder> clients = new ArrayList<>(users.get(user).values());
			if (guest) {
				// numbered in the order they connected, the away ones last
				clients.sort(Comparator.comparing((ClientBuilder client) -> client.connectedAt == null)
					.thenComparing(client -> Objects.requireNonNullElse(client.connectedAt, Instant.MAX))
					.thenComparing(client -> client.name));
			}
			List<OnlineView.Client> built = new ArrayList<>();
			for (int index = 0; index < clients.size(); index++) {
				ClientBuilder client = clients.get(index);
				String name = guest ? names.user(user) + " / Client " + (index + 1) : client.name;
				built.add(new OnlineView.Client(name, client.connectedAt, client.awaySince, client.software,
						client.protocol, client.limits, client.used, client.reserved, client.lowering, List.copyOf(client.engines)));
			}
			nodes.add(new OnlineView.User(guest ? names.user(user) : user,
					guest ? null : state.web().users().contains(user), List.copyOf(built)));
		});
		if (!guest) {
			state.web()
				.users()
				.stream()
				.filter(user -> !users.containsKey(user))
				.sorted()
				.forEach(user -> nodes.add(new OnlineView.User(user, true, List.of())));
		}
		return new OnlineView(state.at(), lobby.clients().size(), admin ? state.web().guests() : null, List.copyOf(nodes));
	}

	private static int indexOf(List<OnlineView.Engine> engines, String name) {
		for (int index = 0; index < engines.size(); index++) {
			if (engines.get(index).name().equals(name)) {
				return index;
			}
		}
		return -1;
	}

	/** An engine of a connected client with its games, reservations and the tournaments it is entered in. */
	private static OnlineView.Engine engine(State state, String engine, String shownName, Footprint footprint,
			String client, Predicate<UUID> sees, Names names, boolean admin) {
		List<OnlineView.Game> games = state.games()
			.stream()
			.flatMap(game -> game.side(client, engine).map(color -> game(game, color, sees, names)).stream())
			.toList();
		List<OnlineView.Reservation> reservations = state.presence()
			.reservations()
			.stream()
			.filter(reservation -> reservation.client().equals(client) && reservation.engine().equals(engine))
			.map(reservation -> sees.test(reservation.tournament().id())
					? new OnlineView.Reservation(tournament(reservation.tournament()), reservation.waitsFor(), false)
					: new OnlineView.Reservation(null, null, true))
			.toList();
		List<OnlineView.Tournament> entered = state.presence()
			.entered()
			.stream()
			.filter(entry -> entry.client().equals(client) && entry.engine().equals(engine)
					&& sees.test(entry.tournament().id()))
			.map(entry -> tournament(entry.tournament()))
			.toList();
		String engineState = games.stream()
			.map(OnlineView.Game::state)
			.min(Comparator.comparingInt(STATES::indexOf))
			.orElse(reservations.isEmpty() ? "idle" : "reserved");
		return new OnlineView.Engine(engine, shownName, engineState, admin ? footprint : null, games, reservations,
				entered);
	}

	/** An engine whose client a running tournament misses (F12), with the games it plays without it. */
	private static OnlineView.Engine away(State state, Presence.Absence absence, Predicate<UUID> sees, Names names) {
		boolean visible = sees.test(absence.tournament().id());
		List<OnlineView.Game> games = state.games()
			.stream()
			.filter(game -> absence.games().contains(game.header().id()))
			.flatMap(game -> game.side(absence.client(), absence.engine())
				.map(color -> game(game, color, sees, names))
				.map(each -> new OnlineView.Game(each.id(), "away", each.opponent(), each.clockMs(), each.clockRunning(),
						each.tournament(), each.hidden(), each.heldSince()))
				.stream())
			.toList();
		List<OnlineView.Reservation> reservations = List.of(visible
				? new OnlineView.Reservation(tournament(absence.tournament()), null, false)
				: new OnlineView.Reservation(null, null, true));
		return new OnlineView.Engine(absence.engine(), absence.shownName(), "away", null, games, reservations, List.of());
	}

	private static OnlineView.Game game(GameSnapshot game, Color color, Predicate<UUID> sees, Names names) {
		GameHeader header = game.header();
		if (!sees.test(header.tournamentId())) {
			return new OnlineView.Game(null, game.state(color), null, null, false, null, true, game.heldSince());
		}
		Competitor opponent = color == Color.WHITE ? header.black() : header.white();
		OnlineView.Tournament tournament = header.tournamentId() == null ? null
				: new OnlineView.Tournament(header.tournamentId(), header.event());
		return new OnlineView.Game(header.id(), game.state(color), shown(opponent) + " (" + names.client(opponent.client()) + ")",
				game.clockMs(color), game.clockRunning(color), tournament, false, game.heldSince());
	}

	private static String shown(Competitor competitor) {
		if (competitor.displayName() != null && !competitor.displayName().isBlank()) {
			return competitor.displayName();
		}
		return competitor.idName() != null && !competitor.idName().isBlank() ? competitor.idName() : competitor.engine();
	}

	private static OnlineView.Tournament tournament(Presence.Named named) {
		return new OnlineView.Tournament(named.id(), named.name());
	}

	/** A client of the tree while it is built. */
	private static final class ClientBuilder {

		private final String name;

		private final Instant connectedAt;

		private Instant awaySince;

		private String software;

		private String protocol;

		private ch.fahsel.bestnode.protocol.Limits limits;

		private ch.fahsel.bestnode.protocol.Lowering lowering;

		private Footprint used;

		private Footprint reserved;

		private final List<OnlineView.Engine> engines = new ArrayList<>();

		ClientBuilder(String name, Instant connectedAt, Instant awaySince) {
			this.name = name;
			this.connectedAt = connectedAt;
			this.awaySince = awaySince;
		}
	}

	/** Names as the viewer sees them: guests see users and clients numbered. */
	private static final class Names {

		private final State state;

		private final boolean guest;

		/** The clients' numbers per user, in the order they connected, away ones last. */
		private final Map<String, Integer> clientNumbers = new HashMap<>();

		Names(State state, boolean guest) {
			this.state = state;
			this.guest = guest;
			if (guest) {
				Map<String, List<String>> byUser = new HashMap<>();
				state.lobby()
					.clients()
					.stream()
					.sorted(Comparator.comparing((String client) -> state.lobby()
						.info(client)
						.map(Lobby.ClientInfo::connectedAt)
						.orElse(Instant.MAX)).thenComparing(client -> client))
					.forEach(client -> byUser.computeIfAbsent(userOf(client), user -> new ArrayList<>()).add(client));
				state.presence()
					.absences()
					.stream()
					.map(Presence.Absence::client)
					.filter(client -> !state.lobby().connected(client))
					.distinct()
					.sorted()
					.forEach(client -> byUser.computeIfAbsent(userOf(client), user -> new ArrayList<>()).add(client));
				byUser.values().forEach(clients -> {
					for (int index = 0; index < clients.size(); index++) {
						clientNumbers.put(clients.get(index), index + 1);
					}
				});
			}
		}

		String user(String user) {
			Integer number = state.numbers().get(user);
			return number == null ? "User ?" : "User " + number;
		}

		/** A client as the viewer sees it: {@code user/client}, or {@code User 2 / Client 1} for guests. */
		String client(String client) {
			if (!guest) {
				return client;
			}
			Integer number = clientNumbers.get(client);
			return user(userOf(client)) + (number == null ? "" : " / Client " + number);
		}
	}

	/**
	 * The overview's state at one moment, before it is cut to a viewer.
	 *
	 * @param numbers each user's number for guests
	 */
	record State(Instant at, Lobby lobby, Presence presence, List<GameSnapshot> games, WebPresence.Now web,
			Map<String, Integer> numbers) {
	}

	/**
	 * A running game at one moment.
	 *
	 * @param playing whether its clocks have started: it is past {@code ready}
	 * @param running the side whose clock runs, or {@code null}
	 */
	record GameSnapshot(GameHeader header, boolean playing, Instant heldSince, Color running, long whiteMs,
			long blackMs) {

		/** The side the engine plays in this game, if it plays in it. */
		Optional<Color> side(String client, String engine) {
			if (header.white().client().equals(client) && header.white().engine().equals(engine)) {
				return Optional.of(Color.WHITE);
			}
			if (header.black().client().equals(client) && header.black().engine().equals(engine)) {
				return Optional.of(Color.BLACK);
			}
			return Optional.empty();
		}

		String state(Color color) {
			if (heldSince != null) {
				return "held";
			}
			if (!playing) {
				return "starting";
			}
			return running == color ? "on-move" : "playing";
		}

		long clockMs(Color color) {
			return color == Color.WHITE ? whiteMs : blackMs;
		}

		boolean clockRunning(Color color) {
			return playing && heldSince == null && running == color;
		}
	}

	/** A running game as the game events tell it. */
	private static final class RunningGame {

		private final GameHeader header;

		private boolean playing;

		private Instant heldSince;

		private Color toMove;

		private long whiteMs;

		private long blackMs;

		private Instant clocksAt = Instant.now();

		RunningGame(GameHeader header) {
			this.header = header;
			this.toMove = LiveGame.sideToMove(header.startFen());
			this.whiteMs = header.startMs(Color.WHITE);
			this.blackMs = header.startMs(Color.BLACK);
			this.playing = header.playStartedAt() != null;
		}

		/** Takes an event of this game; whether it changed its state. */
		synchronized boolean apply(GameEvent event) {
			switch (event) {
				case GameEvent.PlayStarted started -> {
					playing = true;
					clocksAt = started.at();
					return true;
				}
				case GameEvent.MoveMade made -> {
					playing = true;
					toMove = made.color().opponent();
					whiteMs = made.whiteMs();
					blackMs = made.blackMs();
					clocksAt = Instant.now();
					return true;
				}
				case GameEvent.GameHeld gameHeld -> {
					stopClock(Instant.now());
					heldSince = gameHeld.since();
					return true;
				}
				case GameEvent.GameResumed resumed -> {
					heldSince = null;
					clocksAt = Instant.now();
					return true;
				}
				default -> {
					return false;
				}
			}
		}

		private void stopClock(Instant now) {
			if (playing && heldSince == null) {
				long elapsed = Math.max(0, Duration.between(clocksAt, now).toMillis());
				if (toMove == Color.WHITE) {
					whiteMs = Math.max(0, whiteMs - elapsed);
				}
				else {
					blackMs = Math.max(0, blackMs - elapsed);
				}
			}
			clocksAt = now;
		}

		synchronized GameSnapshot snapshot(Instant now) {
			long elapsed = playing && heldSince == null ? Math.max(0, Duration.between(clocksAt, now).toMillis()) : 0;
			long white = toMove == Color.WHITE ? Math.max(0, whiteMs - elapsed) : whiteMs;
			long black = toMove == Color.BLACK ? Math.max(0, blackMs - elapsed) : blackMs;
			return new GameSnapshot(header, playing, heldSince, playing && heldSince == null ? toMove : null, white,
					black);
		}
	}
}
