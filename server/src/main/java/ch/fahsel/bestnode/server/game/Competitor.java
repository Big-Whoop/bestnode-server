package ch.fahsel.bestnode.server.game;

/**
 * One side of a game as spectators see it.
 *
 * @param client the client's name
 * @param engine the engine's name in the client's configuration
 * @param idName what the engine reported as {@code id name}, or {@code null}
 */
public record Competitor(String client, String engine, String idName) {

	static Competitor of(Player player) {
		return new Competitor(player.client(), player.engine().name(), player.engine().idName());
	}
}
