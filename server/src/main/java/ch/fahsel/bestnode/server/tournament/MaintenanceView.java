package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;

/**
 * The pause for an update of the machine as its updater sees it (F53): {@code /api/site/maintenance}.
 *
 * @param reached whether every running game is held and written, so that the server and its machine may stop
 * @param running the games still playing their move
 * @param held the games held
 * @param until when the pause is lifted by itself, or {@code null} without one
 */
record MaintenanceView(boolean reached, long running, long held, Instant until) {
}
