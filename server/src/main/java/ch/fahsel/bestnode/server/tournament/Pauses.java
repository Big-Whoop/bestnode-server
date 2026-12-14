package ch.fahsel.bestnode.server.tournament;

import java.util.Map;
import java.util.UUID;

/**
 * The pauses as they were stored (F24).
 *
 * @param site the site's pause, or {@code null}
 * @param tournaments the tournaments' own pauses
 */
record Pauses(Pause site, Map<UUID, Pause> tournaments) {

	/** No pause at all. */
	static final Pauses NONE = new Pauses(null, Map.of());

	Pauses {
		tournaments = Map.copyOf(tournaments);
	}
}
