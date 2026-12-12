package ch.fahsel.bestnode.protocol;

import java.util.List;

/**
 * One engine of a client.
 *
 * @param name the name in the client's configuration, unique per client
 * @param idName what the engine reported as {@code id name}
 * @param idAuthor what the engine reported as {@code id author}
 * @param options the options the engine reported
 */
public record EngineDescription(String name, String idName, String idAuthor, List<UciOption> options) {

	public EngineDescription {
		options = options == null ? List.of() : List.copyOf(options);
	}
}
