package ch.fahsel.bestnode.server.tablebase;

/** A table that cannot be read: missing, broken, or not a Syzygy WDL table. */
public class TablebaseException extends RuntimeException {

	TablebaseException(String message) {
		super(message);
	}

	TablebaseException(String message, Throwable cause) {
		super(message, cause);
	}
}
