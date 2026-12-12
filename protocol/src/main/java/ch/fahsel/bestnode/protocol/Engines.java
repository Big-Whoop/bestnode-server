package ch.fahsel.bestnode.protocol;

import java.util.List;

/**
 * The engines a client offers, sent after the server's {@code hello}.
 *
 * @param engines the engines, each with what it reported in its UCI handshake
 * @param limits how many of them may be loaded and busy at once, or {@code null} for {@link Limits#ONE_GAME}
 *        (since 0.5)
 */
public record Engines(List<EngineDescription> engines, Limits limits) implements Message {

	public Engines {
		engines = engines == null ? List.of() : List.copyOf(engines);
	}

	/** Engines without limits, as before 0.5. */
	public Engines(List<EngineDescription> engines) {
		this(engines, null);
	}

	/** The limits, or {@link Limits#ONE_GAME} when the client sent none. */
	public Limits limitsOrDefault() {
		return limits == null ? Limits.ONE_GAME : limits;
	}
}
