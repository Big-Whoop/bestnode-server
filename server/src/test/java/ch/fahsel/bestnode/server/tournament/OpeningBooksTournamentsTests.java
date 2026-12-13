package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.book.Book;
import ch.fahsel.bestnode.server.book.BookFormat;
import ch.fahsel.bestnode.server.book.BookOpening;
import ch.fahsel.bestnode.server.game.Chess960;
import ch.fahsel.bestnode.server.game.Opening;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Tournaments with an opening book and positions per encounter (F19): settings, choice, secrecy. */
class OpeningBooksTournamentsTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-13T10:00:00Z");

	private static final UUID BOB = new UUID(9, 9);

	private static final Account OWNER = new Account(new UUID(7, 7), "owner", "owner@example.com", false);

	private static final Book MINE = book(new UUID(1, 1), OWNER.id(), false, Variant.STANDARD, 5);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	@Test
	void validatesTheOpeningsAndTheBook() {
		Openings openings = new Openings(MINE.id(), null, null, null, null);
		assertRefused(create(settings(new Openings(null, null, null, null, null), null, null), MINE), "openings.book");
		assertRefused(create(settings(openings, List.of(Notation.START_FEN), null), MINE), "openings");
		assertRefused(create(settings(new Openings(MINE.id(), null, Openings.Order.RANDOM, 2, null), null, null), MINE),
				"openings.start");
		assertRefused(create(settings(new Openings(MINE.id(), null, null, 0, null), null, null), MINE), "openings.start");
		assertRefused(create(settings(new Openings(MINE.id(), null, null, 6, null), null, null), MINE), "openings.start");
		assertRefused(create(settings(new Openings(MINE.id(), null, null, null, 0), null, null), MINE), "openings.plies");
		assertRefused(create(settings(new Openings(MINE.id(), null, null, null, 101), null, null), MINE),
				"openings.plies");
		// unknown, someone else's and not shared, the other variant
		assertRefused(create(settings(openings, null, null), null), "openings.book");
		Book bobs = book(new UUID(2, 2), BOB, false, Variant.STANDARD, 5);
		assertRefused(create(settings(new Openings(bobs.id(), null, null, null, null), null, null), bobs),
				"openings.book");
		Book chess960 = book(new UUID(3, 3), OWNER.id(), false, Variant.CHESS960, 5);
		assertRefused(create(settings(new Openings(chess960.id(), null, null, null, null), null, null), chess960),
				"openings.book");

		TournamentView created = view(create(settings(openings, null, null), MINE));
		assertThat(created.settings().openings()).isEqualTo(new Openings(MINE.id(), "Book 1-1", Openings.Order.SEQUENTIAL,
				1, null));
		assertThat(created.settings().positionsPer()).isEqualTo(PositionsPer.ROUND);
		Book shared = book(new UUID(4, 4), BOB, true, Variant.STANDARD, 5);
		assertThat(view(create(settings(new Openings(shared.id(), null, Openings.Order.RANDOM, null, 8), null, null),
				shared)).settings().openings().plies()).isEqualTo(8);
	}

	@Test
	void settingsStoredBeforeF19HaveNoBookAndArePerRound() {
		var stored = new TournamentSettings("old", Format.ROUND_ROBIN, 60_000L, 1_000L, 1, false, null, null, 64,
				List.of(), null, null, null, null);
		assertThat(stored.openings()).isNull();
		assertThat(stored.positions()).isEqualTo(PositionsPer.ROUND);
		var withBook = settings(new Openings(MINE.id(), "x", null, null, 4), null, PositionsPer.ENCOUNTER)
			.withDefaults(PROPERTIES);
		assertThat(withBook.withSlots(List.of(), 3).openings()).isEqualTo(withBook.openings());
		assertThat(withBook.withSlots(List.of(), 3).positionsPer()).isEqualTo(PositionsPer.ENCOUNTER);
	}

	@Test
	void startsWithTheOpeningsReadFromTheBookOnePerRoundAndKeepsThemSecretUntilTheirRoundStarts() {
		UUID id = entered(settings(new Openings(MINE.id(), null, null, 4, 2), null, PositionsPer.ROUND), MINE, "a", "b",
				"c", "d");
		var plan = (Tournaments.BookPlan) tournaments.bookPlan(id, OWNER).reply();
		assertThat(plan.positions()).isEqualTo(3);
		assertThat(tournaments.bookPlan(id, new Account(BOB, "bob", "bob@example.com", false)).reply()).isNull();
		List<StartPosition> book = BookDraw.numbers(plan.openings(), MINE.openings(), plan.positions(), new Random(1))
			.stream()
			.map(number -> BookDraw.start(line(number), plan.openings(), "Book 1-1"))
			.toList();

		Effects started = tournaments.start(id, OWNER, T0, plan, book);

		assertThat(started.failure()).isNull();
		Map<Integer, Set<Integer>> openingsByRound = stored(started).stream()
			.collect(Collectors.groupingBy(Pairing::round,
					Collectors.mapping(pairing -> pairing.opening().number(), Collectors.toSet())));
		assertThat(openingsByRound).containsEntry(1, Set.of(4)).containsEntry(2, Set.of(5)).containsEntry(3, Set.of(1));
		assertThat(stored(started)).allSatisfy(pairing -> assertThat(pairing.opening().moves()).hasSizeLessThanOrEqualTo(2));
		// the games carry the opening; round 1 is shown, the rounds after are secret
		assertThat(started.launches).isNotEmpty().allSatisfy(launch -> {
			assertThat(launch.setup().opening().number()).isEqualTo(4);
			assertThat(launch.setup().bookMoves()).containsExactly("e2e4", "e7e5");
		});
		TournamentView shown = (TournamentView) tournaments.view(id).reply();
		assertThat(shown.games()).filteredOn(pairing -> pairing.round() == 1)
			.allSatisfy(pairing -> assertThat(pairing.opening()).isNotNull());
		assertThat(shown.games()).filteredOn(pairing -> pairing.round() > 1).allSatisfy(pairing -> {
			assertThat(pairing.opening()).isNull();
			assertThat(pairing.startFen()).isNull();
		});
	}

	@Test
	void aStartWithoutTheBooksOpeningsIsRefused() {
		UUID id = entered(settings(new Openings(MINE.id(), null, null, null, null), null, null), MINE, "a", "b");

		var plan = (Tournaments.BookPlan) tournaments.bookPlan(id, OWNER).reply();
		assertThat(tournaments.start(id, OWNER, T0, plan, List.of()).failure().status()).isEqualTo(409);
		assertThat(tournaments.start(id, OWNER, T0).failure().status()).as("without the openings read").isEqualTo(409);
		assertThat(((Map<?, ?>) tournaments.bookUses().reply()).keySet()).isEqualTo(Set.of(MINE.id()));
	}

	@Test
	void aStartRefusesOpeningsReadForSettingsOrEntriesThatChangedSince() {
		UUID id = entered(settings(new Openings(MINE.id(), null, null, null, null), null, null), MINE, "a", "b");
		var plan = (Tournaments.BookPlan) tournaments.bookPlan(id, OWNER).reply();
		List<StartPosition> book = List.of(BookDraw.start(line(1), plan.openings(), "B"),
				BookDraw.start(line(2), plan.openings(), "B"));
		clients.connect("c");
		lobby(clients);
		assertThat(tournaments.enter(id, YOLO, null, "c", "engine", T0).failure()).isNull();

		assertThat(tournaments.start(id, OWNER, T0, plan, book).failure().reason()).contains("changed");
		var again = (Tournaments.BookPlan) tournaments.bookPlan(id, OWNER).reply();
		assertThat(again.positions()).isEqualTo(3);
	}

	@Test
	void givesEachEncounterItsOwnStartFenWithBothColours() {
		List<String> fens = IntStream.rangeClosed(1, 6).mapToObj(n -> Chess960.startFen(n)).toList();
		lobby(chess960Clients("a", "b", "c", "d"));
		UUID id = view(tournaments.create(new TournamentSettings("Per encounter", Format.DOUBLE_ROUND_ROBIN, null, null,
				null, null, null, null, 64, fens, RoundMode.AVAILABLE_OPPONENTS, Variant.CHESS960, null, null, null, null,
				PositionsPer.ENCOUNTER), YOLO, T0)).id();
		for (String client : List.of("a", "b", "c", "d")) {
			assertThat(tournaments.enter(id, YOLO, null, client, "engine", T0).failure()).isNull();
		}

		Effects started = tournaments.start(id, YOLO, T0);

		List<Pairing> pairings = stored(started);
		Map<Pairing.Encounter, Set<String>> byEncounter = pairings.stream()
			.collect(Collectors.groupingBy(Pairing::encounter, Collectors.mapping(Pairing::startFen, Collectors.toSet())));
		assertThat(byEncounter).hasSize(6).allSatisfy((encounter, starts) -> assertThat(starts).hasSize(1));
		assertThat(byEncounter.values().stream().map(starts -> starts.iterator().next()).toList())
			.containsExactlyInAnyOrderElementsOf(fens);
		// in playing order: round 1 board 1 has FEN 1, board 2 FEN 2, round 2 board 1 FEN 3
		assertThat(byEncounter.get(new Pairing.Encounter(1, 1))).containsExactly(fens.get(0));
		assertThat(byEncounter.get(new Pairing.Encounter(1, 2))).containsExactly(fens.get(1));
		assertThat(byEncounter.get(new Pairing.Encounter(2, 1))).containsExactly(fens.get(2));
	}

	@Test
	void drawsChess960PositionsPerEncounterAndRevealsEachWhenItsEncounterStarts() {
		lobby(chess960Clients("a", "b", "c", "d"));
		UUID id = view(tournaments.create(new TournamentSettings("Drawn", Format.DOUBLE_ROUND_ROBIN, null, null, null,
				null, null, null, 64, null, RoundMode.AVAILABLE_OPPONENTS, Variant.CHESS960, null, null, null, null,
				PositionsPer.ENCOUNTER), YOLO, T0)).id();
		for (String client : List.of("a", "b", "c", "d")) {
			assertThat(tournaments.enter(id, YOLO, null, client, "engine", T0).failure()).isNull();
		}

		Effects started = tournaments.start(id, YOLO, T0);

		Set<String> drawn = stored(started).stream().map(Pairing::startFen).collect(Collectors.toSet());
		assertThat(drawn).hasSize(6);
		TournamentView shown = (TournamentView) tournaments.view(id).reply();
		Set<Pairing.Encounter> playing = shown.games()
			.stream()
			.filter(pairing -> pairing.gameId() != null)
			.map(Pairing::encounter)
			.collect(Collectors.toSet());
		assertThat(playing).isNotEmpty();
		assertThat(shown.games()).allSatisfy(pairing -> assertThat(pairing.startFen() != null)
			.isEqualTo(playing.contains(pairing.encounter())));
	}

	@Test
	void countsThePositionNumbers() {
		var perRound = settings(null, null, PositionsPer.ROUND).withDefaults(PROPERTIES);
		var perEncounter = settings(null, null, PositionsPer.ENCOUNTER).withDefaults(PROPERTIES);
		assertThat(Berger.positionCount(4, perRound)).isEqualTo(3);
		assertThat(Berger.positionCount(5, perRound)).isEqualTo(5);
		assertThat(Berger.positionCount(4, perEncounter)).isEqualTo(6);
		assertThat(Berger.positionCount(5, perEncounter)).isEqualTo(10);
	}

	@Test
	void takesOpeningsInOrderOrAtRandomWithoutRepeats() {
		var sequential = new Openings(MINE.id(), null, Openings.Order.SEQUENTIAL, 4, null);
		assertThat(BookDraw.numbers(sequential, 5, 7, new Random(1))).containsExactly(4, 5, 1, 2, 3, 4, 5);
		var random = new Openings(MINE.id(), null, Openings.Order.RANDOM, null, null);
		for (int seed = 0; seed < 20; seed++) {
			assertThat(BookDraw.numbers(random, 10, 7, new Random(seed))).doesNotHaveDuplicates()
				.allSatisfy(number -> assertThat(number).isBetween(1, 10));
			List<Integer> fromThree = BookDraw.numbers(random, 3, 7, new Random(seed));
			assertThat(fromThree.subList(0, 3)).containsExactlyInAnyOrder(1, 2, 3);
			assertThat(fromThree.subList(3, 6)).containsExactlyInAnyOrder(1, 2, 3);
			assertThat(fromThree).hasSize(7);
		}
	}

	@Test
	void cutsALineToThePlies() {
		var opening = new BookOpening(3, Notation.START_FEN, List.of("e2e4", "e7e5", "g1f3", "b8c6"), "Open");
		assertThat(BookDraw.start(opening, new Openings(MINE.id(), null, null, null, 2), "B").opening())
			.isEqualTo(new Opening("B", 3, "Open", List.of("e2e4", "e7e5")));
		assertThat(BookDraw.start(opening, new Openings(MINE.id(), null, null, null, null), "B").opening().moves())
			.hasSize(4);
		assertThat(BookDraw.start(opening, new Openings(MINE.id(), null, null, null, 20), "B").opening().moves())
			.hasSize(4);
	}

	/** A tournament of the owner's with these clients entered. */
	private UUID entered(TournamentSettings settings, Book book, String... names) {
		for (String name : names) {
			clients.connect(name);
		}
		lobby(clients);
		UUID id = view(tournaments.create(settings, OWNER, T0, book)).id();
		for (String name : names) {
			assertThat(tournaments.enter(id, YOLO, null, name, "engine", T0).failure()).isNull();
		}
		return id;
	}

	/** Opening n of the test book: 1. e4 e5 2. Nf3, n times the name. */
	private static BookOpening line(int number) {
		return new BookOpening(number, Notation.START_FEN, List.of("e2e4", "e7e5", "g1f3"), "Line " + number);
	}

	private static Book book(UUID id, UUID owner, boolean shared, Variant variant, int openings) {
		return new Book(id, owner, "someone", "Book " + id.getMostSignificantBits() + "-" + id.getLeastSignificantBits(),
				BookFormat.EPD, variant, shared, openings, 0, T0);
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

	private Effects create(TournamentSettings settings, Book book) {
		return tournaments.create(settings, OWNER, T0, book);
	}

	private static TournamentSettings settings(Openings openings, List<String> fens, PositionsPer per) {
		return new TournamentSettings("t" + (openings == null ? "none" : openings.book()) + (fens == null ? "" : "f")
				+ (openings != null && openings.order() != null ? openings.order() : "") + (openings == null ? ""
						: openings.start() + "-" + openings.plies()),
				Format.DOUBLE_ROUND_ROBIN, null, null, null, null, null, null, 64, fens, RoundMode.AVAILABLE_OPPONENTS,
				null, null, null, null, openings, per);
	}

	/** The pairings as the start stores them. */
	private static List<Pairing> stored(Effects started) {
		return started.writes.stream()
			.filter(Effects.SavePairings.class::isInstance)
			.map(Effects.SavePairings.class::cast)
			.findFirst()
			.orElseThrow()
			.pairings();
	}

	private static TournamentView view(Effects effects) {
		assertThat(effects.failure()).isNull();
		return (TournamentView) effects.reply();
	}

	private static void assertRefused(Effects effects, String field) {
		assertThat(effects.failure()).isNotNull();
		assertThat(effects.failure().field()).isEqualTo(field);
		assertThat(effects.failure().status()).isEqualTo(400);
	}
}
