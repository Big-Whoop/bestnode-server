package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * One engine of a client.
 *
 * @param name the engine's key: its name in the client's configuration, unique per client and never changed. It is
 *        not shown to people (F23, ADR 0034); {@link #displayName} is.
 * @param idName what the engine reported as {@code id name}
 * @param idAuthor what the engine reported as {@code id author}
 * @param options the options the engine reported
 * @param parallel how many games the engine may play at once (since 0.10); {@code null} when its owner set no cap of
 *        its own
 * @param threads the {@code Threads} value the client sets for the engine, configured or the engine's default (since
 *        0.10); {@code null} when the engine has no such option. Information only.
 * @param hashMb the same for {@code Hash}, in MB
 * @param autoJoin which tournaments the engine joins by itself, or {@code null} when it does not (since 0.11, F21)
 * @param displayName the name the engine is shown under: the name its owner gave it, else its {@code id name}, else
 *        its executable's file name; unique per client (since 0.12, F23). {@code null} from an older client.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record EngineDescription(String name, String idName, String idAuthor, List<UciOption> options, Integer parallel,
		Long threads, Long hashMb, AutoJoin autoJoin, String displayName) {

	/** The first version whose clients send {@link #displayName}. */
	public static final int DISPLAY_NAME_SINCE_MINOR = 12;

	public EngineDescription {
		options = options == null ? List.of() : List.copyOf(options);
	}

	/** An engine without the fields of 0.10 and 0.11: no cap of its own, threads and hash unknown, no auto-join. */
	public EngineDescription(String name, String idName, String idAuthor, List<UciOption> options) {
		this(name, idName, idAuthor, options, null, null, null, null, null);
	}

	/** An engine that joins no tournament by itself, as before 0.11. */
	public EngineDescription(String name, String idName, String idAuthor, List<UciOption> options, Integer parallel,
			Long threads, Long hashMb) {
		this(name, idName, idAuthor, options, parallel, threads, hashMb, null, null);
	}

	/** An engine without a display name, as before 0.12. */
	public EngineDescription(String name, String idName, String idAuthor, List<UciOption> options, Integer parallel,
			Long threads, Long hashMb, AutoJoin autoJoin) {
		this(name, idName, idAuthor, options, parallel, threads, hashMb, autoJoin, null);
	}

	/**
	 * The name to show: {@link #displayName}, else {@link #idName}, else the key {@link #name}, the order the client
	 * itself uses (F23).
	 */
	public String shownName() {
		if (displayName != null && !displayName.isBlank()) {
			return displayName;
		}
		return idName != null && !idName.isBlank() ? idName : name;
	}
}
