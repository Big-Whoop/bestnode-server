package ch.fahsel.bestnode.server.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Footprint;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.Lowering;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.game.Competitor;
import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameHeader;
import ch.fahsel.bestnode.server.game.GamePause;
import ch.fahsel.bestnode.server.game.Lobby;
import ch.fahsel.bestnode.server.game.PlayedMove;
import ch.fahsel.bestnode.server.game.Player;
import ch.fahsel.bestnode.server.game.Seat;
import ch.fahsel.bestnode.server.tournament.Presence;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/** The online overview's tree, states and what each viewer sees (F43). */
class OnlineTests {

	private static final Account ADMIN = new Account(UUID.randomUUID(), "root", "root@example.org", true);

	private static final Account CAROL = new Account(UUID.randomUUID(), "carol", "carol@example.org", false);

	private static final Footprint ONE = new Footprint(4, 2048);

	private static final UUID CUP = UUID.randomUUID();

	private static final UUID SECRET = UUID.randomUUID();

	private final Online online = new Online(null, null, null, null, null,
			new OnlineProperties(Duration.ofSeconds(1), Duration.ofMinutes(5), Duration.ofSeconds(30)));

	private final Map<String, Integer> numbers = new LinkedHashMap<>();

	private final FakeLobby lobby = new FakeLobby();

	@Test
	void anEngineWithoutGameOrReservationIsIdleAndUsersAreATreeOfClientsAndEngines() {
		lobby.connect("peter/ryzen", Instant.parse("2026-12-16T07:00:00Z"), "stockfish", "berserk");
		lobby.connect("peter/laptop", Instant.parse("2026-12-16T09:00:00Z"), "koivisto");
		lobby.connect("bob/box", Instant.parse("2026-12-16T08:00:00Z"), "integral");

		OnlineView view = view(Presence.NONE, ADMIN, Set.of());

		assertThat(view.clients()).isEqualTo(3);
		assertThat(view.users()).extracting(OnlineView.User::username).containsExactly("bob", "peter");
		OnlineView.User peter = view.users().get(1);
		assertThat(peter.clients()).extracting(OnlineView.Client::name).containsExactly("peter/laptop", "peter/ryzen");
		assertThat(peter.clients().get(1).engines()).extracting(OnlineView.Engine::name, OnlineView.Engine::state)
			.containsExactly(tuple("stockfish", "idle"), tuple("berserk", "idle"));
		assertThat(peter.clients().get(1).software()).isEqualTo("bestnode-client 0.9.4");
		assertThat(peter.clients().get(1).protocol()).isEqualTo("0.16");
		assertThat(peter.clients().get(1).limits()).isEqualTo(new Limits(32, 32_768, 50));
	}

	@Test
	void theEngineWhoseClockRunsIsOnMoveItsOpponentPlayingAndTheySwapWithEveryMove() {
		lobby.connect("peter/ryzen", Instant.now(), "stockfish");
		lobby.connect("bob/box", Instant.now(), "integral");
		UUID game = UUID.randomUUID();
		online.apply(new GameEvent.GameStarted(game, header(game, CUP, "peter/ryzen", "stockfish", "bob/box", "integral"), 0));

		assertThat(states(Set.of(CUP))).containsEntry("stockfish", "starting").containsEntry("integral", "starting");

		online.apply(new GameEvent.PlayStarted(game, Instant.now()));
		assertThat(states(Set.of(CUP))).containsEntry("stockfish", "on-move").containsEntry("integral", "playing");

		online.apply(new GameEvent.MoveMade(game, 1, Color.WHITE, new PlayedMove("e2e4", "e4", 59_000, 1_000, 0, null),
				"rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1", 59_000, 60_000));
		assertThat(states(Set.of(CUP))).containsEntry("stockfish", "playing").containsEntry("integral", "on-move");

		Instant held = Instant.parse("2026-12-16T09:30:00Z");
		online.apply(new GameEvent.GameHeld(game, held));
		assertThat(states(Set.of(CUP))).containsEntry("stockfish", "held").containsEntry("integral", "held");
		assertThat(engine(view(Presence.NONE, ADMIN, Set.of(CUP)), "peter/ryzen", "stockfish").games()).singleElement()
			.satisfies(each -> assertThat(each.heldSince()).isEqualTo(held));
		online.apply(new GameEvent.GameResumed(game, new GamePause(1, held, Instant.now())));
		assertThat(states(Set.of(CUP))).containsEntry("integral", "on-move");
		online.apply(new GameEvent.GameHeld(game, held));

		online.apply(new GameEvent.GameEnded(game, null, null, "done", 1, 1));
		assertThat(states(Set.of(CUP))).containsEntry("stockfish", "idle").containsEntry("integral", "idle");
	}

	@Test
	void anEngineWithTwoGamesIsOnMoveWhenItIsToMoveInOne() {
		lobby.connect("peter/ryzen", Instant.now(), "stockfish");
		lobby.connect("bob/box", Instant.now(), "integral", "obsidian");
		UUID first = UUID.randomUUID();
		UUID second = UUID.randomUUID();
		online.apply(new GameEvent.GameStarted(first, header(first, CUP, "peter/ryzen", "stockfish", "bob/box", "integral"), 0));
		online.apply(new GameEvent.GameStarted(second, header(second, CUP, "bob/box", "obsidian", "peter/ryzen", "stockfish"), 0));
		online.apply(new GameEvent.PlayStarted(first, Instant.now()));
		online.apply(new GameEvent.PlayStarted(second, Instant.now()));

		OnlineView.Engine stockfish = engine(view(Presence.NONE, ADMIN, Set.of(CUP)), "peter/ryzen", "stockfish");

		assertThat(stockfish.state()).isEqualTo("on-move");
		assertThat(stockfish.games()).extracting(OnlineView.Game::state).containsExactlyInAnyOrder("on-move", "playing");
		assertThat(stockfish.games()).filteredOn(OnlineView.Game::clockRunning).singleElement()
			.satisfies(game -> assertThat(game.opponent()).isEqualTo("integral 1 (bob/box)"));
	}

	@Test
	void anEntryWithoutAGameInARunningTournamentIsReservedAndCountsOnItsClient() {
		lobby.connect("peter/ryzen", Instant.now(), "berserk");
		var presence = new Presence(List.of(new Presence.Reservation(new Presence.Named(CUP, "Blitz Cup"), "peter/ryzen",
				"berserk", ONE, "next-round")), List.of(), List.of(), Map.of("peter/ryzen", new Footprint(8, 4096)));

		OnlineView view = view(presence, ADMIN, Set.of(CUP));

		OnlineView.Engine berserk = engine(view, "peter/ryzen", "berserk");
		assertThat(berserk.state()).isEqualTo("reserved");
		assertThat(berserk.reservations()).singleElement()
			.satisfies(reservation -> assertThat(reservation.waitsFor()).isEqualTo("next-round"));
		OnlineView.Client client = view.users().getFirst().clients().getFirst();
		assertThat(client.reserved()).isEqualTo(ONE);
		assertThat(client.used()).isEqualTo(new Footprint(8, 4096));
	}

	@Test
	void adminsSeeTheLimitsInForceAndAPendingLowering() {
		lobby.connect("peter/ryzen", Instant.now(), "berserk");
		var inForce = new Limits(12, 16384, 50);
		var lowering = new Lowering(new Limits(8, 8192, 50), Lowering.When.AFTER_TOURNAMENTS,
				List.of(new Lowering.Tournament(CUP, "Blitz Cup")));
		var presence = new Presence(List.of(), List.of(), List.of(), Map.of(), Map.of("peter/ryzen", inForce),
				Map.of("peter/ryzen", lowering));

		OnlineView.Client client = view(presence, ADMIN, Set.of(CUP)).users().getFirst().clients().getFirst();

		assertThat(client.limits()).isEqualTo(inForce);
		assertThat(client.lowering()).isEqualTo(lowering);
		assertThat(view(presence, CAROL, Set.of(CUP)).users()
			.stream()
			.flatMap(user -> user.clients().stream())
			.map(OnlineView.Client::lowering)).containsOnlyNulls();
	}

	@Test
	void anAwayEntryStaysInTheTreeUnderItsUserWithItsTournament() {
		lobby.connect("peter/ryzen", Instant.now(), "stockfish");
		Instant since = Instant.parse("2026-12-16T09:12:00Z");
		var presence = new Presence(List.of(), List.of(new Presence.Absence(new Presence.Named(CUP, "Blitz Cup"),
				"carol/laptop", "berserk", "Berserk 13", since, List.of())), List.of(), Map.of());

		OnlineView view = view(presence, CAROL, Set.of(CUP));

		OnlineView.User carol = view.users().stream().filter(user -> user.username().equals("carol")).findFirst().orElseThrow();
		assertThat(carol.clients()).singleElement().satisfies(client -> {
			assertThat(client.connectedAt()).isNull();
			assertThat(client.awaySince()).isEqualTo(since);
			assertThat(client.engines()).singleElement().satisfies(engine -> {
				assertThat(engine.state()).isEqualTo("away");
				assertThat(engine.displayName()).isEqualTo("Berserk 13");
				assertThat(engine.reservations()).singleElement()
					.satisfies(reservation -> assertThat(reservation.tournament().name()).isEqualTo("Blitz Cup"));
			});
		});
		assertThat(view.clients()).as("connected clients only").isEqualTo(1);
	}

	@Test
	void guestsSeeUsersAndClientsNumberedAndNoUsernameAnywhere() {
		lobby.connect("peter/ryzen", Instant.parse("2026-12-16T07:00:00Z"), "stockfish");
		lobby.connect("peter/laptop", Instant.parse("2026-12-16T09:00:00Z"), "koivisto");
		lobby.connect("bob/box", Instant.parse("2026-12-16T08:00:00Z"), "integral");
		UUID game = UUID.randomUUID();
		online.apply(new GameEvent.GameStarted(game, header(game, CUP, "peter/ryzen", "stockfish", "bob/box", "integral"), 0));

		OnlineView view = view(Presence.NONE, null, Set.of(CUP));

		assertThat(view.users()).extracting(OnlineView.User::username).containsExactly("User 1", "User 2");
		assertThat(view.users().getFirst().clients()).extracting(OnlineView.Client::name)
			.containsExactly("User 1 / Client 1", "User 1 / Client 2");
		assertThat(engine(view, "User 1 / Client 1", "stockfish").games()).singleElement()
			.satisfies(each -> assertThat(each.opponent()).isEqualTo("integral 1 (User 2 / Client 1)"));
		assertThat(view.guests()).isNull();
		assertThat(view.users()).allSatisfy(user -> {
			assertThat(user.onSite()).isNull();
			assertThat(user.clients()).allSatisfy(client -> {
				assertThat(client.software()).isNull();
				assertThat(client.limits()).isNull();
				assertThat(client.engines()).allSatisfy(engine -> assertThat(engine.footprint()).isNull());
			});
		});
		assertThat(view.toString()).doesNotContain("peter").doesNotContain("bob");
	}

	@Test
	void aUserKeepsTheirNumberWhileAClientOfTheirsIsConnected() {
		lobby.connect("peter/ryzen", Instant.parse("2026-12-16T07:00:00Z"), "stockfish");
		lobby.connect("bob/box", Instant.parse("2026-12-16T08:00:00Z"), "integral");
		assertThat(view(Presence.NONE, null, Set.of()).users()).extracting(OnlineView.User::username)
			.containsExactly("User 1", "User 2");

		lobby.disconnect("peter/ryzen");
		lobby.connect("alice/pc", Instant.parse("2026-12-16T09:00:00Z"), "caissa");

		OnlineView view = view(Presence.NONE, null, Set.of());
		assertThat(view.users()).extracting(OnlineView.User::username).containsExactly("User 1", "User 2");
		assertThat(numbers).containsEntry("bob", 2).containsEntry("alice", 1);
	}

	@Test
	void aSignedInUserSeesNamesButNoClientDetails() {
		lobby.connect("peter/ryzen", Instant.now(), "stockfish");

		OnlineView view = view(Presence.NONE, CAROL, Set.of());

		OnlineView.Client client = view.users().getFirst().clients().getFirst();
		assertThat(client.name()).isEqualTo("peter/ryzen");
		assertThat(client.software()).isNull();
		assertThat(client.protocol()).isNull();
		assertThat(client.limits()).isNull();
		assertThat(client.used()).isNull();
		assertThat(client.engines().getFirst().footprint()).isNull();
		assertThat(view.users().getFirst().onSite()).isFalse();
		assertThat(view.guests()).isNull();
	}

	@Test
	void aGameInATournamentTheViewerMayNotSeeShowsOnlyItsState() {
		lobby.connect("peter/ryzen", Instant.now(), "stockfish");
		lobby.connect("bob/box", Instant.now(), "integral");
		UUID game = UUID.randomUUID();
		online.apply(new GameEvent.GameStarted(game, header(game, SECRET, "peter/ryzen", "stockfish", "bob/box", "integral"), 0));
		online.apply(new GameEvent.PlayStarted(game, Instant.now()));

		OnlineView.Engine stockfish = engine(view(Presence.NONE, CAROL, Set.of(CUP)), "peter/ryzen", "stockfish");

		assertThat(stockfish.state()).isEqualTo("on-move");
		assertThat(stockfish.games()).singleElement().satisfies(each -> {
			assertThat(each.hidden()).isTrue();
			assertThat(each.id()).isNull();
			assertThat(each.opponent()).isNull();
			assertThat(each.tournament()).isNull();
		});
	}

	@Test
	void signedInViewersSeeWhoHasTheSiteOpenAndAdminsTheGuests() {
		lobby.connect("peter/ryzen", Instant.now(), "stockfish");
		var web = new WebPresence.Now(Set.of("peter", "erin"), 3);

		OnlineView admin = Online.view(online.build(lobby, Presence.NONE, web, numbers), ADMIN, Set.of());
		OnlineView guest = Online.view(online.build(lobby, Presence.NONE, web, numbers), null, Set.of());

		assertThat(admin.users()).extracting(OnlineView.User::username, OnlineView.User::onSite)
			.containsExactly(tuple("peter", true), tuple("erin", true));
		assertThat(admin.guests()).isEqualTo(3);
		assertThat(guest.users()).extracting(OnlineView.User::username).containsExactly("User 1");
	}

	@Test
	void manyChangesBuildTheOverviewAtMostOncePerIntervalAndASlowViewerGetsTheNewest() {
		lobby.connect("peter/ryzen", Instant.now(), "stockfish");
		AtomicInteger built = new AtomicInteger();
		Supplier<Mono<Presence>> presence = () -> Mono.fromSupplier(() -> {
			built.incrementAndGet();
			return Presence.NONE;
		});

		// a thousand moves within three seconds, a change every three milliseconds
		StepVerifier.withVirtualTime(() -> online.follow(Flux.just(lobby), Flux.interval(Duration.ofMillis(3)).take(1000),
				presence))
			.thenAwait(Duration.ofSeconds(4))
			.expectNextCount(4)
			.verifyComplete();
		assertThat(built).hasValueLessThanOrEqualTo(4);

		// a viewer that takes one state and then reads no more holds nothing back: the builds go on, and when it
		// reads again it gets the newest state
		FakeLobby later = new FakeLobby();
		later.connect("bob/box", Instant.now(), "integral");
		StepVerifier.create(online.updates(), 1)
			.expectNextMatches(state -> state.lobby() == lobby)
			.then(() -> online.follow(Flux.just(later), Flux.range(0, 100), presence).blockLast(Duration.ofSeconds(5)))
			.thenRequest(1)
			.expectNextMatches(state -> state.lobby() == later)
			.thenCancel()
			.verify(Duration.ofSeconds(10));
	}

	private OnlineView view(Presence presence, Account viewer, Set<UUID> visible) {
		return Online.view(online.build(lobby, presence, WebPresence.Now.NOBODY, numbers), viewer, visible);
	}

	private Map<String, String> states(Set<UUID> visible) {
		Map<String, String> states = new HashMap<>();
		view(Presence.NONE, ADMIN, visible).users()
			.forEach(user -> user.clients()
				.forEach(client -> client.engines().forEach(engine -> states.put(engine.name(), engine.state()))));
		return states;
	}

	private static OnlineView.Engine engine(OnlineView view, String client, String engine) {
		return view.users()
			.stream()
			.flatMap(user -> user.clients().stream())
			.filter(each -> each.name().equals(client))
			.flatMap(each -> each.engines().stream())
			.filter(each -> each.name().equals(engine))
			.findFirst()
			.orElseThrow();
	}

	private static GameHeader header(UUID id, UUID tournament, String whiteClient, String white, String blackClient,
			String black) {
		return new GameHeader(id, tournament, "Blitz Cup", "1.1.1", new Competitor(whiteClient, white, white + " 1"),
				new Competitor(blackClient, black, black + " 1"), Notation.START_FEN, new TimeControl(60_000, 1_000),
				Instant.now(), null, null, null, Variant.STANDARD, null, null);
	}

	/** A lobby whose clients connect with a program, a protocol and limits, and engines with one footprint. */
	private static final class FakeLobby implements Lobby {

		private final Map<String, List<Player>> players = new LinkedHashMap<>();

		private final Map<String, Instant> connectedAt = new HashMap<>();

		void connect(String client, Instant at, String... engines) {
			players.put(client, java.util.Arrays.stream(engines)
				.map(engine -> (Player) new FakePlayer(client,
						new EngineDescription(engine, engine + " 1", "tests", List.of()).withFootprint(ONE)))
				.toList());
			connectedAt.put(client, at);
		}

		void disconnect(String client) {
			players.remove(client);
			connectedAt.remove(client);
		}

		@Override
		public Set<String> clients() {
			return Set.copyOf(players.keySet());
		}

		@Override
		public List<Player> players(String client) {
			return players.getOrDefault(client, List.of());
		}

		@Override
		public Optional<Limits> limits(String client) {
			return players.containsKey(client) ? Optional.of(new Limits(32, 32_768, 50)) : Optional.empty();
		}

		@Override
		public Optional<ClientInfo> info(String client) {
			return Optional.ofNullable(connectedAt.get(client))
				.map(at -> new ClientInfo(at, "bestnode-client 0.9.4", "0.16"));
		}
	}

	private record FakePlayer(String client, EngineDescription engine) implements Player {

		@Override
		public Seat seat(UUID gameId, Color color) {
			throw new UnsupportedOperationException("the overview never seats");
		}
	}
}
