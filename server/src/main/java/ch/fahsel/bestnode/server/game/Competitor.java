package ch.fahsel.bestnode.server.game;

/**
 * One side of a game as spectators see it.
 *
 * @param client the client's name
 * @param engine the engine's name in the client's configuration
 * @param idName what the engine reported as {@code id name}, or {@code null}
 * @param displayName the name the engine was shown under when the game started (F23)
 */
public record Competitor(String client, String engine, String idName, String displayName) {

	/** A side of a game from before F23: shown by its {@code id name}, else its key. */
	public Competitor(String client, String engine, String idName) {
		this(client, engine, idName, idName == null || idName.isBlank() ? engine : idName);
	}

	static Competitor of(Player player) {
		return new Competitor(player.client(), player.engine().name(), player.engine().idName(), player.shownName());
	}
}
