package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What is due now (F34): occurrences to open and tournaments to start at their start time. Both need the owner's
 * account as it is now, which {@link SeriesScheduler} looks up before it hands them back to the tournaments.
 *
 * @param opens the occurrences to open
 * @param starts the tournaments to start
 */
record SeriesWork(List<Open> opens, List<Start> starts) {

	/** An occurrence to open: the series, its due time, its owner and the template's book, if it has one. */
	record Open(UUID seriesId, Instant due, UUID ownerId, UUID book) {
	}

	/** A tournament to start as its owner. */
	record Start(UUID tournamentId, UUID ownerId) {
	}
}
