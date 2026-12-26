package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.i18n.Text;
import ch.fahsel.bestnode.server.i18n.Translatable;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A rotation as its page shows it (F52), with only the series the viewer may see.
 *
 * @param id the rotation
 * @param name its name
 * @param owner its owner's username, or {@code null} in yolo mode
 * @param state active, paused or ended
 * @param members the series in their order
 * @param next the member whose tournament opens next, or {@code null} when none takes part or the viewer may not see it
 * @param firstStart when the first tournament starts, or {@code null}
 * @param firstAfter the running tournament the first one follows, or {@code null}
 * @param breakMinutes the break between two tournaments
 * @param passOverMinutes how long a tournament may be refused its start before the next member's opens as well, or
 *     {@code null} for without a limit
 * @param opensBeforeMinutes how long before its start a tournament opens while none runs
 * @param running its tournaments that run
 * @param open its tournaments open for entries, the one to start first first
 * @param occurrences its tournaments, newest first, at most 100
 * @param createdAt when it was created
 * @param changedAt when it was last changed
 */
public record RotationView(UUID id, String name, String owner, Series.State state, List<Member> members, UUID next,
		Instant firstStart, UUID firstAfter, int breakMinutes, Integer passOverMinutes, int opensBeforeMinutes,
		List<Running> running, List<Open> open, List<SeriesView.Occurrence> occurrences, Instant createdAt,
		Instant changedAt) implements Translatable {

	@Override
	public RotationView in(String language) {
		return new RotationView(id, name, owner, state, members.stream().map(member -> member.in(language)).toList(),
				next, firstStart, firstAfter, breakMinutes, passOverMinutes, opensBeforeMinutes, running, open,
				occurrences, createdAt, changedAt);
	}

	/**
	 * A series in the rotation.
	 *
	 * @param seriesId the series
	 * @param name its name
	 * @param active whether it takes part
	 * @param lastWinner who won its last finished tournament, or {@code null}
	 * @param problem why its next tournament could not open, in words, or {@code null}
	 * @param text the problem by key
	 */
	public record Member(UUID seriesId, String name, boolean active, String lastWinner, String problem,
			@JsonIgnore Text text) {

		Member in(String language) {
			return text == null ? this : new Member(seriesId, name, active, lastWinner, text.in(language), text);
		}
	}

	/** A tournament of the rotation that runs. */
	public record Running(UUID id, String name, UUID seriesId, Instant startedAt) {
	}

	/**
	 * A tournament of the rotation that is open for entries.
	 *
	 * @param id the tournament
	 * @param name its name
	 * @param seriesId its series
	 * @param startsAt when it starts, or {@code null} while it waits for a running one's end or for entries
	 * @param waits whether it waits for the end of a running one
	 * @param after that one's name, or {@code null} when the viewer may not see it
	 * @param entries how many engines have entered or are offered
	 * @param waitingReason why its last start was refused, or {@code null}
	 * @param passedOver whether the next member's tournament opened beside it because it could not start
	 */
	public record Open(UUID id, String name, UUID seriesId, Instant startsAt, boolean waits, String after, int entries, String waitingReason,
			boolean passedOver) {
	}
}
