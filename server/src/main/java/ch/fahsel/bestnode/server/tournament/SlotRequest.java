package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.UUID;

/**
 * A user who has a slot asks the owner for one more, for another engine (F05).
 *
 * @param id the request
 * @param user who asks
 * @param client their client, {@code username/client}
 * @param engine the engine's name
 * @param requestedAt when
 * @param displayName the name the engine was shown under when it was asked for (F23)
 */
public record SlotRequest(UUID id, String user, String client, String engine, Instant requestedAt,
		String displayName) {

	/** A request from before F23, shown by the engine's key. */
	public SlotRequest(UUID id, String user, String client, String engine, Instant requestedAt) {
		this(id, user, client, engine, requestedAt, engine);
	}
}
