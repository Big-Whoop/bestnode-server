package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A rotation as {@code POST} and {@code PUT /api/rotations} send it (F52). Missing numbers take their defaults.
 *
 * @param name its name, 1 to {@value #MAX_NAME} characters
 * @param members the series in their order, 2 to {@value #MAX_MEMBERS}; one without {@code active} takes part
 * @param startWith the member whose turn is next, or {@code null} for the first on creation and no change after it
 * @param firstStart when the first tournament starts, or {@code null} for as soon as possible
 * @param firstAfter the running tournament after which the first one starts, or {@code null}
 * @param breakMinutes the break between two tournaments, 0 to {@value SeriesRule#MAX_BREAK}; 0 by default
 * @param passOverMinutes how long a tournament may be refused its start before the next member's opens as well, 0 to
 *     {@value #MAX_PASS_OVER}; {@code null} for never
 * @param opensBeforeMinutes how long before its start a tournament opens while none runs; {@value #OPENS_BEFORE} by
 *     default
 */
public record RotationRequest(String name, List<Member> members, UUID startWith, Instant firstStart, UUID firstAfter,
		Integer breakMinutes, Integer passOverMinutes, Integer opensBeforeMinutes) {

	static final int MAX_NAME = 60;

	static final int MIN_MEMBERS = 2;

	static final int MAX_MEMBERS = 20;

	static final int MAX_PASS_OVER = 60;

	static final int OPENS_BEFORE = 5;

	/** A series in the request; {@code active} is {@code true} when missing. */
	public record Member(UUID seriesId, Boolean active) {
	}

	/** Which series is to be next. */
	public record Next(UUID seriesId) {
	}

	int breakOrDefault() {
		return breakMinutes == null ? 0 : breakMinutes;
	}

	int opensBeforeOrDefault() {
		return opensBeforeMinutes == null ? OPENS_BEFORE : opensBeforeMinutes;
	}
}
