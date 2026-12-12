package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Limits;
import java.util.List;

/**
 * A known client: configured with a token, or signed in by name while it is connected or entered.
 *
 * @param name its name
 * @param signIn {@code token} or {@code name}
 * @param connected whether it is connected
 * @param limits how many engines it lets be loaded and busy at once, or {@code null} before it reported its
 *        engines
 * @param engines the engines it announces, empty before it reported them
 */
public record ClientView(String name, String signIn, boolean connected, Limits limits, List<EngineView> engines) {
}
