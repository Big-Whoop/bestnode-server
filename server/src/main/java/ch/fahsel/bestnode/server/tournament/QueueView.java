package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.UUID;

/**
 * Where a registering tournament stands in its owner's queue (F33).
 *
 * @param since when it was queued, or {@code null} when it is not
 * @param position its place in the queue, 1 first; 0 when it is not queued
 * @param running the owner's running tournament it waits for, or {@code null} when they run none
 * @param refusal why its start from the queue was refused, or {@code null}
 */
public record QueueView(Instant since, int position, Running running, Tournament.QueueRefusal refusal) {

	/**
	 * A running tournament of the owner.
	 *
	 * @param id the tournament
	 * @param name its name, or {@code null} when it is not public
	 */
	public record Running(UUID id, String name) {
	}
}
