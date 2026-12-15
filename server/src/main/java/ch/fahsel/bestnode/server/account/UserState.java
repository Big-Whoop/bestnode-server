package ch.fahsel.bestnode.server.account;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/** A user's state on the users page (F42). */
public enum UserState {

	/** Confirmed, set up, neither blocked nor closed. */
	ACTIVE("active", "u.closed_at is null and not u.disabled and u.confirmed_at is not null and not u.must_set_up"),

	/** The e-mail address is not confirmed yet. */
	UNCONFIRMED("unconfirmed", "u.closed_at is null and not u.must_set_up and not u.disabled and u.confirmed_at is null"),

	/** The initial admin before its setup (F13). */
	SETTING_UP("setting-up", "u.closed_at is null and u.must_set_up"),

	/** Blocked by an admin; reversible. */
	BLOCKED("blocked", "u.closed_at is null and not u.must_set_up and u.disabled"),

	/** Closed by its user or deleted by an admin; a tombstone (ADR 0057). */
	CLOSED("closed", "u.closed_at is not null");

	private final String value;

	private final String condition;

	UserState(String value, String condition) {
		this.value = value;
		this.condition = condition;
	}

	/** The value in JSON and in the list's filter. */
	@JsonValue
	public String value() {
		return value;
	}

	/** The SQL condition on {@code app_user u} that selects the users in this state. */
	String condition() {
		return condition;
	}

	static Optional<UserState> of(String value) {
		return Arrays.stream(values()).filter(state -> state.value.equals(value.strip().toLowerCase(Locale.ROOT))).findFirst();
	}
}
