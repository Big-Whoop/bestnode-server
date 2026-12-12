package ch.fahsel.bestnode.server.game;

import java.time.Instant;
import java.util.UUID;

/**
 * A stored game without its moves, as {@code GET /api/games} lists it.
 *
 * @param id the game
 * @param white the engine with white, {@code <engine> (<client>)}
 * @param black the engine with black
 * @param result the result as in PGN
 * @param termination how it ended
 * @param startedAt when it started
 * @param endedAt when it ended
 */
public record GameSummary(UUID id, String white, String black, String result, String termination,
		Instant startedAt, Instant endedAt) {
}
