package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Chess960;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** Chess960 tournaments (F14): settings, positions by round, their secrecy and the capability check. */
class Chess960TournamentsTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-13T10:00:00Z");

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	@Test
	void validatesTheVariantSettings() {
		assertRefused(create(settings(Variant.STANDARD, List.of(12), null)), "chess960Positions");
		assertRefused(create(settings(Variant.CHESS960, List.of(960), null)), "chess960Positions");
		assertRefused(create(settings(Variant.CHESS960, List.of(-1), null)), "chess960Positions");
		assertRefused(create(settings(Variant.CHESS960, List.of(12), List.of(Chess960.startFen(12)))), "startFens");
		// a castling right that names no rook
		assertRefused(create(settings(Variant.CHESS960, null, List.of("4k3/8/8/8/8/8/8/4K2R w A - 0 1"))),
				"startFens");
		// file letters are Chess960 only
		assertRefused(create(settings(Variant.STANDARD, null, List.of("4k3/8/8/8/8/8/8/R3K2R w HA - 0 1"))),
				"startFens");

		assertThat(view(create(settings(null, null, null))).settings().variant()).isEqualTo(Variant.STANDARD);
		TournamentView chess960 = view(create(settings(Variant.CHESS960, List.of(12, 345), null)));
		assertThat(chess960.settings().variant()).isEqualTo(Variant.CHESS960);
		assertThat(chess960.settings().chess960Positions()).containsExactly(12, 345);
		assertThat(view(create(settings(Variant.CHESS960, null, List.of("4k3/8/8/8/8/8/8/1R2K2R w B - 0 1")))))
			.isNotNull();
	}

	@Test
	void drawsDifferentPositionsWithoutTheStandardOneAndKeepsThemSecretUntilTheirRoundStarts() {
		lobby(chess960Clients("a", "b", "c", "d", "e", "f", "g", "h"));
		UUID id = view(create(new TournamentSettings("Fischer", Format.DOUBLE_ROUND_ROBIN, null, null, null, null, null,
				null, 64, null, RoundMode.ROUND_BY_ROUND, Variant.CHESS960, null))).id();
		for (String client : List.of("a", "b", "c", "d", "e", "f", "g", "h")) {
			assertThat(tournaments.enter(id, YOLO, null, client, "engine", T0).failure()).isNull();
		}

		Effects started = tournaments.start(id, YOLO, T0);

		assertThat(started.failure()).isNull();
		Map<Integer, Set<String>> fensByRound = stored(started).stream()
			.collect(Collectors.groupingBy(Pairing::round, Collectors.mapping(Pairing::startFen, Collectors.toSet())));
		assertThat(fensByRound).hasSize(7);
		assertThat(fensByRound.values()).allSatisfy(fens -> assertThat(fens).hasSize(1));
		Set<Integer> numbers = fensByRound.values()
			.stream()
			.map(fens -> Chess960.number(fens.iterator().next()).orElseThrow())
			.collect(Collectors.toSet());
		assertThat(numbers).hasSize(7).doesNotContain(Chess960.STANDARD);

		TournamentView shown = (TournamentView) tournaments.view(id).reply();
		assertThat(shown.games()).filteredOn(pairing -> pairing.round() == 1)
			.allSatisfy(pairing -> assertThat(pairing.startFen()).isNotNull());
		assertThat(shown.games()).filteredOn(pairing -> pairing.round() > 1)
			.allSatisfy(pairing -> assertThat(pairing.startFen()).isNull());

		// once the tournament is over, every position is shown, also of rounds never played
		assertThat(tournaments.cancel(id, YOLO, T0).failure()).isNull();
		TournamentView over = (TournamentView) tournaments.view(id).reply();
		assertThat(over.games()).allSatisfy(pairing -> assertThat(pairing.startFen()).isNotNull());
	}

	@Test
	void playsTheGivenPositionsInTurnWithBothColoursPerPairing() {
		lobby(chess960Clients("a", "b", "c", "d"));
		UUID id = view(create(new TournamentSettings("Given", Format.DOUBLE_ROUND_ROBIN, null, null, null, null, null,
				null, 64, null, RoundMode.AVAILABLE_OPPONENTS, Variant.CHESS960, List.of(12, 345)))).id();
		for (String client : List.of("a", "b", "c", "d")) {
			assertThat(tournaments.enter(id, YOLO, null, client, "engine", T0).failure()).isNull();
		}

		Effects started = tournaments.start(id, YOLO, T0);

		assertThat(started.failure()).isNull();
		List<Pairing> pairings = stored(started);
		assertThat(pairings).filteredOn(pairing -> pairing.round() == 1)
			.allSatisfy(pairing -> assertThat(pairing.startFen()).isEqualTo(Chess960.startFen(12)));
		assertThat(pairings).filteredOn(pairing -> pairing.round() == 2)
			.allSatisfy(pairing -> assertThat(pairing.startFen()).isEqualTo(Chess960.startFen(345)));
		assertThat(pairings).filteredOn(pairing -> pairing.round() == 3)
			.allSatisfy(pairing -> assertThat(pairing.startFen()).isEqualTo(Chess960.startFen(12)));
		// the two games of a pairing: same position, colours swapped
		assertThat(pairings).filteredOn(pairing -> pairing.round() == 1 && pairing.board() == 1)
			.extracting(Pairing::white, Pairing::black)
			.satisfies(games -> assertThat(games.get(0).toList()).isEqualTo(games.get(1).toList().reversed()));
		// every game is a Chess960 game, and the positions are not secret
		assertThat(started.launches).isNotEmpty()
			.allSatisfy(launch -> assertThat(launch.setup().variant()).isEqualTo(Variant.CHESS960));
		assertThat(((TournamentView) tournaments.view(id).reply()).games())
			.allSatisfy(pairing -> assertThat(pairing.startFen()).isNotNull());
	}

	@Test
	void entersOnlyEnginesWithUciChess960OnClientsThatKnowVariants() {
		lobby(clients.connect("plain").connect("new", Fakes.chess960Engine("new 1"))
			.connectOld("old", Fakes.chess960Engine("old 1")));
		UUID id = view(create(settings(Variant.CHESS960, null, null))).id();

		assertThat(tournaments.enter(id, YOLO, null, "plain", "engine", T0).failure().reason())
			.contains("no UCI_Chess960 option");
		assertThat(tournaments.enter(id, YOLO, null, "old", "engine", T0).failure().reason())
			.contains("too old for Chess960");
		assertThat(tournaments.enter(id, YOLO, null, "new", "engine", T0).failure()).isNull();
		@SuppressWarnings("unchecked")
		List<ClientView> known = (List<ClientView>) tournaments.clients(YOLO).reply();
		assertThat(known).extracting(client -> client.engines().getFirst().chess960())
			.containsExactly(true, false, false);
	}

	@Test
	void settingsStoredBeforeF14AreStandardAndTheVariantIsCopiedByAClone() {
		var stored = new TournamentSettings("old", Format.ROUND_ROBIN, 60_000L, 1_000L, 1, false, null, null, 64,
				List.of(), null, null, null);
		assertThat(stored.variant()).isEqualTo(Variant.STANDARD);
		assertThat(stored.chess960Positions()).isEmpty();
		var chess960 = settings(Variant.CHESS960, List.of(7), null).withDefaults(PROPERTIES);
		assertThat(chess960.withSlots(List.of(), 3).variant()).isEqualTo(Variant.CHESS960);
		assertThat(chess960.withSlots(List.of(), 3).chess960Positions()).containsExactly(7);
	}

	@Test
	void theVariantCanBeChangedOnlyBeforeTheStart() {
		lobby(chess960Clients("a", "b"));
		UUID id = view(create(settings(null, null, null))).id();

		assertThat(view(tournaments.update(id, settings(Variant.CHESS960, null, null), YOLO, T0)).settings().variant())
			.isEqualTo(Variant.CHESS960);
		tournaments.enter(id, YOLO, null, "a", "engine", T0);
		tournaments.enter(id, YOLO, null, "b", "engine", T0);
		tournaments.start(id, YOLO, T0);
		assertThat(tournaments.update(id, settings(Variant.STANDARD, null, null), YOLO, T0).failure().status())
			.isEqualTo(409);
	}

	@Test
	void aStandardTournamentPlaysStandardGames() {
		lobby(clients.connect("a", "b"));
		UUID id = view(create(settings(null, null, null))).id();
		tournaments.enter(id, YOLO, null, "a", "engine", T0);
		tournaments.enter(id, YOLO, null, "b", "engine", T0);

		Effects started = tournaments.start(id, YOLO, T0);

		assertThat(started.launches).singleElement().satisfies(launch -> {
			assertThat(launch.setup().variant()).isEqualTo(Variant.STANDARD);
			assertThat(launch.setup().startFen()).isEqualTo(Notation.START_FEN);
		});
	}

	/** The pairings as the start stores them, with every start position. */
	private static List<Pairing> stored(Effects started) {
		return started.writes.stream()
			.filter(Effects.SavePairings.class::isInstance)
			.map(Effects.SavePairings.class::cast)
			.findFirst()
			.orElseThrow()
			.pairings();
	}

	private Clients chess960Clients(String... names) {
		for (String name : names) {
			clients.connect(name, Fakes.chess960Engine(name + " 1"));
		}
		return clients;
	}

	private void lobby(Clients changed) {
		tournaments.lobby(changed.lobby(), T0);
	}

	private Effects create(TournamentSettings settings) {
		return tournaments.create(settings, YOLO, T0);
	}

	private static TournamentSettings settings(Variant variant, List<Integer> positions, List<String> fens) {
		return new TournamentSettings("t" + Objects.hash(variant, positions, fens), null, null, null, null, null, null,
				null, 64, fens, RoundMode.AVAILABLE_OPPONENTS, variant, positions);
	}

	private static TournamentView view(Effects effects) {
		assertThat(effects.failure()).isNull();
		return (TournamentView) effects.reply();
	}

	private static void assertRefused(Effects effects, String field) {
		assertThat(effects.failure()).isNotNull();
		assertThat(effects.failure().status()).isEqualTo(400);
		assertThat(effects.failure().field()).isEqualTo(field);
	}
}
