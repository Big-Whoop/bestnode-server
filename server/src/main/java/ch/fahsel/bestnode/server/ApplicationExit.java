package ch.fahsel.bestnode.server;

/** Ends the server with an exit code, when it must not go on, such as yolo mode on a database with users (F05). */
public interface ApplicationExit {

	/** Ends the server: the shutdown hook closes the application context, then the JVM ends with the code. */
	void exit(int code);
}
