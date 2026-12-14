package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Everything about a tournament: {@code GET /api/tournaments/{id}} and the stream's {@code snapshot}.
 *
 * @param id the tournament
 * @param version its version; the events after the snapshot have higher ones
 * @param settings its settings
 * @param status where it is
 * @param createdAt when it was created
 * @param startedAt when it started, or {@code null}
 * @param endedAt when it ended, or {@code null}
 * @param entries the entries in entry order
 * @param games the schedule in playing order
 * @param standings standings and crosstable
 * @param owner the owner's username, or {@code null} for a tournament that only admins change (F05)
 * @param requests the users' open requests for one more slot (F05)
 * @param roundsPerCycle the rounds of one cycle of the schedule (F17); 0 before the start
 * @param pause the tournament's effective pause (F24), or {@code null}
 * @param waiting the held games that may go on but wait for their engines (F24)
 * @param autoJoinCandidates the engines that would join by themselves if it started now (F21); empty unless it is
 *        registering with auto-join on
 * @param cutoff while an update is scheduled, from when the tournament gets no new game before it (F27); else
 *        {@code null}
 * @param fillers the engines offered for free open slots at the start, in the order they were offered (F30)
 * @param queue where it stands in its owner's queue (F33), or {@code null}
 * @param start its start time, series and why its start waits (F34), or {@code null}
 */
public record TournamentView(UUID id, long version, TournamentSettings settings, TournamentStatus status,
		Instant createdAt, Instant startedAt, Instant endedAt, List<EntryView> entries, List<Pairing> games,
		Standings standings, String owner, List<SlotRequest> requests, int roundsPerCycle,
		List<Candidate> autoJoinCandidates, PauseView pause, List<WaitingGame> waiting, Instant cutoff,
		List<Filler> fillers, QueueView queue, StartView start) {
}
