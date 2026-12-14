package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.AutoJoin;
import ch.fahsel.bestnode.protocol.Variant;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** The criteria and the draw of auto-join (F21), as plain functions. */
class AutoJoinsTests {

	private static final AutoJoin ANY = new AutoJoin(null, null, null, null, null, null, null, null, null);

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
		assertThat(AutoJoins.mismatch(criteria(List.of(Variant.CHESS960), null, null, null, null, null, null, null), BLITZ,
				"alice")).contains("not a variant it plays");
		assertThat(AutoJoins.mismatch(criteria(List.of(Variant.STANDARD, Variant.CHESS960), null, null, null, null, null,
				null, null), BLITZ, "alice")).isEmpty();
	}

	@Test
	void theTimePerSideIsWithinTheRangeBoundsIncluded() {
		assertThat(AutoJoins.mismatch(criteria(null, 260, 260, null, null, null, null, null), BLITZ, "alice")).isEmpty();
		assertThat(AutoJoins.mismatch(criteria(null, 261, null, null, null, null, null, null), BLITZ, "alice"))
			.contains("a shorter time control than it plays");
		assertThat(AutoJoins.mismatch(criteria(null, null, 259, null, null, null, null, null), BLITZ, "alice"))
			.contains("a longer time control than it plays");
		// one millisecond beyond a bound is beyond it
		TournamentSettings longer = withTime(180_001L, 2_000L);
		assertThat(AutoJoins.mismatch(criteria(null, null, 260, null, null, null, null, null), longer, "alice"))
			.contains("a longer time control than it plays");
		TournamentSettings shorter = withTime(179_999L, 2_000L);
		assertThat(AutoJoins.mismatch(criteria(null, 260, null, null, null, null, null, null), shorter, "alice"))
			.contains("a shorter time control than it plays");
	}

	@Test
	void multiPvPonderFormatGamesAndOwners() {
		assertThat(AutoJoins.mismatch(criteria(null, null, null, 1, null, null, null, null), BLITZ, "alice"))
			.contains("more MultiPV lines than it searches");
		assertThat(AutoJoins.mismatch(criteria(null, null, null, 2, null, null, null, null), BLITZ, "alice")).isEmpty();
		assertThat(AutoJoins.mismatch(withPonder(AutoJoin.Ponder.OFF), BLITZ, "alice"))
			.contains("pondering, which it does not want");
		assertThat(AutoJoins.mismatch(withPonder(AutoJoin.Ponder.ON), BLITZ, "alice")).isEmpty();
		assertThat(AutoJoins.mismatch(withPonder(AutoJoin.Ponder.ANY), BLITZ, "alice")).isEmpty();
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, List.of("gauntlet"), null,
				null, null), BLITZ, "alice")).contains("not a format it plays");
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, List.of("round-robin"), null, null, null), BLITZ,
				"alice")).isEmpty();
		// 4 slots, round robin: 3 games per entry
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, null, 2, null, null), BLITZ, "alice"))
			.contains("more games than it plays in one tournament");
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, null, 3, null, null), BLITZ, "alice")).isEmpty();
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, null, null, null, List.of("bob")), BLITZ, "alice"))
			.contains("not a tournament of a user it joins");
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, null, null, null, List.of("bob")), BLITZ, null))
			.contains("not a tournament of a user it joins");
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, null, null, null, List.of("bob", "alice")), BLITZ,
				"alice")).isEmpty();
		assertThat(AutoJoins.mismatch(criteria(null, null, null, null, null, null, null, List.of()), BLITZ, "alice"))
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
	void theDrawGivesEachUserOneOpenSlotAndIsReproducibleFromItsSeed() {
		List<Candidate> candidates = List.of(candidate("bob", "pc", "sf"), candidate("bob", "pc", "lc0"),
				candidate("carol", "box", "sf"), candidate("dave", "pi", "sf"), candidate("erin", "mac", "sf"),
				candidate("frank", "nuc", "sf"));

		List<AutoJoins.Taken> first = AutoJoins.draw(candidates, List.of(), 3, Set.of("frank"), (candidate, taken) -> true,
				42);

		assertThat(first).hasSize(3).allSatisfy(taken -> assertThat(taken.slot()).isEqualTo(Entry.OPEN));
		assertThat(first).extracting(taken -> taken.candidate().user()).doesNotHaveDuplicates().doesNotContain("frank");
		// the same seed draws the same, whatever the order of the candidates
		assertThat(AutoJoins.draw(candidates.reversed(), List.of(), 3, Set.of("frank"), (candidate, taken) -> true, 42))
			.isEqualTo(first);
		// and over many seeds every user and engine gets its chance
		Set<String> drawn = IntStream.range(0, 200)
			.boxed()
			.flatMap(seed -> AutoJoins.draw(candidates, List.of(), 1, Set.of(), (candidate, taken) -> true, seed).stream())
			.map(taken -> taken.candidate().entrant())
			.collect(java.util.stream.Collectors.toSet());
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

		List<AutoJoins.Taken> taken = AutoJoins.draw(candidates, List.of(bobs, bobsSecond, daves), 5, Set.of(),
				(candidate, before) -> true, 7);

		assertThat(taken).extracting(AutoJoins.Taken::slot).containsExactly("slot-1", "slot-2", Entry.OPEN);
		assertThat(taken.subList(0, 2)).extracting(each -> each.candidate().user()).containsOnly("bob");
		// bob has his slots, so the open slot goes to carol alone
		assertThat(taken.get(2).candidate().user()).isEqualTo("carol");
	}

	@Test
	void theDrawSkipsAnEngineThatCannotJoinNextToThoseTaken() {
		List<Candidate> candidates = List.of(candidate("bob", "pc", "sf"), candidate("bob", "pc", "lc0"));
		List<Slot> slots = List.of(new Slot("slot-1", null, "bob"), new Slot("slot-2", null, "bob"));

		// bob's client lets only one of its engines play: the second slot stays empty
		List<AutoJoins.Taken> taken = AutoJoins.draw(candidates, slots, 0, Set.of(),
				(candidate, before) -> before.stream().noneMatch(each -> each.candidate().client().equals(candidate.client())),
				3);

		assertThat(taken).hasSize(1);
	}

	private static Candidate candidate(String user, String machine, String engine) {
		return new Candidate(user, user + "/" + machine, engine, engine + " 1", engine + " 1");
	}

	private static AutoJoin criteria(List<Variant> variants, Integer min, Integer max, Integer multiPv, List<String> formats,
			Integer games, Integer tournaments, List<String> owners) {
		return new AutoJoin(variants, min, max, multiPv, null, formats, games, tournaments, owners);
	}

	private static AutoJoin withPonder(AutoJoin.Ponder ponder) {
		return new AutoJoin(null, null, null, null, ponder, null, null, null, null);
	}

	private static TournamentSettings withTime(long initialMs, long incrementMs) {
		return new TournamentSettings("Blitz", Format.ROUND_ROBIN, initialMs, incrementMs, 2, true, null, List.of(), 4, null,
				null).withDefaults(new TournamentProperties(64));
	}
}
