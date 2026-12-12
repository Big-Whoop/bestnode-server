package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.UciOption;
import java.util.Optional;

/** Whether an engine can play under a tournament's MultiPV and Ponder settings (ADR 0012). */
final class Capabilities {

	private Capabilities() {
	}

	/** What the engine lacks for these settings, in words, or empty when it can play. */
	static Optional<String> lack(EngineDescription engine, TournamentSettings settings) {
		if (settings.multiPv() >= 2) {
			Long max = multiPvMax(engine);
			if (max == null) {
				return Optional.of("the engine has no MultiPV option");
			}
			if (max < settings.multiPv()) {
				return Optional.of("the engine offers MultiPV up to " + max + ", the tournament needs " + settings.multiPv());
			}
		}
		if (settings.ponder() && !ponders(engine)) {
			return Optional.of("the engine has no Ponder option");
		}
		return Optional.empty();
	}

	/** The largest MultiPV the engine offers, or {@code null} without the option. */
	static Long multiPvMax(EngineDescription engine) {
		return engine.options()
			.stream()
			.filter(option -> option instanceof UciOption.Spin && option.name().equalsIgnoreCase("MultiPV"))
			.map(option -> ((UciOption.Spin) option).max())
			.findFirst()
			.orElse(null);
	}

	/** Whether the engine has the Ponder option. */
	static boolean ponders(EngineDescription engine) {
		return engine.options()
			.stream()
			.anyMatch(option -> option instanceof UciOption.Check && option.name().equalsIgnoreCase("Ponder"));
	}
}
