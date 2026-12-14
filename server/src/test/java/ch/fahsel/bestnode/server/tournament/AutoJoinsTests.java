package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.AutoJoin;
import ch.fahsel.bestnode.protocol.Limits.AutoJoinPick;
import ch.fahsel.bestnode.protocol.Variant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** The criteria and the draw of auto-join (F21), as plain functions. */
class AutoJoinsTests {

	private static final AutoJoin ANY = new AutoJoin(null, null, null, null, null, null, null, null);

	/** 3+2: 180 s + 40 × 2 s = 260 s per side; MultiPV 2, pondering, round robin, 4 slots. */
	private static final TournamentSettings BLITZ = new TournamentSettings("Blitz", Format.ROUND_ROBIN, 180_000L, 2_000L,
			2, true, null, List.of(), 4, null, null).withDefaults(new TournamentProperties(64));

	@Test
	void anyFitsEverything() {
		assertThat(AutoJoins.mismatch(ANY, BLITZ, "alice")).isEmpty();
		assertThat(AutoJoins.mismatch(ANY, BLITZ, null)).isEmpty();
	}

	@Test
	void theVariantMustBeOneItPlays() {
		assertThat(AutoJoins.mismatch(criteria(List.of(Variant.CHESS960), null, null, null, null, null, null), BLITZ,
				"alice")).contains("not a variant it plays");
		assertThat(AutoJoins.mismatch(criteria(List.of(Variant.STANDARD, Variant.CHESS960), null, null, null, null, null, null), BLITZ, "alice")).isEmpty();
	}

	@Test
	void theTimePerSideIsWithinTheRangeBoundsIncluded() {
		assertThat(AutoJoins.mismatch(criteria(null, 260, 260, null, null, null, null), BLITZ, "alice")).isEmpty();
		assertThat(AutoJoins.mismatch(criteria(null, 261, null, null, null, null, null), BLITZ, "alice"))
			.contains("a shorter time control than it plays");
		assertThat(AutoJoins.mismatch(criteria(null, null, 259, null, null, null, null), BLITZ, "alice"))
			.contains("a longer time control than it plays");
		// one millisecond beyond a bound is beyond it
		TournamentSettings longer = withTime(180_001L, 2_000L);
		assertThat(AutoJoins.mismatch(criteria(null, null, 260, null, null, null, null), longer, "alice"))
			.contains("a longer time control than it plays");
		TournamentSettings shorter = withTime(179_999L, 2_000L);
		assertThat(AutoJoins.mismatch(criteria(null, 260, null, null, null, null, null), shorter, "alice"))
			.contains("a shorter time control than it plays");
	}

	@Test
	void multiPvPonderFormatGamesAndOwners() {
		assertThat(AutoJoins.mismatch(criteria(null, null, null, 1, null, null, null), BLITZ, "alice"))
			.contains("more MultiPV lines than it searches");
		assertThat(AutoJoins.mismatch(criteria(null, null, null, 2, null, null, null), BLITZ, "alice")).isEmpty();
		assertThat(AutoJoins.mismatch(withPonder(AutoJoin.Ponder.OFF), BLITZ, "alice"))
			.contains("pondering, which it does not want");
		assertThat(AutoJoins.mismatch(withPonder(AutoJoin.Ponder.ON), BLITZ, "alice")).isEmpty();
		assertThat(AutoJoins.mismatch(withPonder(AutoJoin.Ponder.ANY), BLITZ, "alice")).isEmpty();
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, List.of("gauntlet"), null, null), BLITZ, "alice")).contains("not a format it plays");
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, List.of("round-robin"), null, null), BLITZ,
				"alice")).isEmpty();
		// 4 slots, round robin: 3 games per entry
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, null, 2, null), BLITZ, "alice"))
			.contains("more games than it plays in one tournament");
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, null, 3, null), BLITZ, "alice")).isEmpty();
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, null, null, List.of("bob")), BLITZ, "alice"))
			.contains("not a tournament of a user it joins");
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, null, null, List.of("bob")), BLITZ, null))
			.contains("not a tournament of a user it joins");
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, null, null, List.of("bob", "alice")), BLITZ,
				"alice")).isEmpty();
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, null, null, List.of()), BLITZ, "alice"))
			.isEmpty();
	}

	@Test
	void gamesPerEntryCountEverySlot() {
		assertThat(AutoJoins.gamesPerEntry(BLITZ)).isEqualTo(3);
		TournamentSettings doubled = new TournamentSettings("Double", Format.DOUBLE_ROUND_ROBIN, null, null, null, null,
				null, List.of(new Slot("a", null, "bob")), 5, null, null).withDefaults(new TournamentProperties(64));
		assertThat(AutoJoins.gamesPerEntry(doubled)).isEqualTo(10);
		// F17: games per encounter and cycles; in a gauntlet's field one encounter per challenger slot
		TournamentSettings cycled = new TournamentSettings("Cycled", Format.ROUND_ROBIN, null, null, null, null, null,
				List.of(), 4, null, null, null, List.of(), null, null, null, null, 2, 3, null, null, null)
			.withDefaults(new TournamentProperties(64));
		assertThat(AutoJoins.gamesPerEntry(cycled)).isEqualTo(3 * 2 * 3);
		TournamentSettings gauntlet = new TournamentSettings("Gauntlet", Format.GAUNTLET, null, null, null, null, null,
				List.of(new Slot("c1", null, "alice", true), new Slot("c2", null, "bob", true)), 6, null, null, null,
				List.of(), null, null, null, null, 2, 1, null, null, null)
			.withDefaults(new TournamentProperties(64));
		assertThat(AutoJoins.gamesPerEntry(gauntlet)).isEqualTo(2 * 2);
		assertThat(AutoJoins.formatName(gauntlet.format())).isEqualTo("gauntlet");
		assertThat(AutoJoins.formatName(doubled.format())).isEqualTo("round-robin");
	}

	@Test
	void inYoloModeEveryClientIsItsOwnUser() {
		assertThat(AutoJoins.userOf("peter/laptop")).isEqualTo("peter");
		assertThat(AutoJoins.userOf("yolo/laptop")).isEqualTo("yolo/laptop");
	}

	@Test
	void theDrawGivesTheOpenSlotsToUsersWithoutEntriesFirstAndIsReproducibleFromItsSeed() {
		List<Candidate> candidates = List.of(candidate("bob", "pc", "sf"), candidate("bob", "pc", "lc0"),
				candidate("carol", "box", "sf"), candidate("dave", "pi", "sf"), candidate("erin", "mac", "sf"),
				candidate("frank", "nuc", "sf"));

		List<AutoJoins.Taken> first = draw(candidates, List.of(), 3, Set.of("frank"), ALL_FIT, AutoJoinPick.RANDOM,
				Map.of(), 42);

		assertThat(first).hasSize(3).allSatisfy(taken -> assertThat(taken.slot()).isEqualTo(Entry.OPEN));
		assertThat(first).extracting(taken -> taken.candidate().user()).doesNotHaveDuplicates().doesNotContain("frank");
		// the same seed draws the same
		assertThat(draw(candidates, List.of(), 3, Set.of("frank"), ALL_FIT, AutoJoinPick.RANDOM, Map.of(), 42))
			.isEqualTo(first);
		// and over many seeds every user and, at random, every engine gets its chance
		Set<String> drawn = IntStream.range(0, 200)
			.boxed()
			.flatMap(seed -> draw(candidates, List.of(), 1, Set.of(), ALL_FIT, AutoJoinPick.RANDOM, Map.of(), seed)
				.stream())
			.map(taken -> taken.candidate().entrant())
			.collect(Collectors.toSet());
		assertThat(drawn).containsExactlyInAnyOrder("bob/pc/sf", "bob/pc/lc0", "carol/box/sf", "dave/pi/sf", "erin/mac/sf",
				"frank/nuc/sf");
	}

	@Test
	void anInvitedSlotIsFilledByItsOwnUserFirst() {
		List<Candidate> candidates = List.of(candidate("bob", "pc", "sf"), candidate("bob", "pc", "lc0"),
				candidate("carol", "box", "sf"));
		Slot bobs = new Slot("slot-1", null, "bob");
		Slot bobsSecond = new Slot("slot-2", null, "bob");
		Slot daves = new Slot("slot-3", null, "dave");

		List<AutoJoins.Taken> taken = draw(candidates, List.of(bobs, bobsSecond, daves), 5, Set.of(), ALL_FIT,
				AutoJoinPick.FIRST, Map.of(), 7);

		assertThat(taken).extracting(AutoJoins.Taken::slot).containsExactly("slot-1", "slot-2", Entry.OPEN);
		assertThat(taken.subList(0, 2)).extracting(each -> each.candidate().entrant())
			.containsExactly("bob/pc/sf", "bob/pc/lc0");
		// bob has his slots, so the open slot goes to carol alone
		assertThat(taken.get(2).candidate().user()).isEqualTo("carol");
	}

	@Test
	void theDrawSkipsAnEngineThatCannotJoinNextToThoseTaken() {
		List<Candidate> candidates = List.of(candidate("bob", "pc", "sf"), candidate("bob", "pc", "lc0"));
		List<Slot> slots = List.of(new Slot("slot-1", null, "bob"), new Slot("slot-2", null, "bob"));

		// bob's client lets only one of its engines play: the second slot stays empty
		List<AutoJoins.Taken> taken = draw(candidates, slots, 0, Set.of(),
				(candidate, before) -> before.stream().noneMatch(each -> each.candidate().client().equals(candidate.client())),
				AutoJoinPick.FIRST, Map.of(), 3);

		assertThat(taken).hasSize(1);
	}

	@Test
	void firstMatchingTakesTheTopmostEngineThatFits() {
		List<Candidate> three = List.of(candidate("bob", "pc", "sf"), candidate("bob", "pc", "lc0"),
				candidate("bob", "pc", "berserk"));

		assertThat(drawOne(three, ALL_FIT, AutoJoinPick.FIRST, Map.of()).candidate().engine()).isEqualTo("sf");
		// the topmost does not fit: the next one that does is taken
		assertThat(drawOne(three, (candidate, taken) -> !candidate.engine().equals("sf"), AutoJoinPick.FIRST, Map.of())
			.candidate()
			.engine()).isEqualTo("lc0");
	}

	@Test
	void roundRobinGoesOnAfterTheEngineThatJoinedLastAndWrapsToTheTop() {
		List<Candidate> three = List.of(candidate("bob", "pc", "sf"), candidate("bob", "pc", "lc0"),
				candidate("bob", "pc", "berserk"));

		assertThat(rounds(three, 4, round -> ALL_FIT)).containsExactly("sf", "lc0", "berserk", "sf");
	}

	@Test
	void roundRobinSkipsAnEngineThatDoesNotFitAndGivesItTheNextTurn() {
		List<Candidate> three = List.of(candidate("bob", "pc", "sf"), candidate("bob", "pc", "lc0"),
				candidate("bob", "pc", "berserk"));

		// in the second tournament lc0 does not fit: berserk joins, nobody waits; lc0 comes first in the third
		List<String> joined = rounds(three, 5,
				round -> round == 1 ? (candidate, taken) -> !candidate.engine().equals("lc0") : ALL_FIT);

		assertThat(joined).containsExactly("sf", "berserk", "lc0", "sf", "lc0");
	}

	@Test
	void roundRobinShutsNoEngineOutWhenOneNeverFits() {
		List<Candidate> three = List.of(candidate("bob", "pc", "sf"), candidate("bob", "pc", "lc0"),
				candidate("bob", "pc", "berserk"));

		List<String> joined = rounds(three, 6, round -> (candidate, taken) -> !candidate.engine().equals("lc0"));

		assertThat(joined).containsExactly("sf", "berserk", "sf", "berserk", "sf", "berserk");
		// an engine that joined last but no longer matches does not stop the turn
		assertThat(drawOne(three.subList(1, 3), ALL_FIT, AutoJoinPick.ROUND_ROBIN,
				Map.of("bob/pc", new AutoJoins.Turn("gone", List.of()))).candidate().engine()).isEqualTo("lc0");
	}

	/** Draws {@code count} tournaments one after another with round robin, each with its own fits. */
	private static List<String> rounds(List<Candidate> candidates, int count,
			java.util.function.IntFunction<BiPredicate<Candidate, List<AutoJoins.Taken>>> fits) {
		Map<String, AutoJoins.Turn> turns = new HashMap<>();
		List<String> joined = new ArrayList<>();
		for (int round = 0; round < count; round++) {
			AutoJoins.Taken one = drawOne(candidates, fits.apply(round), AutoJoinPick.ROUND_ROBIN, turns);
			joined.add(one.candidate().engine());
			turns.put(one.candidate().client(), one.turn());
		}
		return joined;
	}

	@Test
	void randomTakesOnlyEnginesThatFit() {
		List<Candidate> three = List.of(candidate("bob", "pc", "sf"), candidate("bob", "pc", "lc0"),
				candidate("bob", "pc", "berserk"));

		Set<String> drawn = IntStream.range(0, 100)
			.mapToObj(seed -> draw(three, List.of(), 1, Set.of(), (candidate, taken) -> !candidate.engine().equals("sf"),
					AutoJoinPick.RANDOM, Map.of(), seed * 0x9E3779B97F4A7C15L).getFirst().candidate().engine())
			.collect(Collectors.toSet());

		assertThat(drawn).containsExactlyInAnyOrder("lc0", "berserk");
	}

	@Test
	void aUserWithTwoClientsHasOneOfThemDrawnAndThatClientPicks() {
		List<Candidate> candidates = List.of(candidate("bob", "box", "sf"), candidate("bob", "box", "lc0"),
				candidate("bob", "pc", "berserk"), candidate("bob", "pc", "obsidian"));

		Set<String> drawn = IntStream.range(0, 100)
			.mapToObj(seed -> draw(candidates, List.of(), 1, Set.of(), ALL_FIT, AutoJoinPick.FIRST, Map.of(),
					seed * 0x9E3779B97F4A7C15L)
				.getFirst()
				.candidate()
				.entrant())
			.collect(Collectors.toSet());

		// each client in turn takes its topmost engine
		assertThat(drawn).containsExactlyInAnyOrder("bob/box/sf", "bob/pc/berserk");
		// a client none of whose engines fits is not drawn
		assertThat(draw(candidates, List.of(), 1, Set.of(), (candidate, taken) -> candidate.client().equals("bob/pc"),
				AutoJoinPick.FIRST, Map.of(), 5).getFirst().candidate().entrant()).isEqualTo("bob/pc/berserk");
		// each client keeps its own round robin
		Map<String, AutoJoins.Turn> turns = Map.of("bob/box", new AutoJoins.Turn("sf", List.of()), "bob/pc",
				new AutoJoins.Turn("berserk", List.of()));
		Set<String> next = IntStream.range(0, 100)
			.mapToObj(seed -> draw(candidates, List.of(), 1, Set.of(), ALL_FIT, AutoJoinPick.ROUND_ROBIN, turns,
					seed * 0x9E3779B97F4A7C15L).getFirst().candidate().entrant())
			.collect(Collectors.toSet());
		assertThat(next).containsExactlyInAnyOrder("bob/box/lc0", "bob/pc/obsidian");
	}

	@Test
	void tenOpenSlotsAreSharedFourThreeThreeAmongThreeUsers() {
		List<Candidate> candidates = new ArrayList<>();
		for (String user : List.of("alice", "bob", "carol")) {
			candidates.addAll(engines(user, 5));
		}
		Set<String> four = new java.util.HashSet<>();
		for (long seed = 0; seed < 60; seed++) {
			List<AutoJoins.Taken> taken = share(List.of(), candidates, 10, Map.of(), ALL_FIT, seed);

			assertThat(taken).hasSize(10).allSatisfy(each -> assertThat(each.auto()).isTrue());
			assertThat(taken).extracting(each -> each.candidate().entrant()).doesNotHaveDuplicates();
			Map<String, Long> counts = perUser(taken);
			assertThat(counts.values()).containsExactlyInAnyOrder(4L, 3L, 3L);
			// the turns go round: nobody gets a second engine before everyone has one
			assertThat(taken.subList(0, 3)).extracting(each -> each.candidate().user()).doesNotHaveDuplicates();
			// the same seed shares the same way
			assertThat(share(List.of(), candidates, 10, Map.of(), ALL_FIT, seed)).isEqualTo(taken);
			counts.forEach((user, count) -> {
				if (count == 4) {
					four.add(user);
				}
			});
		}
		// who gets the fourth follows the seed
		assertThat(four).containsExactlyInAnyOrder("alice", "bob", "carol");
	}

	@Test
	void aUserWithFewerEnginesLeavesTheRestToTheOthers() {
		List<Candidate> candidates = new ArrayList<>(engines("alice", 1));
		candidates.addAll(engines("bob", 9));
		candidates.addAll(engines("carol", 9));

		Map<String, Long> counts = perUser(share(List.of(), candidates, 10, Map.of(), ALL_FIT, 11));

		assertThat(counts.get("alice")).isEqualTo(1);
		assertThat(List.of(counts.get("bob"), counts.get("carol"))).containsExactlyInAnyOrder(5L, 4L);
	}

	@Test
	void entriesMadeByHandCountWhenSharing() {
		List<Candidate> candidates = new ArrayList<>(engines("alice", 5));
		candidates.addAll(engines("bob", 5));
		candidates.addAll(engines("carol", 5));

		// alice has two entries already: bob and carol catch up first, then the turns go round
		List<AutoJoins.Taken> taken = share(List.of(), candidates, 4, Map.of("alice", 2), ALL_FIT, 5);

		assertThat(taken.subList(0, 4)).extracting(each -> each.candidate().user())
			.containsExactlyInAnyOrder("bob", "bob", "carol", "carol");
		assertThat(perUser(share(List.of(), candidates, 7, Map.of("alice", 2), ALL_FIT, 5)).values())
			.containsExactlyInAnyOrder(1L, 3L, 3L);
	}

	@Test
	void aClientGetsOnlyAsManyEnginesAsItCanCarry() {
		List<Candidate> candidates = new ArrayList<>(engines("alice", 5));
		candidates.addAll(engines("bob", 5));
		// alice's machine carries two games at once
		BiPredicate<Candidate, List<AutoJoins.Taken>> twoForAlice = (candidate, taken) -> !candidate.user().equals("alice")
				|| taken.stream().filter(each -> each.candidate().user().equals("alice")).count() < 2;

		Map<String, Long> counts = perUser(share(List.of(), candidates, 6, Map.of(), twoForAlice, 9));

		assertThat(counts).containsEntry("alice", 2L).containsEntry("bob", 4L);
	}

	@Test
	void fillersTakeTheOpenSlotsBeforeEnginesThatJoinByThemselves() {
		List<Candidate> fillers = List.of(candidate("alice", "pc", "lc0"), candidate("alice", "pc", "sf"));
		List<Candidate> candidates = new ArrayList<>(engines("bob", 3));
		candidates.addAll(engines("carol", 3));
		candidates.add(candidate("alice", "pc", "sf"));

		List<AutoJoins.Taken> taken = share(fillers, candidates, 3, Map.of("alice", 1), ALL_FIT, 2);

		// alice's two fillers in the order she offered them, then one engine that joins by itself
		assertThat(taken).extracting(each -> each.candidate().entrant() + (each.auto() ? " auto" : ""))
			.startsWith("alice/pc/lc0", "alice/pc/sf");
		assertThat(taken.get(2).auto()).isTrue();
		assertThat(taken.get(2).candidate().user()).isIn("bob", "carol");
		// an engine taken as filler is not taken again by itself
		assertThat(share(fillers, candidates, 10, Map.of("alice", 1), ALL_FIT, 2))
			.extracting(each -> each.candidate().entrant())
			.doesNotHaveDuplicates();
	}

	@Test
	void fillersAreSharedEvenlyAndThoseLeftOverAreNotTaken() {
		List<Candidate> fillers = List.of(candidate("alice", "pc", "a1"), candidate("alice", "pc", "a2"),
				candidate("alice", "pc", "a3"), candidate("bob", "pc", "b1"));

		List<AutoJoins.Taken> taken = share(fillers, List.of(), 3, Map.of("alice", 1, "bob", 1), ALL_FIT, 4);

		assertThat(taken).extracting(each -> each.candidate().entrant())
			.containsExactlyInAnyOrder("alice/pc/a1", "alice/pc/a2", "bob/pc/b1");
		assertThat(taken).noneMatch(AutoJoins.Taken::auto);
		// a filler that does not fit is skipped, the next one of its user is taken
		assertThat(share(fillers, List.of(), 1, Map.of("alice", 1, "bob", 2),
				(candidate, before) -> !candidate.engine().equals("a1"), 4))
			.extracting(each -> each.candidate().entrant())
			.containsExactly("alice/pc/a2");
	}

	private static final BiPredicate<Candidate, List<AutoJoins.Taken>> ALL_FIT = (candidate, taken) -> true;

	private static AutoJoins.Taken drawOne(List<Candidate> candidates, BiPredicate<Candidate, List<AutoJoins.Taken>> fits,
			AutoJoinPick pick, Map<String, AutoJoins.Turn> last) {
		return draw(candidates, List.of(), 1, Set.of(), fits, pick, last, 1).getFirst();
	}

	/** A draw in which every client picks the same way and orders its engines as the candidates come. */
	private static List<AutoJoins.Taken> draw(List<Candidate> candidates, List<Slot> slots, int open, Set<String> users,
			BiPredicate<Candidate, List<AutoJoins.Taken>> fits, AutoJoinPick pick, Map<String, AutoJoins.Turn> last, long seed) {
		Map<String, List<String>> order = new HashMap<>();
		candidates.forEach(candidate -> order.computeIfAbsent(candidate.client(), client -> new ArrayList<>())
			.add(candidate.engine()));
		Map<String, Integer> entries = users.stream().collect(Collectors.toMap(user -> user, user -> 1));
		return AutoJoins.draw(List.of(), candidates, slots, open, entries, fits, ALL_FIT, client -> pick,
				client -> order.getOrDefault(client, List.of()), last, seed);
	}

	/** A draw of fillers and candidates into open slots alone, every client picking its first that fits. */
	private static List<AutoJoins.Taken> share(List<Candidate> fillers, List<Candidate> candidates, int open,
			Map<String, Integer> entries, BiPredicate<Candidate, List<AutoJoins.Taken>> fits, long seed) {
		Map<String, List<String>> order = new HashMap<>();
		candidates.forEach(candidate -> order.computeIfAbsent(candidate.client(), client -> new ArrayList<>())
			.add(candidate.engine()));
		return AutoJoins.draw(fillers, candidates, List.of(), open, entries, fits, fits, client -> AutoJoinPick.FIRST,
				client -> order.getOrDefault(client, List.of()), Map.of(), seed);
	}

	/** {@code count} engines of one user on one client. */
	private static List<Candidate> engines(String user, int count) {
		return IntStream.range(0, count).mapToObj(index -> candidate(user, "pc", "e" + index)).toList();
	}

	/** How many engines each user got. */
	private static Map<String, Long> perUser(List<AutoJoins.Taken> taken) {
		return taken.stream().collect(Collectors.groupingBy(each -> each.candidate().user(), Collectors.counting()));
	}

	private static Candidate candidate(String user, String machine, String engine) {
		return new Candidate(user, user + "/" + machine, engine, engine + " 1", engine + " 1");
	}

	private static AutoJoin criteria(List<Variant> variants, Integer min, Integer max, Integer multiPv, List<String> formats,
			Integer games, List<String> owners) {
		return new AutoJoin(variants, min, max, multiPv, null, formats, games, owners);
	}

	private static AutoJoin withPonder(AutoJoin.Ponder ponder) {
		return new AutoJoin(null, null, null, null, ponder, null, null, null);
	}

	private static TournamentSettings withTime(long initialMs, long incrementMs) {
		return new TournamentSettings("Blitz", Format.ROUND_ROBIN, initialMs, incrementMs, 2, true, null, List.of(), 4, null,
				null).withDefaults(new TournamentProperties(64));
	}
}
