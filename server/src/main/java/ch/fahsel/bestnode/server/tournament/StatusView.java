package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;

/**
 * A tournament's status and times.
 *
 * @param status where it is
 * @param startedAt when it started, or {@code null}
 * @param endedAt when it finished or was cancelled, or {@code null}
 * @param queue where it stands in its owner's queue (F33), or {@code null}
 * @param start its start time, series and why its start waits (F34), or {@code null}
 */
public record StatusView(TournamentStatus status, Instant startedAt, Instant endedAt, QueueView queue, StartView start) {
}
