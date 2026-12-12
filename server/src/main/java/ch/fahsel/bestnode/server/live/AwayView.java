package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Color;
import java.time.Instant;

/**
 * A side whose client lost its connection, as the {@code away} event and in a snapshot (F06): the game waits for
 * it until {@code until}, then it is interrupted.
 *
 * @param color the side
 * @param until when the game stops waiting
 */
public record AwayView(Color color, Instant until) {
}
