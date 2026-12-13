package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Limits;
import java.util.List;

/**
 * One of the user's connected clients (F05: only one's own).
 *
 * @param name {@code username/client}
 * @param connected whether it is connected
 * @param limits how many engines it lets be loaded and busy at once, or {@code null} before it reported its
 *        engines
 * @param engines the engines it announces, empty before it reported them
 */
public record ClientView(String name, boolean connected, Limits limits, List<EngineView> engines) {
}
