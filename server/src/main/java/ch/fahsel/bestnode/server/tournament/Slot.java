package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One place in a tournament, set by the owner (F05): one of the owner's own engines, which is an entry at once, or a
 * user who fills it with one of their engines. Open slots are only a number, {@code openSlots}.
 *
 * @param id stable across changes of the settings; given by the server when a request has none
 * @param engine the owner's engine, or {@code null}
 * @param user the invited user's name, or {@code null}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Slot(String id, EngineRef engine, String user) {

	Slot withId(String newId) {
		return new Slot(newId, engine, user);
	}

	boolean forEngine() {
		return engine != null;
	}

	boolean forUser() {
		return user != null;
	}

	/**
	 * An engine of a client.
	 *
	 * @param client {@code username/client}
	 * @param engine the engine's name in the client's configuration
	 */
	public record EngineRef(String client, String engine) {
	}
}
