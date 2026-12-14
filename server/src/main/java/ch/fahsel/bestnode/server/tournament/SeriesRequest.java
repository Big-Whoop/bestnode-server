package ch.fahsel.bestnode.server.tournament;

/**
 * A series as {@code POST} and {@code PUT /api/series} send it (F34). Missing numbers take their defaults.
 *
 * @param name the series' name, 1 to 60 characters; each occurrence is named with it and its date
 * @param settings the template, the settings of each occurrence; a start time in it is ignored
 * @param rule when it has occurrences
 * @param opensBeforeMinutes how long before each start it opens for entries, 0 to 7 days; 60 by default
 * @param lateStartMinutes how long after its due time an occurrence may still start, 0 to 240; 30 by default
 * @param waitForPrevious whether an occurrence waits for the previous one to end; {@code true} by default
 */
public record SeriesRequest(String name, TournamentSettings settings, SeriesRule rule, Integer opensBeforeMinutes,
		Integer lateStartMinutes, Boolean waitForPrevious) {
}
