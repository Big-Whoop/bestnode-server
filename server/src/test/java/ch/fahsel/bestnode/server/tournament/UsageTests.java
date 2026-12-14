package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Footprint;
import ch.fahsel.bestnode.protocol.Limits;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** What a game costs a client and whether games fit its hard limits (F22, ADR 0035). */
class UsageTests {

	private static final UUID TOURNAMENT = UUID.randomUUID();

	private static final Footprint SF = new Footprint(1, 290);

	private static final Footprint OBSIDIAN = new Footprint(4, 4_200);

	/** a: 16 threads, 64 GB, 25 % auto-join; everyone else: plenty. */
	private final Usage usage = new Usage(client -> Optional.of(client.equals("a") ? new Limits(16, 65_536, 25)
			: new Limits(1024, 1_048_576, 100)));

	@Test
	void theEarliestHeldGameCountsForEveryTournamentTheOthersForTheirOwn() {
		UUID other = UUID.randomUUID();
		for (int game = 0; game < 14; game++) {
			usage.add(List.of(seat("a", "sf" + game, SF)), false);
		}
		// a has two threads left; two games between a and b wait for b
		usage.hold(TOURNAMENT, List.of(seat("a", "first", SF), seat("b", "busy", SF)), false);
		usage.hold(TOURNAMENT, List.of(seat("a", "second", SF), seat("b", "busy", SF)), false);

		assertThat(usage.fits(List.of(seat("a", "later", SF)), false)).as("a later game of the tournament").isFalse();
		assertThat(usage.fits(List.of(seat(other, "a", "later", SF)), false)).as("of another tournament").isTrue();
		assertThat(usage.fits(List.of(seat(other, "a", "later", new Footprint(2, 290))), false))
			.as("not with the first held game's thread")
			.isFalse();
		assertThat(usage.fits(List.of(seat("b", "elsewhere", SF)), false)).as("b has plenty").isTrue();
	}

	@Test
	void aLaterHeldGameKeepsItsEntriesReservationsForOtherTournaments() {
		UUID other = UUID.randomUUID();
		for (int game = 0; game < 13; game++) {
			usage.add(List.of(seat("a", "sf" + game, SF)), false);
		}
		usage.reserve(seat("a", "idle", SF));
		usage.hold(TOURNAMENT, List.of(seat("a", "first", SF), seat("b", "busy", SF)), false);
		usage.hold(TOURNAMENT, List.of(seat("a", "idle", SF), seat("b", "busy", SF)), false);

		assertThat(usage.fits(List.of(seat(other, "a", "later", new Footprint(2, 290))), false))
			.as("the idle entry's thread stays its own")
			.isFalse();
		assertThat(usage.fits(List.of(seat(other, "a", "later", SF)), false)).isTrue();
	}

	@Test
	void aHeldGameTakesThePlaceOfItsEntriesReservations() {
		for (int game = 0; game < 14; game++) {
			usage.add(List.of(seat("a", "sf" + game, SF)), false);
		}
		usage.reserve(seat("a", "waits", SF));
		usage.hold(TOURNAMENT, List.of(seat("a", "waits", SF), seat("b", "busy", SF)), false);

		assertThat(usage.fits(List.of(seat("a", "later", SF)), false)).as("the 16th thread, not counted twice").isTrue();
	}

	@Test
	void aSeatCostsItsFootprint() {
		assertThat(Usage.cost(List.of(seat("a", "sf", SF), seat("b", "obsidian", OBSIDIAN)), false))
			.isEqualTo(Map.of("a", SF, "b", OBSIDIAN));
	}

	@Test
	void twoSeatsOfOneClientSumTheirMemoryAndTheirThreadsOnlyWithPondering() {
		List<Usage.Seat> own = List.of(seat("a", "sf", SF), seat("a", "obsidian", OBSIDIAN));

		assertThat(Usage.cost(own, false)).isEqualTo(Map.of("a", new Footprint(4, 4_490)));
		assertThat(Usage.cost(own, true)).isEqualTo(Map.of("a", new Footprint(5, 4_490)));
	}

	@Test
	void aGameThatExactlyFitsStartsAndOneThreadMoreDoesNot() {
		for (int game = 0; game < 15; game++) {
			usage.add(List.of(seat("a", "sf" + game, SF), seat("b", "x" + game, SF)), false);
		}
		assertThat(usage.used("a")).isEqualTo(new Footprint(15, 15 * 290));

		assertThat(usage.fits(List.of(seat("a", "sf15", SF), seat("b", "y", SF)), false)).as("the 16th thread").isTrue();
		assertThat(usage.fits(List.of(seat("a", "sf15", new Footprint(2, 290)), seat("b", "y", SF)), false)).isFalse();
		assertThat(usage.games("a")).isEqualTo(15);
	}

	@Test
	void aGameThatExactlyFitsTheMemoryStartsAndOneMbMoreDoesNot() {
		usage.add(List.of(seat("a", "big", new Footprint(1, 65_000))), false);

		assertThat(usage.fits(List.of(seat("a", "sf", new Footprint(1, 536))), false)).isTrue();
		assertThat(usage.fits(List.of(seat("a", "sf", new Footprint(1, 537))), false)).isFalse();
	}

	@Test
	void autoJoinedSeatsAlsoStayWithinTheShareWhileOthersUseTheRest() {
		// the share of a: 4 threads, 16384 MB
		usage.add(List.of(auto("a", "obsidian", OBSIDIAN)), false);

		assertThat(usage.fits(List.of(auto("a", "sf", SF)), false)).as("a fifth auto-joined thread").isFalse();
		assertThat(usage.fits(List.of(seat("a", "sf", SF)), false)).as("an entry by hand uses the rest").isTrue();
		assertThat(usage.autoUsed("a")).isEqualTo(OBSIDIAN);
	}

	@Test
	void reservationsKeepRoomForTheNextGameOfEveryIdleEntry() {
		// an expensive entry waits for its next game: its four threads stay free for it
		usage.reserve(seat("a", "obsidian", OBSIDIAN));
		for (int game = 0; game < 12; game++) {
			assertThat(usage.fits(List.of(seat("a", "sf" + game, SF)), false)).isTrue();
			usage.add(List.of(seat("a", "sf" + game, SF)), false);
		}

		assertThat(usage.fits(List.of(seat("a", "sf12", SF)), false)).as("the obsidian's reservation").isFalse();
		assertThat(usage.fits(List.of(seat("a", "obsidian", OBSIDIAN)), false)).as("its own reservation").isTrue();
		usage.add(List.of(seat("a", "obsidian", OBSIDIAN)), false);
		assertThat(usage.used("a").threads()).isEqualTo(16);
	}

	@Test
	void autoJoinedReservationsCountAgainstTheShare() {
		usage.reserve(auto("a", "obsidian", OBSIDIAN));

		assertThat(usage.fits(List.of(auto("a", "sf", SF)), false)).isFalse();
		assertThat(usage.fits(List.of(seat("a", "sf", SF)), false)).isTrue();
	}

	@Test
	void admissionNeedsOneGamePerEntryWithinTheLimitsAndTheShare() {
		Limits limits = new Limits(16, 65_536, 25);

		assertThat(Usage.admission("a", limits, List.of(seat("a", "o1", OBSIDIAN), seat("a", "o2", OBSIDIAN),
				seat("a", "o3", OBSIDIAN), seat("a", "o4", OBSIDIAN)))).isEmpty();
		assertThat(Usage.admission("a", limits, List.of(seat("a", "o1", OBSIDIAN), seat("a", "o2", OBSIDIAN),
				seat("a", "o3", OBSIDIAN), seat("a", "o4", OBSIDIAN), seat("a", "sf", SF))))
			.contains("a cannot carry one more game per entry: its entries need 17 threads and 17090 MB, its limits are "
					+ "16 threads and 65536 MB");
		assertThat(Usage.admission("a", limits, List.of(auto("a", "o1", OBSIDIAN), auto("a", "sf", SF))))
			.contains("a cannot carry one more game per auto-joined entry: they need 5 threads and 4490 MB, its auto-join "
					+ "share is 4 threads and 16384 MB");
	}

	@Test
	void countsTheGamesOfOneEngineThatFit() {
		assertThat(Usage.gamesThatFit(SF, new Footprint(16, 46_000))).isEqualTo(16);
		assertThat(Usage.gamesThatFit(OBSIDIAN, new Footprint(16, 11_500))).isEqualTo(2);
		assertThat(Usage.gamesThatFit(OBSIDIAN, new Footprint(0, 0))).isZero();
	}

	private static Usage.Seat seat(String client, String engine, Footprint footprint) {
		return seat(TOURNAMENT, client, engine, footprint);
	}

	private static Usage.Seat seat(UUID tournament, String client, String engine, Footprint footprint) {
		return new Usage.Seat(new EntryKey(tournament, client + "/" + engine), client, footprint, false);
	}

	private static Usage.Seat auto(String client, String engine, Footprint footprint) {
		return new Usage.Seat(new EntryKey(TOURNAMENT, client + "/" + engine), client, footprint, true);
	}
}
