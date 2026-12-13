package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Score;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** The shared cases in {@code adjudication-cases.json}, which the frontend tests run as well (F15). */
class AdjudicatorTests {

	record CasePly(Color color, int move, Integer score, boolean quiet) {
	}

	record Expected(Result result, String reason) {
	}

	record Case(String name, Adjudication rules, List<CasePly> plies, Expected verdict) {

		@Override
		public String toString() {
			return name;
		}
	}

	static Stream<Case> cases() throws IOException {
		try (InputStream in = AdjudicatorTests.class.getResourceAsStream("/adjudication-cases.json")) {
			List<Case> cases = JsonMapper.builder().build().readValue(in, new TypeReference<List<Case>>() {
			});
			return cases.stream();
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("cases")
	void decidesAsTheSharedCasesSay(Case example) {
		List<Adjudicator.Ply> plies = example.plies()
			.stream()
			.map(ply -> new Adjudicator.Ply(ply.color(), ply.move(), ply.score(), ply.quiet()))
			.toList();

		var verdict = Adjudicator.verdict(example.rules(), plies);

		if (example.verdict() == null) {
			assertThat(verdict).isEmpty();
		}
		else {
			assertThat(verdict).contains(new Adjudicator.Verdict(example.verdict().result(), example.verdict().reason()));
		}
	}

	@Test
	void countsAMateForTheMoverAboveAndAgainstItBelowEveryCentipawnValue() {
		assertThat(Adjudicator.score(analysis(new Score(null, 3, null)))).isEqualTo(Adjudicator.MATE);
		assertThat(Adjudicator.score(analysis(new Score(null, -2, null)))).isEqualTo(-Adjudicator.MATE);
		assertThat(Adjudicator.score(analysis(new Score(-35, null, Score.Bound.LOWER)))).isEqualTo(-35);
		assertThat(Adjudicator.score(analysis(null))).isNull();
		assertThat(Adjudicator.score(null)).isNull();
	}

	@Test
	void noRulesDecideNothing() {
		assertThat(Adjudicator.verdict(Adjudication.NONE,
				List.of(new Adjudicator.Ply(Color.BLACK, 500, -Adjudicator.MATE, true))))
			.isEmpty();
	}

	private static Analysis analysis(Score score) {
		return new Analysis(0, Color.WHITE,
				List.of(new AnalysisLine(1, 10, null, score, null, null, null, List.of("e2e4"), List.of("e4"))));
	}
}
