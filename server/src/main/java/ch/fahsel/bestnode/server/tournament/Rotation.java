package ch.fahsel.bestnode.server.tournament;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * Several back-to-back series that take turns (F52, ADR 0068): one tournament of the first member, then one of the
 * second, and after the last the first again. While a series is a member, the rotation alone decides when its next
 * tournament opens and starts; the series itself is stored as paused, and stays so when it leaves.
 *
 * @param id the rotation
 * @param ownerId the user who created it, who owns its series; {@code null} in yolo mode
 * @param owner the owner's username, or {@code null}
 * @param name its name
 * @param members the series in their order; none once it has ended
 * @param next the member whose tournament opens next, or {@code null} for the first that takes part
 * @param firstStart when the first tournament starts, or {@code null} for as soon as possible
 * @param firstAfter the running tournament after which the first one starts, or {@code null}
 * @param breakMinutes how long after one tournament ended the next one starts
 * @param passOverMinutes how long a tournament may be refused its start before the next member's opens as well, or
 *     {@code null} for without a limit
 * @param opensBeforeMinutes how long before its start a tournament opens while none of the rotation runs
 * @param state active, paused or ended
 * @param createdAt when it was created
 * @param changedAt when it was last changed
 */
public record Rotation(UUID id, UUID ownerId, String owner, String name, List<Member> members, UUID next,
		Instant firstStart, UUID firstAfter, int breakMinutes, Integer passOverMinutes, int opensBeforeMinutes,
		Series.State state, Instant createdAt, Instant changedAt) {

	/**
	 * A series in a rotation.
	 *
	 * @param seriesId the series
	 * @param active whether it takes part; one that does not is left out until it does again
	 */
	public record Member(UUID seriesId, boolean active) {
	}

	public Rotation {
		members = List.copyOf(members);
	}

	/** Whether the series is a member, taking part or not. */
	boolean has(UUID seriesId) {
		return members.stream().anyMatch(member -> member.seriesId().equals(seriesId));
	}

	/** Whether the series is a member that takes part. */
	boolean takesPart(UUID seriesId) {
		return members.stream().anyMatch(member -> member.active() && member.seriesId().equals(seriesId));
	}

	/** The members that take part in the order of their turns, {@code from} first or the one that follows it. */
	List<UUID> turnsFrom(UUID from) {
		int start = Math.max(0, indexOf(from));
		return IntStream.range(0, members.size())
			.mapToObj(step -> members.get((start + step) % members.size()))
			.filter(Member::active)
			.map(Member::seriesId)
			.toList();
	}

	/** The member that takes its turn after {@code series}, itself when no other takes part; {@code null} for none. */
	UUID after(UUID series) {
		int index = indexOf(series);
		if (index < 0) {
			return turnsFrom(null).stream().findFirst().orElse(null);
		}
		return turnsFrom(members.get((index + 1) % members.size()).seriesId()).stream().findFirst().orElse(null);
	}

	private int indexOf(UUID series) {
		for (int i = 0; i < members.size(); i++) {
			if (members.get(i).seriesId().equals(series)) {
				return i;
			}
		}
		return -1;
	}

	Duration breakBetween() {
		return Duration.ofMinutes(breakMinutes);
	}

	Duration opensBefore() {
		return Duration.ofMinutes(opensBeforeMinutes);
	}

	Rotation withOwner(UUID newOwnerId, String newOwner) {
		return new Rotation(id, newOwnerId, newOwner, name, members, next, firstStart, firstAfter, breakMinutes,
				passOverMinutes, opensBeforeMinutes, state, createdAt, changedAt);
	}

	Rotation withState(Series.State newState, Instant at) {
		return new Rotation(id, ownerId, owner, name, members, next, firstStart, firstAfter, breakMinutes,
				passOverMinutes, opensBeforeMinutes, newState, createdAt, at);
	}

	Rotation withNext(UUID series) {
		return new Rotation(id, ownerId, owner, name, members, series, firstStart, firstAfter, breakMinutes,
				passOverMinutes, opensBeforeMinutes, state, createdAt, changedAt);
	}

	Rotation withMembers(List<Member> newMembers, Instant at) {
		return new Rotation(id, ownerId, owner, name, newMembers, next, firstStart, firstAfter, breakMinutes,
				passOverMinutes, opensBeforeMinutes, state, createdAt, at);
	}
}
