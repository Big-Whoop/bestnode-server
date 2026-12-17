package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The frozen periods of the rankings in PostgreSQL (F51). Uses periods of 1990, long before any test's games. */
@SpringBootTest
class PeriodStoreTests {

	private static final Instant FROZEN = Instant.parse("1990-04-01T00:00:10Z");

	@Autowired
	PeriodStore store;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.register(registry);
	}

	@Test
	void keepsAFrozenPeriodWithItsRowsAsTheyWereAndReadsWinsAndPodiums() {
		Period march = Period.of(Period.Kind.MONTH, "1990-03");
		Period february = Period.of(Period.Kind.MONTH, "1990-02");
		var first = row(1, 9001, "u1/pc/sf", 40.0, 24, false);
		var second = row(2, 9002, "u2/pc/lc0", -10.0, 22, false);
		var provisional = row(3, 9003, "u3/pc/new", -30.0, 4, true);
		var apart = row(null, 9004, "u4/pc/far", null, 2, true);
		var users = List.of(new Rankings.UserRow(1, "u1", 9001, 40.0, 20.0, false, "SF"),
				new Rankings.UserRow(2, "u2", 9002, -10.0, 20.0, false, "Lc0"));
		store.freeze(Variant.STANDARD, march,
				new Rankings.Ranking(march.end(), List.of(first, second, provisional, apart), users, List.of()), FROZEN)
			.block(Duration.ofSeconds(10));
		store.freeze(Variant.STANDARD, february, new Rankings.Ranking(february.end(),
				List.of(row(1, 9002, "u2/pc/lc0", 15.0, 20, false), row(2, 9001, "u1/pc/sf", -15.0, 20, false)),
				List.of(), List.of()), FROZEN)
			.block(Duration.ofSeconds(10));

		store.freeze(Variant.STANDARD, march, new Rankings.Ranking(march.end(), List.of(second), List.of(), List.of()),
				FROZEN.plusSeconds(60))
			.block(Duration.ofSeconds(10));

		PeriodStore.Frozen frozen = store.frozen(Variant.STANDARD, march).block(Duration.ofSeconds(10));
		assertThat(frozen.frozenAt()).isEqualTo(FROZEN);
		assertThat(frozen.setups()).containsExactly(first, second, provisional, apart);
		assertThat(frozen.users()).isEqualTo(users);
		assertThat(store.frozen(Variant.CHESS960, march).blockOptional(Duration.ofSeconds(10))).isEmpty();
		assertThat(store.frozen(Variant.STANDARD, Period.of(Period.Kind.MONTH, "1990-01"))
			.blockOptional(Duration.ofSeconds(10))).isEmpty();

		assertThat(store.frozenKeys(Variant.STANDARD, Period.Kind.MONTH).collectList().block(Duration.ofSeconds(10)))
			.contains("1990-02", "1990-03");
		assertThat(store.finished(Variant.STANDARD, Period.Kind.MONTH)
			.filter(period -> period.from().getYear() == 1990)
			.collectList()
			.block(Duration.ofSeconds(10))).extracting(Period::key).containsExactly("1990-03", "1990-02");
		assertThat(store.wins(Variant.STANDARD)
			.filter(win -> win.period().from().getYear() == 1990)
			.collectList()
			.block(Duration.ofSeconds(10))).containsExactly(new PeriodStore.Win(9001, march),
					new PeriodStore.Win(9002, february));
		assertThat(store.podiums(Variant.STANDARD, 9001).collectList().block(Duration.ofSeconds(10)))
			.containsExactly(new PeriodStore.Placed(march, 1, 40.0, 20.0, 24),
					new PeriodStore.Placed(february, 2, -15.0, 20.0, 20));
		assertThat(store.podiums(Variant.STANDARD, 9003).collectList().block(Duration.ofSeconds(10)))
			.as("third but provisional: no podium")
			.isEmpty();

		var summary = RankingController.summary(frozen, true, FROZEN);
		assertThat(summary.setups()).isEqualTo(2);
		assertThat(summary.podium()).containsExactly(first, second);
		assertThat(summary.winner().user()).isEqualTo("u1");
		assertThat(summary.period().previous()).isEqualTo("1990-02");
		assertThat(summary.period().next()).isEqualTo("1990-04");
	}

	private static Rankings.SetupRow row(Integer place, long id, String setup, Double elo, int games,
			boolean provisional) {
		Rankings.Parts parts = Rankings.Parts.of(setup);
		return new Rankings.SetupRow(place, id, setup, parts.user(), parts.client(), parts.engine(), "Ryzen box",
				"SF 17", "AMD Ryzen 9 7950X", 16L, 1024L, elo, elo == null ? null : 20.0, games, 0.5, provisional,
				place != null, Instant.parse("1990-03-20T10:00:00Z"), "SF");
	}
}
