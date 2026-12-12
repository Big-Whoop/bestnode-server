package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Color;
import java.time.Instant;

/**
 * A side whose client is away, as the {@code away} event and in a snapshot (F12): the game goes on, and the side's
 * clock runs while it is to move.
 *
 * @param color the side
 * @param since when the server noticed
 */
public record AwayView(Color color, Instant since) {
}
