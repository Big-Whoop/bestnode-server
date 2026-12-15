package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.UciOption;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Player;
import java.util.Optional;

/** Whether an engine can play under a tournament's MultiPV, Ponder, variant and time control settings (ADR 0012, F14, F35). */
final class Capabilities {

	private Capabilities() {
	}

	/** What the engine lacks for these settings, in words, or empty when it can play. */
	static Optional<String> lack(Player player, TournamentSettings settings) {
		EngineDescription engine = player.engine();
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
		if (settings.variant() == Variant.CHESS960) {
			if (!chess960(engine)) {
				return Optional.of("the engine has no UCI_Chess960 option");
			}
			if (!player.knowsVariants()) {
				return Optional.of("the client is too old for Chess960 (protocol 0." + Variant.SINCE_MINOR + " needed)");
			}
		}
		if (!settings.timeControl().isFischer() && !player.knowsTimeControls()) {
			// F35: odds keep base plus increment, which an older client plays
			return Optional.of("the client is too old for this time control (protocol 0." + TimeControl.SINCE_MINOR
					+ " needed)");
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

	/** Whether the engine has the UCI_Chess960 option (F14). */
	static boolean chess960(EngineDescription engine) {
		return engine.options()
			.stream()
			.anyMatch(option -> option instanceof UciOption.Check && option.name().equalsIgnoreCase("UCI_Chess960"));
	}

	/** Whether the engine has the Ponder option. */
	static boolean ponders(EngineDescription engine) {
		return engine.options()
			.stream()
			.anyMatch(option -> option instanceof UciOption.Check && option.name().equalsIgnoreCase("Ponder"));
	}
}
