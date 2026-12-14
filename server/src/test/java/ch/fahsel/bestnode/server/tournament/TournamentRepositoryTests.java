package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

/** Tournaments survive a restart of the server: stored, loaded, and an interrupted game played again. */
@SpringBootTest
class TournamentRepositoryTests {

	private static final Instant T0 = Instant.parse("2026-12-12T10:00:00Z");

	@Autowired
	TournamentRepository repository;

	@Autowired
	JsonMapper json;

	@Test
	void settingsStoredBeforeRoundModesPlayWithAvailableOpponents() {
		// The settings column as F04 to F06 wrote it, without roundMode (F11).
		String stored = """
				{"name":"Old","format":"round-robin","initialMs":60000,"incrementMs":1000,"multiPv":1,"ponder":false,
				 "access":"open","allowedClients":[],"maxEntrants":null,"absentTimeoutMs":600000,"startFens":[],
				 "overtimeMs":0}""";

		TournamentSettings old = json.readValue(stored, TournamentSettings.class);

		assertThat(old.roundMode()).isNull();
		assertThat(old.roundByRound()).isFalse();
		TournamentSettings current = json.readValue(json.writeValueAsString(
				old.withDefaults(new TournamentProperties(64, 10_000))), TournamentSettings.class);
		assertThat(current.roundMode()).isEqualTo(RoundMode.ROUND_BY_ROUND);
		assertThat(json.writeValueAsString(current)).contains("\"roundMode\":\"round-by-round\"")
			.as("F12 reads them and writes them no more")
			.doesNotContain("absentTimeoutMs", "overtimeMs");
	}

	@Test
	void aDoubleRoundRobinStoredBeforeF17ReadsAsRoundRobinWithTwoGamesPerEncounter() {
		String stored = """
				{"name":"Old double","format":"double-round-robin","initialMs":60000,"incrementMs":1000,"multiPv":1,
				 "ponder":false,"startFens":[],"roundMode":"round-by-round"}""";

		TournamentSettings old = json.readValue(stored, TournamentSettings.class);

		assertThat(old.format()).isEqualTo(Format.ROUND_ROBIN);
		assertThat(old.encounterGames()).isEqualTo(2);
		assertThat(old.cycleCount()).isEqualTo(1);
		assertThat(json.writeValueAsString(old.withDefaults(new TournamentProperties(64, 10_000))))
			.contains("\"format\":\"round-robin\"", "\"gamesPerEncounter\":2", "\"cycles\":1")
			.doesNotContain("double-round-robin");
		assertThat(Berger.pairings(List.of("a", "b"), old)).as("the schedule of F04")
			.extracting(Pairing::label, Pairing::white)
			.containsExactly(org.assertj.core.groups.Tuple.tuple("1.1.1", "a"), org.assertj.core.groups.Tuple.tuple("1.1.2", "b"));
	}

	@Test
	void newTournamentsAreRatedUnlessTheySayOtherwiseAndOldOnesAreNot() {
		String stored = """
				{"name":"Old","format":"round-robin","initialMs":60000,"incrementMs":1000,"multiPv":1,"ponder":false}""";

		TournamentSettings old = json.readValue(stored, TournamentSettings.class);
		TournamentSettings created = json.readValue(stored.replace("}", ",\"roundMode\":\"round-by-round\"}"),
				TournamentSettings.class).withDefaults(new TournamentProperties(64, 10_000));
		TournamentSettings unrated = json.readValue(stored.replace("}", ",\"rated\":false}"), TournamentSettings.class)
			.withDefaults(new TournamentProperties(64, 10_000));

		assertThat(old.countsForRankings()).as("stored before F18").isFalse();
		assertThat(created.countsForRankings()).isTrue();
		assertThat(json.writeValueAsString(created)).contains("\"rated\":true");
		assertThat(unrated.countsForRankings()).isFalse();
	}

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.register(registry);
	}

	@Test
	void theQueueAndARefusedStartFromItAreStored() {
		UUID id = UUID.randomUUID();
		var settings = new TournamentSettings("Queued " + id, null, null, null, null, null, null, List.of(), 2, null, null)
			.withDefaults(new TournamentProperties(64, 10_000));
		var queued = new Tournament(id, settings, TournamentStatus.REGISTERING, T0, null, null, List.of(), List.of(), null,
				null, List.of(), List.of(), T0.plusSeconds(5), null);

		repository.write(List.of(new Effects.SaveTournament(queued))).block(Duration.ofSeconds(10));
		assertThat(load(id).queuedAt()).isEqualTo(T0.plusSeconds(5));
		assertThat(load(id).queueRefusal()).isNull();

		var refusal = new Tournament.QueueRefusal(T0.plusSeconds(60), "a tournament needs at least 2 entries to start");
		repository.write(List.of(new Effects.SaveTournament(queued.withQueueRefusal(refusal))))
			.block(Duration.ofSeconds(10));
		assertThat(load(id).queuedAt()).isNull();
		assertThat(load(id).queueRefusal()).isEqualTo(refusal);

		repository.write(List.of(new Effects.SaveTournament(queued.withQueuedAt(T0.plusSeconds(90)))))
			.block(Duration.ofSeconds(10));
		assertThat(load(id).queuedAt()).isEqualTo(T0.plusSeconds(90));
		assertThat(load(id).queueRefusal()).isNull();
	}

	private Tournament load(UUID id) {
		return repository.load()
			.block(Duration.ofSeconds(10))
			.stream()
			.filter(candidate -> candidate.id().equals(id))
			.findFirst()
			.orElseThrow();
	}

	@Test
	void loadsWhatWasStoredAndPlaysTheInterruptedGameAgain() {
		UUID id = UUID.randomUUID();
		TournamentSettings settings = new TournamentSettings("Restart " + id, Format.DOUBLE_ROUND_ROBIN, 30_000L, 0L, 2,
				true, null, null, 4, List.of(Notation.START_FEN), RoundMode.AVAILABLE_OPPONENTS);
		var a = new Entry("a", "sf", "A 1.0", 1, Entry.Status.ACTIVE, null, null, T0, null);
		// joined by itself (F21)
		var b = new Entry("b", "lc0", null, 2, Entry.Status.ACTIVE, null, null, T0, null, true);
		var c = new Entry("c", null, "C 2.0", 3, Entry.Status.WITHDRAWN, "absent", T0.plusSeconds(5), T0, null);
		var played = new Pairing(1, 1, 1, "a/sf", "b/lc0", Notation.START_FEN, Pairing.Status.PLAYED, Outcome.WHITE_WINS, "normal",
				UUID.randomUUID());
		var playing = new Pairing(1, 1, 2, "b/lc0", "a/sf", Notation.START_FEN, Pairing.Status.PLAYING, null, null,
				UUID.randomUUID());
		var tournament = new Tournament(id, settings, TournamentStatus.RUNNING, T0, T0.plusSeconds(1), null,
				List.of(a, b, c), List.of(played, playing));

		repository.write(List.of(new Effects.SaveTournament(tournament), new Effects.SaveEntry(id, a),
				new Effects.SaveEntry(id, b), new Effects.SaveEntry(id, c), new Effects.SavePairings(id, List.of(played, playing))))
			.block(Duration.ofSeconds(10));
		Tournament loaded = repository.load()
			.block(Duration.ofSeconds(10))
			.stream()
			.filter(candidate -> candidate.id().equals(id))
			.findFirst()
			.orElseThrow();

		assertThat(loaded).usingRecursiveComparison()
			.withComparatorForType((x, y) -> x.truncatedTo(ChronoUnit.MILLIS).compareTo(y.truncatedTo(ChronoUnit.MILLIS)),
					Instant.class)
			.isEqualTo(tournament);
		var restart = new Effects();
		var tournaments = new Tournaments(List.of(loaded), new TournamentProperties(64, 10_000),
				UUID::randomUUID, restart);
		TournamentView view = (TournamentView) tournaments.view(id).reply();
		assertThat(view.games()).extracting(Pairing::status)
			.containsExactly(Pairing.Status.PLAYED, Pairing.Status.PENDING);

		repository.write(restart.writes).block(Duration.ofSeconds(10));
		assertThat(repository.load().block(Duration.ofSeconds(10)))
			.filteredOn(candidate -> candidate.id().equals(id))
			.singleElement()
			.satisfies(again -> assertThat(again.pairings().get(1).status()).isEqualTo(Pairing.Status.PENDING));

		// An entry from before F09 bound to its engine: the entry and its pairings get the new entrant.
		var forfeit = new Pairing(2, 1, 1, "c", "a/sf", Notation.START_FEN, Pairing.Status.FORFEIT, Outcome.BLACK_WINS,
				null, null);
		repository.write(List.of(new Effects.SavePairings(id, List.of(forfeit)), new Effects.BindEntry(id, "c", c.bound("sf", "Stockfish"))))
			.block(Duration.ofSeconds(10));
		assertThat(repository.load().block(Duration.ofSeconds(10)))
			.filteredOn(candidate -> candidate.id().equals(id))
			.singleElement()
			.satisfies(again -> {
				assertThat(again.entry("c/sf")).hasValueSatisfying(entry -> assertThat(entry.engine()).isEqualTo("sf"));
				assertThat(again.entry("c")).isEmpty();
				assertThat(again.pairings().getLast().white()).isEqualTo("c/sf");
			});

		repository.write(List.of(new Effects.DeleteTournament(id))).block(Duration.ofSeconds(10));
		assertThat(repository.load().block(Duration.ofSeconds(10))).noneMatch(candidate -> candidate.id().equals(id));
	}
}
