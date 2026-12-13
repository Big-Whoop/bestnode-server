package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.account.Account;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Who may see a tournament, its games and their streams (F05). */
public enum Visibility {

	/** Everyone; guests too if the operator allows guests. */
	@JsonProperty("public")
	PUBLIC,

	/** Every signed-in user. */
	@JsonProperty("users")
	USERS,

	/** The owner, admins, and the users whose engines are entered or who are invited. */
	@JsonProperty("participants")
	PARTICIPANTS;

	/** Whether a viewer ({@code null} for a guest) may see the tournament. */
	static boolean canSee(Tournament tournament, Account viewer, boolean guestSpectating) {
		if (viewer == null) {
			return guestSpectating && tournament.settings().visibility() == PUBLIC;
		}
		if (viewer.admin() || tournament.settings().visibility() != PARTICIPANTS) {
			return true;
		}
		return tournament.ownedBy(viewer) || tournament.participant(viewer.username());
	}
}
