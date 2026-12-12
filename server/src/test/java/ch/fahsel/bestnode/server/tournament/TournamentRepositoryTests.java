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

/** Tournaments survive a restart of the server: stored, loaded, and an interrupted game played again. */
@SpringBootTest
class TournamentRepositoryTests {

	private static final Instant T0 = Instant.parse("2026-12-12T10:00:00Z");

	@Autowired
	TournamentRepository repository;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.register(registry);
	}

	@Test
	void loadsWhatWasStoredAndPlaysTheInterruptedGameAgain() {
		UUID id = UUID.randomUUID();
		TournamentSettings settings = new TournamentSettings("Restart " + id, Format.DOUBLE_ROUND_ROBIN, 30_000L, 0L, 2,
				true, Access.CLOSED, List.of("a", "b", "c"), 4, 120_000L, List.of(Notation.START_FEN));
		var a = new Entry("a", "A 1.0", 1, Entry.Status.ACTIVE, null, null, T0);
		var b = new Entry("b", null, 2, Entry.Status.ACTIVE, null, null, T0);
		var c = new Entry("c", "C 2.0", 3, Entry.Status.WITHDRAWN, "absent", T0.plusSeconds(5), T0);
		var played = new Pairing(1, 1, 1, "a", "b", Notation.START_FEN, Pairing.Status.PLAYED, Outcome.WHITE_WINS, "normal",
				UUID.randomUUID());
		var playing = new Pairing(1, 1, 2, "b", "a", Notation.START_FEN, Pairing.Status.PLAYING, null, null,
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
		var tournaments = new Tournaments(List.of(loaded), new TournamentProperties(Duration.ofMinutes(10), 64), Set.of(),
				UUID::randomUUID, restart);
		TournamentView view = (TournamentView) tournaments.view(id).reply();
		assertThat(view.games()).extracting(Pairing::status)
			.containsExactly(Pairing.Status.PLAYED, Pairing.Status.PENDING);

		repository.write(restart.writes).block(Duration.ofSeconds(10));
		assertThat(repository.load().block(Duration.ofSeconds(10)))
			.filteredOn(candidate -> candidate.id().equals(id))
			.singleElement()
			.satisfies(again -> assertThat(again.pairings().get(1).status()).isEqualTo(Pairing.Status.PENDING));

		repository.write(List.of(new Effects.DeleteTournament(id))).block(Duration.ofSeconds(10));
		assertThat(repository.load().block(Duration.ofSeconds(10))).noneMatch(candidate -> candidate.id().equals(id));
	}
}
