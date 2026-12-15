package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Chess960;
import ch.fahsel.bestnode.server.game.Chess960.Dfrc;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Double Fischer Random tournaments (F39): settings, listed and drawn positions, their secrecy and colours. */
class DfrcTournamentsTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-15T10:00:00Z");

	private static final List<String> FIELD = List.of("a", "b", "c", "d");

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	@Test
	void validatesTheDfrcSettings() {
		assertRefused(create(settings("a", Variant.STANDARD, List.of(new Dfrc(1, 2)), null)), "dfrcPositions");
		assertRefused(create(settings("b", Variant.STANDARD, null, Chess960Draw.DFRC)), "chess960Draw");
		assertRefused(create(settings("c", Variant.CHESS960, List.of(new Dfrc(960, 2)), null)), "dfrcPositions");
		assertRefused(create(settings("d", Variant.CHESS960, List.of(new Dfrc(1, -1)), null)), "dfrcPositions");
		List<Dfrc> many = IntStream.range(0, 101).mapToObj(number -> new Dfrc(number, 0)).toList();
		assertRefused(create(settings("e", Variant.CHESS960, many, null)), "dfrcPositions");
		assertRefused(create(with("f", List.of(12), List.of(), null)), "dfrcPositions");
		assertRefused(create(with("g", List.of(), List.of(Chess960.startFen(12)), null)), "dfrcPositions");
		assertRefused(create(with("h", List.of(), List.of(),
				new Openings(UUID.randomUUID(), "book", Openings.Order.SEQUENTIAL, null, null))), "dfrcPositions");

		TournamentView listed = view(create(settings("i", Variant.CHESS960, List.of(new Dfrc(518, 312)), null)));
		assertThat(listed.settings().dfrcPositions()).containsExactly(new Dfrc(518, 312));
		assertThat(listed.settings().chess960Draw()).isEqualTo(Chess960Draw.CHESS960);
		assertThat(view(create(settings("j", Variant.CHESS960, null, Chess960Draw.DFRC))).settings().chess960Draw())
			.isEqualTo(Chess960Draw.DFRC);
		// settings as before F39 read as F14 did
		var before = new TournamentSettings("k", null, null, null, null, null, null, null, 64, null,
				RoundMode.AVAILABLE_OPPONENTS, Variant.CHESS960, null);
		assertThat(view(create(before)).settings()).satisfies(settings -> {
			assertThat(settings.dfrcPositions()).isEmpty();
			assertThat(settings.chess960Draw()).isEqualTo(Chess960Draw.CHESS960);
		});
	}

	@Test
	void aThousandDrawnDfrcPositionsHaveNoSymmetricAndNoRepeatedPair() {
		TournamentSettings drawn = settings("drawn", Variant.CHESS960, null, Chess960Draw.DFRC).withDefaults(PROPERTIES);

		List<Dfrc> pairs = drawn.positionFens(1_000, new SplittableRandom(39))
			.stream()
			.map(fen -> Chess960.dfrcNumbers(fen).orElseThrow())
			.toList();

		assertThat(pairs).hasSize(1_000).noneMatch(Dfrc::symmetric).doesNotHaveDuplicates();
		// both numbers spread over the whole range, not one side fixed
		assertThat(pairs.stream().map(Dfrc::white).distinct().count()).isGreaterThan(500);
		assertThat(pairs.stream().map(Dfrc::black).distinct().count()).isGreaterThan(500);
	}

	@Test
	void drawsDfrcPositionsAndKeepsThemSecretUntilTheirRoundStarts() {
		lobby(chess960Clients(FIELD));
		UUID id = view(create(new TournamentSettings("Double", Format.ROUND_ROBIN, null, null, null, null, null, null,
				64, null, RoundMode.ROUND_BY_ROUND, Variant.CHESS960, null, null, null, null, null, 2, 1, null, null,
				null, null, null, null, Chess960Draw.DFRC))).id();
		enterAll(id);

		Effects started = tournaments.start(id, YOLO, T0);

		assertThat(started.failure()).isNull();
		List<Pairing> pairings = stored(started);
		Map<Integer, Set<String>> fensByRound = pairings.stream()
			.collect(Collectors.groupingBy(Pairing::round, Collectors.mapping(Pairing::startFen, Collectors.toSet())));
		assertThat(fensByRound).hasSize(3);
		assertThat(fensByRound.values()).allSatisfy(fens -> {
			assertThat(fens).hasSize(1);
			assertThat(Chess960.dfrcNumbers(fens.iterator().next())).hasValueSatisfying(
					pair -> assertThat(pair.symmetric()).isFalse());
		});
		bothColours(pairings);
		TournamentView shown = (TournamentView) tournaments.view(id).reply();
		assertThat(shown.games()).filteredOn(pairing -> pairing.round() == 1)
			.allSatisfy(pairing -> assertThat(pairing.startFen()).isNotNull());
		assertThat(shown.games()).filteredOn(pairing -> pairing.round() > 1)
			.allSatisfy(pairing -> assertThat(pairing.startFen()).isNull());
	}

	@Test
	void playsTheListedPositionsInTurnWithBothColoursInTwoCycles() {
		lobby(chess960Clients(FIELD));
		UUID id = view(create(new TournamentSettings("Listed", Format.ROUND_ROBIN, null, null, null, null, null, null,
				64, null, RoundMode.AVAILABLE_OPPONENTS, Variant.CHESS960, null, null, null, null, null, 1, 2, null,
				null, null, null, null, List.of(new Dfrc(518, 312), new Dfrc(0, 959)), null))).id();
		enterAll(id);

		Effects started = tournaments.start(id, YOLO, T0);

		assertThat(started.failure()).isNull();
		List<Pairing> pairings = stored(started);
		assertThat(pairings).extracting(Pairing::startFen)
			.containsOnly(Chess960.dfrcStartFen(518, 312), Chess960.dfrcStartFen(0, 959));
		bothColours(pairings);
		assertThat(((TournamentView) tournaments.view(id).reply()).games())
			.allSatisfy(pairing -> assertThat(pairing.startFen()).isNotNull());
	}

	/** Every pairing of two entries plays each of its start positions once with either colour. */
	private static void bothColours(List<Pairing> pairings) {
		Map<String, List<Pairing>> byPosition = pairings.stream()
			.filter(pairing -> pairing.white() != null && pairing.black() != null)
			.collect(Collectors.groupingBy(pairing -> pairing.startFen() + " " + pair(pairing)));
		assertThat(byPosition).isNotEmpty();
		assertThat(byPosition.values()).allSatisfy(games -> {
			assertThat(games).hasSize(2);
			assertThat(games.get(0).white()).isEqualTo(games.get(1).black());
		});
	}

	private static String pair(Pairing pairing) {
		var sides = new java.util.ArrayList<>(List.of(pairing.white(), pairing.black()));
		Collections.sort(sides);
		return String.join("-", sides);
	}

	private void enterAll(UUID id) {
		for (String client : FIELD) {
			assertThat(tournaments.enter(id, YOLO, null, client, "engine", T0).failure()).isNull();
		}
	}

	private static List<Pairing> stored(Effects started) {
		return started.writes.stream()
			.filter(Effects.SavePairings.class::isInstance)
			.map(Effects.SavePairings.class::cast)
			.findFirst()
			.orElseThrow()
			.pairings();
	}

	private Clients chess960Clients(List<String> names) {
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

	private static TournamentSettings settings(String name, Variant variant, List<Dfrc> positions, Chess960Draw draw) {
		return new TournamentSettings(name, null, null, null, null, null, null, null, 64, null,
				RoundMode.AVAILABLE_OPPONENTS, variant, null, null, null, null, null, null, null, null, null, null,
				null, null, positions, draw);
	}

	/** DFRC positions together with another source of positions. */
	private static TournamentSettings with(String name, List<Integer> numbers, List<String> fens, Openings openings) {
		return new TournamentSettings(name, null, null, null, null, null, null, null, 64, fens,
				RoundMode.AVAILABLE_OPPONENTS, Variant.CHESS960, numbers, null, null, openings, null, null, null, null,
				null, null, null, null, List.of(new Dfrc(1, 2)), null);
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
