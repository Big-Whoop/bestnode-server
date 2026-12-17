package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.List;

/**
 * One page of the tournaments of one status.
 *
 * @param tournaments the tournaments on the page
 * @param total how many tournaments the list has on all its pages
 * @param page the page, 0 first
 * @param pageSize how many tournaments a full page has
 */
public record TournamentPage(List<TournamentSummary> tournaments, long total, int page, int pageSize) {

	/** When a tournament starts by itself (F34), or {@code null}. */
	static Instant startsAt(TournamentSummary summary) {
		return summary.start() == null ? null : summary.start().startsAt();
	}

	/** Whether it is an occurrence of a series that was cancelled before its start (F34). */
	static boolean cancelledBeforeItsStart(TournamentSummary summary) {
		return summary.status() == TournamentStatus.CANCELLED && summary.start() != null
				&& summary.start().seriesId() != null && summary.start().note() != null;
	}

}
