package ch.fahsel.bestnode.protocol;

import java.util.List;

/**
 * The engines a client offers, sent after the server's {@code hello}.
 *
 * @param engines the engines, each with what it reported in its UCI handshake
 */
public record Engines(List<EngineDescription> engines) implements Message {

	public Engines {
		engines = engines == null ? List.of() : List.copyOf(engines);
	}
}
