package ch.fahsel.bestnode.server.tournament;

/**
 * An engine a connected client announces.
 *
 * @param name its name in the client's configuration
 * @param idName what it reported as {@code id name}, or {@code null}
 * @param multiPvMax the largest {@code MultiPV} it offers, or {@code null} without the option
 * @param ponder whether it has the {@code Ponder} option
 * @param chess960 whether it can play Chess960: the {@code UCI_Chess960} option on a client that knows variants
 *        (F14)
 * @param parallel how many games it may play at once, or {@code null} when its owner set no cap of its own (F20)
 * @param threads its {@code Threads} value, or {@code null} when unknown (F20)
 * @param hashMb its {@code Hash} value in MB, or {@code null} when unknown (F20)
 * @param displayName the name it is shown under (F23)
 */
public record EngineView(String name, String idName, Long multiPvMax, boolean ponder, boolean chess960,
		Integer parallel, Long threads, Long hashMb, String displayName) {

	public EngineView(String name, String idName, Long multiPvMax, boolean ponder, boolean chess960) {
		this(name, idName, multiPvMax, ponder, chess960, null, null, null, idName != null ? idName : name);
	}
}
