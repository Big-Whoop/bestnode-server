package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;

/**
 * A pause an admin set, on the site or on one tournament (F24).
 *
 * @param mode how it stops the tournaments
 * @param since when it was set
 * @param by who set it
 */
record Pause(PauseMode mode, Instant since, String by) {
}
