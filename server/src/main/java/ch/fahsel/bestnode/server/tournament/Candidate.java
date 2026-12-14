package ch.fahsel.bestnode.server.tournament;

/**
 * A connected engine that would join a tournament by itself if it started now (F21).
 *
 * @param user the user whose engine it is; in yolo mode the client, since every client counts as its own user
 * @param client the client's name
 * @param engine the engine's name in the client's configuration
 * @param idName the engine's {@code id name}, or {@code null}
 * @param displayName the name it is shown under (F23)
 */
public record Candidate(String user, String client, String engine, String idName, String displayName) {

	/** The entrant it would be. */
	String entrant() {
		return Entry.id(client, engine);
	}
}
