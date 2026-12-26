package ch.fahsel.bestnode.server.game;

/** Whether a pause holds a running game now (F24, F53). */
public enum Held {

	/** Held, and written with every move: it outlasts a stop of the server. */
	WRITTEN,

	/** Held, but the database lacks it or a move of it: an update waits. */
	UNWRITTEN,

	/** Not held: it is played. */
	NO
}
