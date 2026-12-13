package ch.fahsel.bestnode.server.tournament;

/**
 * Why a request was refused: the HTTP status, the field it concerns, if any, and the reason.
 *
 * @param status 400 invalid, 401 not signed in, 403 not allowed, 404 unknown, 409 not in this status, 422 an entry the
 *        checks refuse
 * @param field the request field, or {@code null}
 * @param reason in words
 */
public record Failure(int status, String field, String reason) {

	static Failure invalid(String field, String reason) {
		return new Failure(400, field, reason);
	}

	static Failure unauthorized(String reason) {
		return new Failure(401, null, reason);
	}

	static Failure forbidden(String reason) {
		return new Failure(403, null, reason);
	}

	static Failure unknown(String what) {
		return new Failure(404, null, what + " is unknown");
	}

	static Failure conflict(String reason) {
		return new Failure(409, null, reason);
	}

	static Failure refused(String reason) {
		return new Failure(422, null, reason);
	}

	static Failure refused(String field, String reason) {
		return new Failure(422, field, reason);
	}
}
