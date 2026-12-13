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
 */
public record EngineView(String name, String idName, Long multiPvMax, boolean ponder, boolean chess960) {
}
