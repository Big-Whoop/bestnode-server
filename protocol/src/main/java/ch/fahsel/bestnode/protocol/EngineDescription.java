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
 * @param parallel how many games the engine may play at once (since 0.10); {@code null} when its owner set no cap of
 *        its own
 * @param threads the {@code Threads} value the client sets for the engine, configured or the engine's default (since
 *        0.10); {@code null} when the engine has no such option. Information only.
 * @param hashMb the same for {@code Hash}, in MB
 * @param autoJoin which tournaments the engine joins by itself, or {@code null} when it does not (since 0.11, F21)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record EngineDescription(String name, String idName, String idAuthor, List<UciOption> options, Integer parallel,
		Long threads, Long hashMb, AutoJoin autoJoin) {

	public EngineDescription {
		options = options == null ? List.of() : List.copyOf(options);
	}

	/** An engine without the fields of 0.10 and 0.11: no cap of its own, threads and hash unknown, no auto-join. */
	public EngineDescription(String name, String idName, String idAuthor, List<UciOption> options) {
		this(name, idName, idAuthor, options, null, null, null, null);
	}

	/** An engine that joins no tournament by itself, as before 0.11. */
	public EngineDescription(String name, String idName, String idAuthor, List<UciOption> options, Integer parallel,
			Long threads, Long hashMb) {
		this(name, idName, idAuthor, options, parallel, threads, hashMb, null);
	}
}
