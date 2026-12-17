package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.i18n.Text;

import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.UciOption;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Player;
import java.util.Optional;

/** Whether an engine can play under a tournament's MultiPV, Ponder, variant and time control settings (ADR 0012, F14, F35). */
final class Capabilities {

	/** The keys of what an engine or its client lacks; a refusal names the engine with them. */
	static final String KEYS = "server.capabilities.";

	private Capabilities() {
	}

	/** What the engine lacks for these settings, in words, or empty when it can play. */
	static Optional<Text> lack(Player player, TournamentSettings settings) {
		EngineDescription engine = player.engine();
		if (settings.multiPv() >= 2) {
			Long max = multiPvMax(engine);
			if (max == null) {
				return Optional.of(Text.of("server.capabilities.noMultiPv"));
			}
			if (max < settings.multiPv()) {
				return Optional.of(Text.of("server.capabilities.multiPvUpTo", "max", max, "multiPv", settings.multiPv()));
			}
		}
		if (settings.ponder() && !ponders(engine)) {
			return Optional.of(Text.of("server.capabilities.noPonder"));
		}
		if (settings.variant() == Variant.CHESS960) {
			if (!chess960(engine)) {
				return Optional.of(Text.of("server.capabilities.noChess960"));
			}
			if (!player.knowsVariants()) {
				return Optional.of(Text.of("server.capabilities.oldForChess960", "sinceMinor", Variant.SINCE_MINOR));
			}
		}
		if (!settings.timeControl().isFischer() && !player.knowsTimeControls()) {
			// F35: odds keep base plus increment, which an older client plays
			return Optional.of(Text.of("server.capabilities.oldForTimeControl", "sinceMinor", TimeControl.SINCE_MINOR));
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
