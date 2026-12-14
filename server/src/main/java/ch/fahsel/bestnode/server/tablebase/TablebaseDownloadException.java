package ch.fahsel.bestnode.server.tablebase;

/** A download of a table that did not work (F32), and whether trying again can help. */
class TablebaseDownloadException extends RuntimeException {

	/** What went wrong. */
	enum Kind {

		/** The mirror could not be reached, refused, or the transfer broke: trying again can help. */
		MIRROR,
		/** The mirror sent a file that is not the table: wrong size or checksum. */
		CONTENT,
		/** The disk has no room. */
		SPACE,
		/** The admin asked for something that cannot be done now. */
		REFUSED

	}

	private final Kind kind;

	TablebaseDownloadException(Kind kind, String message) {
		super(message);
		this.kind = kind;
	}

	TablebaseDownloadException(Kind kind, String message, Throwable cause) {
		super(message, cause);
		this.kind = kind;
	}

	Kind kind() {
		return kind;
	}
}
