package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One place in a tournament, set by the owner (F05): one of the owner's own engines, which is an entry at once, or a
 * user who fills it with one of their engines. Open slots are only a number, {@code openSlots}.
 *
 * @param id stable across changes of the settings; given by the server when a request has none
 * @param engine the owner's engine, or {@code null}
 * @param user the invited user's name, or {@code null}
 * @param challenger {@code true} for a challenger of a gauntlet (F17), else {@code null}; a slot that is not marked,
 *        and every open slot, is in the field
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Slot(String id, EngineRef engine, String user, Boolean challenger) {

	public Slot {
		challenger = Boolean.TRUE.equals(challenger) ? Boolean.TRUE : null;
	}

	/** A slot that is no challenger. */
	public Slot(String id, EngineRef engine, String user) {
		this(id, engine, user, null);
	}

	Slot withId(String newId) {
		return new Slot(newId, engine, user, challenger);
	}

	/** Whether the slot is a challenger's (F17). */
	boolean isChallenger() {
		return challenger != null;
	}

	/** The same slot without the challenger mark, for a format that has none. */
	Slot unmarked() {
		return new Slot(id, engine, user, null);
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
