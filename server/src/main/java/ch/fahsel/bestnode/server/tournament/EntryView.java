package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;

/**
 * An entry as spectators see it.
 *
 * @param client the client's name
 * @param number its order of entry
 * @param engineIdName the engine's {@code id name} at entry
 * @param status active, withdrawn, or {@code removed} in the event of an entry that is gone
 * @param withdrawnReason why it was withdrawn or removed, or {@code null}
 * @param withdrawnAt when, or {@code null}
 * @param connected whether its client is connected with its engine
 * @param absentSince since when it is absent while it has games to play, or {@code null}
 */
public record EntryView(String client, int number, String engineIdName, String status, String withdrawnReason,
		Instant withdrawnAt, boolean connected, Instant absentSince) {

	static final String REMOVED = "removed";
}
