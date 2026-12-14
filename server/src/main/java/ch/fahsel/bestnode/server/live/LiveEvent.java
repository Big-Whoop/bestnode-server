package ch.fahsel.bestnode.server.live;

/**
 * One event of a game's stream, as it goes out over SSE.
 *
 * @param type the SSE event name: {@code snapshot}, {@code move}, {@code clocks}, {@code pv}, {@code ponder},
 *        {@code away}, {@code back}, {@code interrupted} or {@code gameEnded}
 * @param id the game's event sequence number
 * @param data the event's data, written as JSON
 */
record LiveEvent(String type, long id, Object data) {

	static final String SNAPSHOT = "snapshot";

	static final String MOVE = "move";

	static final String CLOCKS = "clocks";

	static final String PV = "pv";

	static final String PONDER = "ponder";

	static final String GAME_ENDED = "gameEnded";

	static final String AWAY = "away";

	static final String BACK = "back";

	static final String INTERRUPTED = "interrupted";

	/** The machine load of the sides changed (F20): {@link LoadView}. */
	static final String LOAD = "load";

	/** An admin's pause holds the game (F24). */
	static final String HELD = "held";

	/** The held game goes on (F24). */
	static final String RESUMED = "resumed";

	/** The first clock started, which the game's duration counts from: {@link LiveGame.PlayStartedView}. */
	static final String PLAY_STARTED = "playStarted";
}
