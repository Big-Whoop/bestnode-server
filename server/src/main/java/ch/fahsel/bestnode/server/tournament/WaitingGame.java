package ch.fahsel.bestnode.server.tournament;

import java.util.List;

/**
 * A held game that may go on but waits for its engines (F24).
 *
 * @param label the game's label, such as {@code 1.2.1}
 * @param clients the clients it waits for, by name
 */
public record WaitingGame(String label, List<String> clients) {
}
