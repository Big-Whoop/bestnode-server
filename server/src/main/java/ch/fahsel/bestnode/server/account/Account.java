package ch.fahsel.bestnode.server.account;

import java.util.UUID;

/**
 * Who sends a request: a signed-in user, or in yolo mode the one built-in admin. A guest has none.
 *
 * @param id the user's id; {@code null} for the yolo admin
 * @param username public, shown on tournaments, games and PGN
 * @param email private, never shown to others; {@code null} for the yolo admin
 * @param admin whether the user may do everything an owner may on every tournament
 * @param language the language the user chose for the site, or {@code null} for the browser's (F48)
 */
public record Account(UUID id, String username, String email, boolean admin, String language) {

	/** An account with the browser's language. */
	public Account(UUID id, String username, String email, boolean admin) {
		this(id, username, email, admin, null);
	}

	/** Everyone, in yolo mode. */
	public static final Account YOLO = new Account(null, "yolo", null, true);

	/** Whether this is the yolo admin. */
	public boolean yolo() {
		return id == null;
	}

	/** The user part of a client's name {@code user/client}, or {@code null} for a name from before F05. */
	public static String userOf(String client) {
		int slash = client == null ? -1 : client.indexOf('/');
		return slash < 0 ? null : client.substring(0, slash);
	}

	/** Whether a client, named {@code user/client}, belongs to this account. */
	public boolean owns(String client) {
		return username.equals(userOf(client));
	}
}
