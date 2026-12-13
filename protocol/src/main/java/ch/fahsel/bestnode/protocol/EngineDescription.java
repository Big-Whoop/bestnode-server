package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * One engine of a client.
 *
 * @param name the name in the client's configuration, unique per client
 * @param idName what the engine reported as {@code id name}
 * @param idAuthor what the engine reported as {@code id author}
 * @param options the options the engine reported
 * @param autoJoin which tournaments the engine joins by itself, or {@code null} when it does not (since 0.11, F21)
 */
public record EngineDescription(String name, String idName, String idAuthor, List<UciOption> options,
		@JsonInclude(JsonInclude.Include.NON_NULL) AutoJoin autoJoin) {

	public EngineDescription {
		options = options == null ? List.of() : List.copyOf(options);
	}

	/** An engine that joins no tournament by itself, as before 0.11. */
	public EngineDescription(String name, String idName, String idAuthor, List<UciOption> options) {
		this(name, idName, idAuthor, options, null);
	}
}
