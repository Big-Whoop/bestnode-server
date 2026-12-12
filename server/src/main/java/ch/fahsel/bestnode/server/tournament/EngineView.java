package ch.fahsel.bestnode.server.tournament;

/**
 * An engine a connected client announces.
 *
 * @param name its name in the client's configuration
 * @param idName what it reported as {@code id name}, or {@code null}
 * @param multiPvMax the largest {@code MultiPV} it offers, or {@code null} without the option
 * @param ponder whether it has the {@code Ponder} option
 */
public record EngineView(String name, String idName, Long multiPvMax, boolean ponder) {
}
