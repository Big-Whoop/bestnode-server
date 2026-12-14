package ch.fahsel.bestnode.protocol;

import java.util.List;

/**
 * The engines a client offers, sent after the server's {@code hello}.
 *
 * @param engines the engines in the order of the client's configuration, each with what it reported in its UCI
 *        handshake and, since 0.13, its measured footprint
 * @param limits the client's hard limits (since 0.13; required)
 */
public record Engines(List<EngineDescription> engines, Limits limits) implements Message {

	public Engines {
		engines = engines == null ? List.of() : List.copyOf(engines);
	}
}
