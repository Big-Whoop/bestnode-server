package ch.fahsel.bestnode.server.game;

/** Whether a running game is to be held (F24, F53). */
public enum Holding {

	/** Held once the move under way is made. */
	FROZEN,

	/** Not held: a held game goes on once both engines are back. */
	FREE,

	/**
	 * Not held, and a held game no longer waits for an engine that is away (F53): its client was away before the pause
	 * already, so its clock decides as without one (F12).
	 */
	FREE_WITHOUT_AWAY,

	/**
	 * A client did not come back after an update: a game that is still held ends as a draw that no ranking counts; one
	 * that went on meanwhile is free.
	 */
	NOT_CONTINUED
}
