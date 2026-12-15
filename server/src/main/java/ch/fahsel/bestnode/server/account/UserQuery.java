package ch.fahsel.bestnode.server.account;

/**
 * The admins' list of users (F42): a prefix of username or e-mail address, a state ({@code null} for every user who
 * is not closed), admins only or not, an order and a page.
 *
 * @param prefix lower-case, without wildcards; empty for every user
 * @param state the state, or {@code null}
 * @param adminsOnly whether only admins are listed
 * @param sort the order
 * @param descending whether the order is reversed
 * @param page the page, from 0
 */
record UserQuery(String prefix, UserState state, boolean adminsOnly, Sort sort, boolean descending, int page) {

	/** Users per page. */
	static final int PAGE = 50;

	/** The SQL condition on {@code app_user u}; binds {@code :pattern} and {@code :admins}. */
	String where() {
		String condition = state == null ? "u.closed_at is null" : state.condition();
		if (adminsOnly) {
			condition += " and (u.admin or (u.confirmed_at is not null and u.email = any(:admins)))";
		}
		return "(" + condition + ") and (lower(u.username) like :pattern or u.email like :pattern)";
	}

	/** The SQL order; users without a value come last. */
	String order() {
		String direction = descending ? " desc" : " asc";
		return switch (sort) {
			case USERNAME -> "lower(u.username)" + direction;
			case REGISTERED -> "u.created_at" + direction + ", lower(u.username)";
			case LAST_ACTIVE -> "last_active" + direction + " nulls last, lower(u.username)";
		};
	}

	/** {@code prefix%}, with the wildcards of the prefix escaped. */
	String pattern() {
		return prefix.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
	}

	int limit() {
		return PAGE;
	}

	int offset() {
		return page * PAGE;
	}

	/** What the list is sorted by. */
	enum Sort {

		USERNAME, REGISTERED, LAST_ACTIVE;

		static Sort of(String value) {
			return switch (value == null ? "" : value.strip()) {
				case "registered" -> REGISTERED;
				case "lastActive" -> LAST_ACTIVE;
				default -> USERNAME;
			};
		}
	}
}
