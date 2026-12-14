package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.UUID;

/**
 * A user who already has an entry offers one more engine for a free open slot; it is entered at the start, before the
 * engines that join by themselves, if an open slot is left for it (F30).
 *
 * @param id the filler
 * @param user who offers it
 * @param client their client, {@code username/client}
 * @param engine the engine's name
 * @param addedAt when it was offered; a user's fillers are taken in this order
 * @param displayName the name the engine was shown under when it was offered (F23)
 */
public record Filler(UUID id, String user, String client, String engine, Instant addedAt, String displayName) {

	/** The entrant it would be. */
	String entrant() {
		return Entry.id(client, engine);
	}
}
