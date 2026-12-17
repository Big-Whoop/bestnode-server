package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.server.i18n.Text;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The problems of a time control, which the protocol's {@link TimeControl#problem} names in English, as texts of the
 * language files (F48). A problem this table does not know is shown as the protocol says it.
 */
final class TimeControlTexts {

	private record Known(Pattern problem, String key, List<String> params) {
	}

	private static final List<Known> KNOWN = List.of(
			new Known(Pattern.compile("between 100 ms and 10 min"), "server.timeControl.moveTime", List.of()),
			new Known(Pattern.compile("1 to (\\d+) stages"), "server.timeControl.stages", List.of("max")),
			new Known(Pattern.compile("no empty stage"), "server.timeControl.emptyStage", List.of()),
			new Known(Pattern.compile("only the last stage may run to the end of the game"), "server.timeControl.lastStage",
					List.of()),
			new Known(Pattern.compile("between 1 and (\\d+)"), "server.timeControl.moves", List.of("max")),
			new Known(Pattern.compile("between 1 s and 6 h for the first stage"), "server.timeControl.firstStage", List.of()),
			new Known(Pattern.compile("between 0 and 6 h"), "server.timeControl.stage", List.of()),
			new Known(Pattern.compile("between 0 and 60 s"), "server.timeControl.increment", List.of()));

	private TimeControlTexts() {
	}

	/** The field a problem of {@link TimeControl#problem} names: what comes before its colon. */
	static String field(String problem) {
		return problem.substring(0, problem.indexOf(':'));
	}

	/** The reason of a problem of {@link TimeControl#problem}, after its field, as a text. */
	static Text reason(String problem) {
		String reason = problem.substring(problem.indexOf(':') + 2);
		for (Known known : KNOWN) {
			Matcher matcher = known.problem().matcher(reason);
			if (matcher.matches()) {
				Object[] pairs = new Object[known.params().size() * 2];
				for (int i = 0; i < known.params().size(); i++) {
					pairs[2 * i] = known.params().get(i);
					pairs[2 * i + 1] = matcher.group(i + 1);
				}
				return Text.of(known.key(), pairs);
			}
		}
		return Text.of("server.problem", "problem", reason);
	}
}
