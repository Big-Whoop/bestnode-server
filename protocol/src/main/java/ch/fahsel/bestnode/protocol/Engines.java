package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * The engines a client offers, sent after the server's {@code hello}.
 *
 * @param engines the engines in the order of the client's configuration, each with what it reported in its UCI
 *        handshake and, since 0.13, its measured footprint
 * @param limits the client's hard limits (since 0.13; required); with a pending lowering, the limits in force
 * @param lowering a pending lowering the client continues after a reconnect (since 0.17, F44), or {@code null}
 * @param processor the name of the processor the client runs on, as its system tells it, such as {@code AMD Ryzen 9
 *        7950X 16-Core Processor} (since 0.18, F46): part of what makes a setup in the rankings; {@code null} when the
 *        system does not tell it or the client is older
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Engines(List<EngineDescription> engines, Limits limits, Lowering lowering, String processor)
		implements Message {

	/** The first version whose clients send {@link #processor}. */
	public static final int PROCESSOR_SINCE_MINOR = 18;

	public Engines {
		engines = engines == null ? List.of() : List.copyOf(engines);
	}

	/** Engines and limits without a pending lowering. */
	public Engines(List<EngineDescription> engines, Limits limits) {
		this(engines, limits, null);
	}

	/** Engines, limits and a pending lowering, without a processor, as from a client before 0.18. */
	public Engines(List<EngineDescription> engines, Limits limits, Lowering lowering) {
		this(engines, limits, lowering, null);
	}
}
