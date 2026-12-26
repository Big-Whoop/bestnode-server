package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.UUID;

/**
 * How a tournament's start stands (F34): its start time, its series, and while it waits why; for an occurrence of a
 * back-to-back series (F45) also the tournament whose end it waits for. During a break {@code startsAt} is the break's end.
 *
 * @param startsAt when the server starts it by itself, while it is registering; else {@code null}
 * @param seriesId the series it is an occurrence of, or {@code null}
 * @param seriesName that series' name, or {@code null}
 * @param waitingReason why it has not started although its start time has come, or {@code null}
 * @param until when it is cancelled if it still cannot start, while it waits; else {@code null}
 * @param note why it was cancelled before its start, or {@code null}
 * @param seriesNumber its number in a back-to-back series (F45), or {@code null}
 * @param afterId the running tournament whose end it waits for, as an occurrence of a back-to-back series (F45), or
 *        {@code null}
 * @param afterName that tournament's name, or {@code null}
 * @param breakMinutes the break after that tournament's end, while it waits for that end or during the break (F45);
 *        {@code null} otherwise
 * @param rotationId the rotation it takes a turn in (F52), or {@code null}
 * @param rotationName that rotation's name, or {@code null}
 */
public record StartView(Instant startsAt, UUID seriesId, String seriesName, String waitingReason, Instant until,
		String note, Integer seriesNumber, UUID afterId, String afterName, Integer breakMinutes, UUID rotationId,
		String rotationName) {

	/** Without the back-to-back fields (F34). */
	public StartView(Instant startsAt, UUID seriesId, String seriesName, String waitingReason, Instant until,
			String note) {
		this(startsAt, seriesId, seriesName, waitingReason, until, note, null, null, null, null, null, null);
	}
}
