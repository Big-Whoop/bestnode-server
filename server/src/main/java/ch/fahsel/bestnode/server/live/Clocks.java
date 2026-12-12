package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Color;
import java.time.Instant;

/**
 * Both clocks at one moment, as the {@code clocks} event and in a snapshot.
 *
 * @param whiteMs white's remaining time
 * @param blackMs black's remaining time
 * @param running the side whose clock runs, or {@code null}
 * @param serverTime when the server sent it; for debugging, browsers count from receipt
 */
public record Clocks(long whiteMs, long blackMs, Color running, Instant serverTime) {
}
