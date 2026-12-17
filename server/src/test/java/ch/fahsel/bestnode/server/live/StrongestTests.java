package ch.fahsel.bestnode.server.live;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The order of the site's strongest games (F49). */
class StrongestTests {

	private static final Instant T = Instant.parse("2026-12-17T12:00:00Z");

	@Test
	void ordersByTheStrongerSideThenTheWeakerThenTheEarlierStart() {
		Strongest.Game leader = game("leader", 1, 9, 30);
		Strongest.Game second = game("second", 2, 3, 0);
		Strongest.Game secondEarlier = game("second earlier", 3, 2, -10);
		Strongest.Game secondLater = game("second later", 2, 3, 10);
		Strongest.Game unrankedOpponent = game("unranked opponent", 2, null, 0);
		Strongest.Game last = game("last", 7, 8, 0);

		List<String> order = Stream.of(last, secondLater, unrankedOpponent, second, leader, secondEarlier)
			.sorted(Strongest.ORDER)
			.map(Strongest.Game::round)
			.toList();

		assertThat(order).containsExactly("leader", "second earlier", "second", "second later", "unranked opponent",
				"last");
	}

	@Test
	void aGameIsAsStrongAsItsStrongerSide() {
		assertThat(game("g", 5, 2, 0).best()).isEqualTo(2);
		assertThat(game("g", 5, 2, 0).worst()).isEqualTo(5);
		assertThat(game("g", null, null, 0).best()).isEqualTo(Integer.MAX_VALUE);
	}

	private static Strongest.Game game(String label, Integer white, Integer black, int startSeconds) {
		return new Strongest.Game(UUID.randomUUID(), UUID.randomUUID(), "Cup", label, T.plusSeconds(startSeconds), false,
				new Strongest.Side("w/" + label, "W", "w", white, false),
				new Strongest.Side("b/" + label, "B", "b", black, false));
	}
}
