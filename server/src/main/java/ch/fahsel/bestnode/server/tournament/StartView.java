package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.UUID;

/**
 * How a tournament's start stands (F34): its start time, its series, and while it waits why.
 *
 * @param startsAt when the server starts it by itself, while it is registering; else {@code null}
 * @param seriesId the series it is an occurrence of, or {@code null}
 * @param seriesName that series' name, or {@code null}
 * @param waitingReason why it has not started although its start time has come, or {@code null}
 * @param until when it is cancelled if it still cannot start, while it waits; else {@code null}
 * @param note why it was cancelled before its start, or {@code null}
 */
public record StartView(Instant startsAt, UUID seriesId, String seriesName, String waitingReason, Instant until,
		String note) {
}
