package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.LimitsState;
import ch.fahsel.bestnode.protocol.Maintenance;

/**
 * Messages to clients that belong to no game: a scheduled update (F27) and the limits in force (F44). Implemented by
 * {@code link}, so that the tournaments do not depend on it. A client older than a message's protocol version is sent
 * none.
 */
public interface ClientNotices {

	/** Sends the message to one connected client; nothing happens when it is not connected. */
	void maintenance(String client, Maintenance message);

	/** Sends the message to every connected client. */
	void maintenanceToAll(Maintenance message);

	/**
	 * Tells a connected client the limits the server works with and its pending lowering (F44); nothing happens when
	 * it is not connected or older than protocol 0.17.
	 */
	void limits(String client, LimitsState state);

	/** The server stops for an update: when it closes the clients, it says "going away" instead of "restart". */
	void goingAway();
}
