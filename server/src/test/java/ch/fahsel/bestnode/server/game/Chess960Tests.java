package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fahsel.bestnode.protocol.Notation;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class Chess960Tests {

	@Test
	void numbersTheKnownPositions() {
		assertThat(Chess960.backRank(518)).isEqualTo("RNBQKBNR");
		assertThat(Chess960.backRank(0)).isEqualTo("BBQNNRKR");
		assertThat(Chess960.backRank(959)).isEqualTo("RKRNNQBB");
		assertThat(Chess960.startFen(518)).isEqualTo(Notation.START_FEN);
	}

	@Test
	void everyNumberIsALegalArrangementThatMapsBack() {
		Set<String> ranks = new HashSet<>();
		for (int number = 0; number < Chess960.POSITIONS; number++) {
			String rank = Chess960.backRank(number);
			ranks.add(rank);
			int king = rank.indexOf('K');
			assertThat(rank.indexOf('R')).isLessThan(king);
			assertThat(rank.lastIndexOf('R')).isGreaterThan(king);
			assertThat(rank.indexOf('B') % 2).isNotEqualTo(rank.lastIndexOf('B') % 2);
			assertThat(rank.chars().sorted().toArray()).isEqualTo("BBKNNQRR".chars().toArray());
			assertThat(Chess960.number(Chess960.startFen(number))).contains(number);
		}
		assertThat(ranks).hasSize(Chess960.POSITIONS);
	}

	@Test
	void readsShredderRightsAndNothingElse() {
		assertThat(Chess960.number("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w HAha - 0 1")).contains(518);
		assertThat(Chess960.number("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1")).isEmpty();
		assertThat(Chess960.number("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w Kkq - 0 1")).isEmpty();
		assertThat(Chess960.number("nonsense")).isEmpty();
		assertThatThrownBy(() -> Chess960.backRank(960)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void dfrcStartFensAndNumberPairsAreInverseForAllPairs() {
		for (int white = 0; white < Chess960.POSITIONS; white++) {
			for (int black = 0; black < Chess960.POSITIONS; black++) {
				assertThat(Chess960.dfrcNumbers(Chess960.dfrcStartFen(white, black)))
					.contains(new Chess960.Dfrc(white, black));
			}
			assertThat(Chess960.dfrcStartFen(white, white)).isEqualTo(Chess960.startFen(white));
		}
	}

	@Test
	void readsDfrcPairsWithShredderRightsAndNothingLater() {
		assertThat(Chess960.dfrcNumbers("bbqnnrkr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"))
			.contains(new Chess960.Dfrc(518, 0));
		assertThat(Chess960.dfrcNumbers("bbqnnrkr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w HAhf - 0 1"))
			.contains(new Chess960.Dfrc(518, 0));
		assertThat(Chess960.dfrcNumbers("bbqnnrkr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w HAha - 0 1")).isEmpty();
		assertThat(Chess960.dfrcNumbers("bbqnnrkr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1")).isEmpty();
		assertThat(Chess960.dfrcNumbers("bbqnnrkr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQ - 0 1")).isEmpty();
		assertThat(Chess960.dfrcNumbers("bbqnnrkR/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")).isEmpty();
		assertThat(Chess960.dfrcNumbers("nonsense")).isEmpty();
		assertThat(new Chess960.Dfrc(518, 312)).hasToString("518/312");
	}
}
